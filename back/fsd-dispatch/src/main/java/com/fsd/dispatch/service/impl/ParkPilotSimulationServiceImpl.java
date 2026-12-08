package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.common.enums.DispatchTaskStatus;
import com.fsd.common.enums.StationType;
import com.fsd.common.enums.VehicleDispatchStatus;
import com.fsd.common.enums.VehicleLinkMode;
import com.fsd.common.enums.VehicleOnlineStatus;
import com.fsd.dispatch.config.FleetEnergyProperties;
import com.fsd.dispatch.config.ParkPilotProperties;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.fleet.policy.FleetChargePolicy;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.fleet.service.FleetSnapshotAssembler;
import com.fsd.dispatch.entity.BatterySwapCabinetEntity;
import com.fsd.dispatch.fleet.PilotFleetSupport;
import com.fsd.dispatch.fleet.simulation.SimulationFleetAdapter;
import com.fsd.dispatch.mapper.BatterySwapCabinetMapper;
import com.fsd.dispatch.service.BatterySwapSessionService;
import com.fsd.dispatch.service.DispatchAutomationRuleService;
import com.fsd.dispatch.service.DispatchStrategyRuntimeService;
import com.fsd.dispatch.fleet.simulation.SimulationMotionState;
import com.fsd.dispatch.fleet.simulation.SimulationMotionStore;
import com.fsd.dispatch.infra.DistributedJobLock;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.dispatch.service.ParkingFacilityService;
import com.fsd.dispatch.fleet.model.FleetRuntime;
import com.fsd.dispatch.geo.GeoPolygonUtils;
import com.fsd.dispatch.geo.ParkGeoTransformService;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.RoadRouteFollower;
import com.fsd.dispatch.geo.RoadRouteResult;
import com.fsd.dispatch.geo.RoadRouteService;
import com.fsd.dispatch.geo.local.StationRoadSnapService;
import com.fsd.dispatch.mapf.MapfRoutePlanResult;
import com.fsd.dispatch.mapf.MapfRoutePlannerService;
import com.fsd.dispatch.service.ParkRoutePlannerService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.vo.ParkPointResponse;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.dispatch.vo.ParkVehicleSnapshotResponse;
import com.fsd.order.entity.OrderEntity;
import com.fsd.order.service.OrderStateService;
import com.fsd.vehicle.dto.VehicleReportRequest;
import com.fsd.vehicle.entity.VehicleEntity;
import com.fsd.vehicle.mapper.VehicleMapper;
import com.fsd.vehicle.service.VehicleReportService;
import com.fsd.vehicle.service.VehicleService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class ParkPilotSimulationServiceImpl implements ParkPilotSimulationService {

    private static final List<String> DISPATCH_DEMAND_STATUSES = List.of(
            DispatchTaskStatus.PENDING.name(),
            DispatchTaskStatus.ASSIGNING.name(),
            DispatchTaskStatus.MANUAL_PENDING.name(),
            DispatchTaskStatus.ASSIGNED.name(),
            DispatchTaskStatus.EXECUTING.name());
    private static final List<String> ACTIVE_VEHICLE_TASK_STATUSES = List.of(
            DispatchTaskStatus.ASSIGNING.name(),
            DispatchTaskStatus.ASSIGNED.name(),
            DispatchTaskStatus.EXECUTING.name());
    /** 画布像素意义上的"已经到位"容差（1 px ≈ 2 m），只用于避免到位后每 tick 重规划零长度路线。 */
    private static final java.math.BigDecimal POSITION_EPS = new java.math.BigDecimal("2");
    /** 多实例作业锁名：同一时刻只允许一个实例推进仿真 tick。 */
    static final String TICK_JOB_LOCK = "park-simulation-tick";
    /** 多实例作业锁名：车队初始化（PARK-AV-* 插入）只允许一个实例执行。 */
    static final String FLEET_INIT_JOB_LOCK = "park-simulation-fleet-init";
    private static final double DELIVERY_ROUTE_ENDPOINT_TOLERANCE_METERS = 45D;
    private static final double DELIVERY_ARRIVAL_TOLERANCE_METERS = 0.5D;

    private final ParkPilotProperties parkPilotProperties;
    private final FleetEnergyProperties fleetEnergyProperties;
    private final FleetChargePolicy fleetChargePolicy;
    private final VehicleMapper vehicleMapper;
    private final VehicleService vehicleService;
    private final DispatchTaskMapper dispatchTaskMapper;
    private final OrderStateService orderStateService;
    private final VehicleReportService vehicleReportService;
    private final ParkRoutePlannerService parkRoutePlannerService;
    private final ParkStationService parkStationService;
    private final ParkingFacilityService parkingFacilityService;
    private final SimulationMotionStore simulationMotionStore;
    private final SimulationFleetAdapter simulationFleetAdapter;
    private final FleetSnapshotAssembler fleetSnapshotAssembler;
    private final FleetRuntimeService fleetRuntimeService;
    private final DispatchStrategyRuntimeService strategyRuntimeService;
    private final BatterySwapSessionService batterySwapSessionService;
    private final BatterySwapCabinetMapper batterySwapCabinetMapper;
    private final DispatchAutomationRuleService automationRuleService;
    private final MapfRoutePlannerService mapfRoutePlannerService;
    private final RoadRouteService roadRouteService;
    private final ParkGeoTransformService parkGeoTransformService;
    private final StationRoadSnapService stationRoadSnapService;
    private final com.fsd.dispatch.service.EnergyForecastService energyForecastService;
    /** P2-02：多实例下仿真 tick / 车队初始化的实例归属。 */
    private final DistributedJobLock jobLock;
    /**
     * 本实例是否是当前仿真 tick 的持有者。
     *
     * <p>{@code buildSnapshots} 是 HTTP 读路径，却会 publishTelemetry（把本地运动状态写回 Redis/库）。
     * 多实例下非持有者的本地状态已经陈旧，再回写就会覆盖持有者的真实位移 ——
     * 只有当前 tick 持有者允许从读路径回写。
     */
    private volatile boolean simulationOwner;
    private boolean dispatchDemandActive;

    private List<ParkPointResponse> parkChargingSpots;

    public ParkPilotSimulationServiceImpl(ParkPilotProperties parkPilotProperties,
                                          FleetEnergyProperties fleetEnergyProperties,
                                          FleetChargePolicy fleetChargePolicy,
                                          VehicleMapper vehicleMapper,
                                          VehicleService vehicleService,
                                          DispatchTaskMapper dispatchTaskMapper,
                                          OrderStateService orderStateService,
                                          VehicleReportService vehicleReportService,
                                          ParkRoutePlannerService parkRoutePlannerService,
                                          ParkStationService parkStationService,
                                          ParkingFacilityService parkingFacilityService,
                                          SimulationMotionStore simulationMotionStore,
                                          SimulationFleetAdapter simulationFleetAdapter,
                                          FleetSnapshotAssembler fleetSnapshotAssembler,
                                          FleetRuntimeService fleetRuntimeService,
                                          DispatchStrategyRuntimeService strategyRuntimeService,
                                          BatterySwapSessionService batterySwapSessionService,
                                          BatterySwapCabinetMapper batterySwapCabinetMapper,
                                          DispatchAutomationRuleService automationRuleService,
                                          MapfRoutePlannerService mapfRoutePlannerService,
                                          RoadRouteService roadRouteService,
                                          ParkGeoTransformService parkGeoTransformService,
                                          StationRoadSnapService stationRoadSnapService,
                                          com.fsd.dispatch.service.EnergyForecastService energyForecastService,
                                          DistributedJobLock jobLock) {
        this.parkPilotProperties = parkPilotProperties;
        this.fleetEnergyProperties = fleetEnergyProperties;
        this.fleetChargePolicy = fleetChargePolicy;
        this.vehicleMapper = vehicleMapper;
        this.vehicleService = vehicleService;
        this.dispatchTaskMapper = dispatchTaskMapper;
        this.orderStateService = orderStateService;
        this.vehicleReportService = vehicleReportService;
        this.parkRoutePlannerService = parkRoutePlannerService;
        this.parkStationService = parkStationService;
        this.parkingFacilityService = parkingFacilityService;
        this.simulationMotionStore = simulationMotionStore;
        this.simulationFleetAdapter = simulationFleetAdapter;
        this.fleetSnapshotAssembler = fleetSnapshotAssembler;
        this.fleetRuntimeService = fleetRuntimeService;
        this.strategyRuntimeService = strategyRuntimeService;
        this.batterySwapSessionService = batterySwapSessionService;
        this.batterySwapCabinetMapper = batterySwapCabinetMapper;
        this.automationRuleService = automationRuleService;
        this.mapfRoutePlannerService = mapfRoutePlannerService;
        this.roadRouteService = roadRouteService;
        this.parkGeoTransformService = parkGeoTransformService;
        this.stationRoadSnapService = stationRoadSnapService;
        this.energyForecastService = energyForecastService;
        this.jobLock = jobLock;
    }

    @Override
    public void initializeVehiclesIfNeeded() {
        if (!parkPilotProperties.isEnabled() || !parkPilotProperties.getSimulation().isEnabled()) {
            return;
        }
        // 读路径（/park/vehicles 首次加载）和 tick 都会走到这里：用独立锁串行化车队插入，
        // 避免两个实例同时对 PARK-AV-01 做"先查后插"。
        String token = jobLock.tryAcquire(FLEET_INIT_JOB_LOCK,
                Duration.ofSeconds(Math.max(1, parkPilotProperties.getSimulation().getFleetInitLockTtlSeconds())));
        if (token == null) {
            return;
        }
        try {
            ensurePilotFleet(
                    PilotFleetSupport.GEO_VEHICLE_PREFIX,
                    parkPilotProperties.getSimulation().getGeoVehicleCount());
        } finally {
            jobLock.release(FLEET_INIT_JOB_LOCK, token);
        }
    }

    private void ensurePilotFleet(String prefix, int targetCount) {
        List<VehicleEntity> existing = listPilotVehicles(prefix);
        Long defaultParkId = parkStationService.requireDefaultPark().getId();
        for (int i = existing.size(); i < targetCount; i++) {
            ParkPointResponse spawn = getGeoStandbySpot(null, i);
            VehicleEntity vehicle = new VehicleEntity();
            vehicle.setParkId(defaultParkId);
            vehicle.setVehicleCode(prefix + String.format(Locale.ROOT, "%02d", i + 1));
            vehicle.setVehicleName("短驳仿真车 " + (i + 1));
            vehicle.setVehicleType("L4_DELIVERY");
            vehicle.setLinkMode(VehicleLinkMode.SIM.name());
            vehicle.setOnlineStatus(VehicleOnlineStatus.ONLINE.name());
            vehicle.setDispatchStatus(VehicleDispatchStatus.IDLE.name());
            vehicle.setCurrentLongitude(spawn.getX());
            vehicle.setCurrentLatitude(spawn.getY());
            vehicle.setBatteryLevel(ThreadLocalRandom.current().nextInt(80, 101));
            vehicle.setLastReportTime(LocalDateTime.now());
            vehicle.setRemark("park-pilot-geo");
            vehicle.setDeleted(0);
            try {
                vehicleMapper.insert(vehicle);
            } catch (DuplicateKeyException ex) {
                // 兜底：滚动升级/外部初始化可能已经插入同编码车辆。跳过即可，下一轮计数会自动对齐。
                log.info("Simulation fleet already contains {}, skip insert", vehicle.getVehicleCode());
                continue;
            }
            simulationMotionStore.put(vehicle.getId(), createIdleState(vehicle, i));
            simulationFleetAdapter.publishTelemetry(vehicle, simulationMotionStore.get(vehicle.getId()));
        }
    }

    @Override
    public List<ParkVehicleSnapshotResponse> buildSnapshots(List<VehicleEntity> vehicles) {
        return vehicles.stream()
                .sorted(Comparator.comparing(VehicleEntity::getVehicleCode))
                .map(vehicle -> {
                    SimulationMotionState motion = simulationMotionStore.get(vehicle.getId());
                    if (motion != null && simulationOwner) {
                        simulationFleetAdapter.publishTelemetry(vehicle, motion);
                    }
                    return fleetSnapshotAssembler.assemble(vehicle,
                            fleetRuntimeService.get(vehicle.getId()).orElse(null));
                })
                .toList();
    }

    /**
     * 一个 tick 铺 35 台车，但**不能**把这 35 台装进同一个事务：一辆车的上报被订单状态机拒掉
     * （§6.3：单停在 DISPATCHED 却收到 TASK_SUCCESS）就会把整个事务标成 rollback-only，
     * 其余 34 台的位移与派单回收跟着一起回滚；而运动状态在 JVM 里、不回滚 ⇒ 库与状态每秒分叉一次，
     * 大屏上的车队就地冻住，车也永远不释放（实测新单全部落 MANUAL_PENDING，尽管有 19 台车是 IDLE）。
     *
     * <p>去掉外层事务后各段仍然各自有边界：`handleReport` 自己 `@Transactional`（从非事务上下文调用
     * 会新起一个），事件在无事务时由 `RabbitDispatchEventPublisher` 立即发布；车队初始化是计数驱动的
     * （`ensurePilotFleet`），失败下一 tick 自愈。
     */
    @Scheduled(initialDelay = 1000, fixedDelayString = "${fsd.park.simulation.tick-interval-ms:1000}")
    public void tick() {
        if (!parkPilotProperties.isEnabled() || !parkPilotProperties.getSimulation().isEnabled()) {
            return;
        }
        // P2-02：仿真是"实例内运动状态 + 写库"的单一所有者作业。多实例下必须抢到租约才推进，
        // 否则两个 tick 会各持一份 SimulationMotionStore，互相覆盖同一辆车的位移与阶段。
        String tickToken = jobLock.tryAcquire(TICK_JOB_LOCK,
                Duration.ofSeconds(Math.max(1, parkPilotProperties.getSimulation().getTickLockTtlSeconds())));
        if (tickToken == null) {
            simulationOwner = false;
            return;
        }
        simulationOwner = true;
        try {
            initializeVehiclesIfNeeded();
            dispatchDemandActive = hasDispatchDemand();
            for (VehicleEntity vehicle : listPilotVehicles()) {
                try {
                    tickVehicle(vehicle);
                } catch (RuntimeException e) {
                    // 一台坏车不许带走整园：但要说是谁，否则这条只剩下每秒一次的匿名堆栈
                    log.warn("Simulation tick skipped vehicle {} (taskId={}): {}",
                            vehicle.getVehicleCode(), vehicle.getCurrentTaskId(), e.getMessage());
                }
            }
            if (dispatchDemandActive
                    && hasGeoDispatchDemand()
                    && !fleetHasAssignableVehicle(PilotFleetSupport.GEO_VEHICLE_PREFIX)) {
                recoverFleetUnderDispatchPressure(PilotFleetSupport.GEO_VEHICLE_PREFIX);
            }
        } finally {
            jobLock.release(TICK_JOB_LOCK, tickToken);
        }
    }

    private void tickVehicle(VehicleEntity vehicle) {
        reconcileStaleVehicleAssignment(vehicle);
        SimulationMotionState state = simulationMotionStore.getOrCreate(vehicle.getId(),
                () -> createIdleState(vehicle, extractVehicleIndex(vehicle)));
        if (handleCriticalBattery(vehicle, state)) {
            publishTelemetry(vehicle, state);
            return;
        }
        if (hasActiveAssignment(vehicle)) {
            if (!VehicleDispatchStatus.BUSY.name().equals(vehicle.getDispatchStatus())) {
                vehicle.setDispatchStatus(VehicleDispatchStatus.BUSY.name());
            }
            syncBusyStateIfNeeded(vehicle, state);
            processBusyVehicle(vehicle, state);
            publishTelemetry(vehicle, state);
            return;
        }
        if (state.offlineUntil != null && state.offlineUntil.isAfter(LocalDateTime.now())) {
            vehicle.setOnlineStatus(VehicleOnlineStatus.OFFLINE.name());
            vehicle.setLastReportTime(LocalDateTime.now());
            vehicleMapper.updateById(vehicle);
            recordPoint(state, vehicle);
            publishTelemetry(vehicle, state);
            return;
        }
        state.offlineUntil = null;
        processIdleVehicle(vehicle, state);
        publishTelemetry(vehicle, state);
    }

    private void publishTelemetry(VehicleEntity vehicle, SimulationMotionState state) {
        simulationFleetAdapter.publishTelemetry(vehicle, state);
    }

    private void processIdleVehicle(VehicleEntity vehicle, SimulationMotionState state) {
        if (hasActiveAssignment(vehicle)) {
            vehicle.setDispatchStatus(VehicleDispatchStatus.BUSY.name());
            syncBusyStateIfNeeded(vehicle, state);
            processBusyVehicle(vehicle, state);
            return;
        }
        clearStaleAssignmentRefs(vehicle);
        maybeGoOffline(state);
        vehicle.setOnlineStatus(state.offlineUntil == null ? VehicleOnlineStatus.ONLINE.name() : VehicleOnlineStatus.OFFLINE.name());
        if (state.offlineUntil == null) {
            vehicle.setDispatchStatus(VehicleDispatchStatus.IDLE.name());
            automationRuleService.evaluateSimulationTick(defaultParkId(), vehicle, state);
            processIdleStage(vehicle, state);
        }
        vehicle.setLastReportTime(LocalDateTime.now());
        vehicleMapper.updateById(vehicle);
        recordPoint(state, vehicle);
    }

    private void processBusyVehicle(VehicleEntity vehicle, SimulationMotionState state) {
        vehicle.setOnlineStatus(VehicleOnlineStatus.ONLINE.name());
        vehicle.setDispatchStatus(VehicleDispatchStatus.BUSY.name());
        switch (state.stage) {
            case "TO_PICKUP" -> {
                if (isToPickupTimedOut(state)) {
                    failDelivery(vehicle, state, "前往取货点超时");
                    break;
                }
                if (advanceDeliveryLeg(vehicle, state)) {
                    submitVehicleReport(vehicle, "START_EXECUTE", "Arrived at pickup station");
                    state.stage = "LOADING";
                    state.stageStartedAt = LocalDateTime.now();
                    state.holdUntil = LocalDateTime.now().plusSeconds(3);
                    rotateDropoffTarget(state, vehicle);
                }
            }
            case "LOADING" -> {
                if (state.holdUntil != null && !LocalDateTime.now().isBefore(state.holdUntil)) {
                    state.stage = "TO_DROPOFF";
                    state.stageStartedAt = LocalDateTime.now();
                }
            }
            case "TO_DROPOFF" -> {
                if (advanceDeliveryLeg(vehicle, state)) {
                    state.stage = "UNLOADING";
                    state.stageStartedAt = LocalDateTime.now();
                    state.holdUntil = LocalDateTime.now().plusSeconds(3);
                }
            }
            case "UNLOADING" -> {
                if (state.holdUntil != null && !LocalDateTime.now().isBefore(state.holdUntil)) {
                    submitVehicleReport(vehicle, "TASK_SUCCESS", "Delivery completed");
                    VehicleEntity latest = vehicleMapper.selectById(vehicle.getId());
                    vehicle.setDispatchStatus(latest.getDispatchStatus());
                    vehicle.setCurrentTaskId(latest.getCurrentTaskId());
                    vehicle.setCurrentOrderId(latest.getCurrentOrderId());
                    state.taskId = null;
                    state.orderId = null;
                    state.holdUntil = null;
                    routeAfterDelivery(vehicle, state);
                }
            }
            default -> {
                state.stage = "TO_PICKUP";
                state.stageStartedAt = LocalDateTime.now();
            }
        }
        reduceBattery(vehicle, true, state);
        vehicle.setLastReportTime(LocalDateTime.now());
        vehicleMapper.updateById(vehicle);
        recordPoint(state, vehicle);
    }

    private boolean advanceDeliveryLeg(VehicleEntity vehicle, SimulationMotionState state) {
        if (!PilotFleetSupport.isGeoPilotVehicle(vehicle)) {
            moveVehicleAlongRoute(vehicle, state);
            return state.routeIndex >= state.route.size();
        }
        if (state.routeInvalid) {
            failDelivery(vehicle, state, "无法规划到 " + state.targetCode + " 的可执行道路路线");
            return false;
        }
        if (state.geoFollower == null) {
            return state.routeIndex == 1;
        }
        advanceGeoAlongRoute(state);
        syncParkCoordsFromGeo(vehicle, state);
        return state.geoFollower.isComplete();
    }

    private void failDelivery(VehicleEntity vehicle, SimulationMotionState state, String message) {
        submitVehicleReport(vehicle, "TASK_FAILED", message);
        VehicleEntity latest = vehicleMapper.selectById(vehicle.getId());
        vehicle.setDispatchStatus(latest.getDispatchStatus());
        vehicle.setCurrentTaskId(latest.getCurrentTaskId());
        vehicle.setCurrentOrderId(latest.getCurrentOrderId());
        state.taskId = null;
        state.orderId = null;
        state.stage = "EMERGENCY_PARKING";
        state.stageStartedAt = LocalDateTime.now();
        state.nextDeliveryStation = null;
        state.route = List.of();
        state.routeIndex = 0;
        state.geoFollower = null;
        state.plannedGeoPolyline = List.of();
    }

    private boolean isToPickupTimedOut(SimulationMotionState state) {
        if (state.stageStartedAt == null) {
            return false;
        }
        int timeoutSeconds = parkPilotProperties.getSimulation().getToPickupTimeoutSeconds();
        if (timeoutSeconds <= 0) {
            return false;
        }
        return LocalDateTime.now().isAfter(state.stageStartedAt.plusSeconds(timeoutSeconds));
    }

    private boolean hasActiveAssignment(VehicleEntity vehicle) {
        return vehicle.getCurrentTaskId() != null && vehicle.getCurrentOrderId() != null;
    }

    private void clearStaleAssignmentRefs(VehicleEntity vehicle) {
        if (vehicle.getCurrentTaskId() != null || vehicle.getCurrentOrderId() != null) {
            vehicle.setCurrentTaskId(null);
            vehicle.setCurrentOrderId(null);
        }
    }

    /**
     * 任务已结束/人工待处理但车辆仍占用 currentTaskId 时，释放为 IDLE，避免可派车长期为 0。
     */
    private void reconcileStaleVehicleAssignment(VehicleEntity vehicle) {
        Long taskId = vehicle.getCurrentTaskId();
        if (taskId == null) {
            if (vehicle.getCurrentOrderId() != null) {
                vehicle.setCurrentOrderId(null);
                vehicleMapper.updateById(vehicle);
            }
            return;
        }
        DispatchTaskEntity task = dispatchTaskMapper.selectById(taskId);
        boolean stale = task == null
                || Integer.valueOf(1).equals(task.getDeleted())
                || !ACTIVE_VEHICLE_TASK_STATUSES.contains(task.getStatus());
        if (!stale) {
            return;
        }
        vehicleService.releaseVehicle(vehicle.getId(), VehicleDispatchStatus.IDLE.name());
        VehicleEntity refreshed = vehicleMapper.selectById(vehicle.getId());
        if (refreshed != null) {
            vehicle.setDispatchStatus(refreshed.getDispatchStatus());
            vehicle.setCurrentTaskId(refreshed.getCurrentTaskId());
            vehicle.setCurrentOrderId(refreshed.getCurrentOrderId());
        }
        SimulationMotionState state = simulationMotionStore.get(vehicle.getId());
        if (state != null && isIdleLikeMotionStage(state.stage)) {
            state.taskId = null;
            state.orderId = null;
        }
    }

    private boolean fleetHasAssignableVehicle(String prefix) {
        return vehicleService.listAssignableVehicles().stream()
                .filter(vehicle -> vehicle.getVehicleCode() != null && vehicle.getVehicleCode().startsWith(prefix))
                .anyMatch(fleetChargePolicy::isAssignable);
    }

    /** 示意池删除后只有一条池：任何待派需求都算地理池的需求，顺带省掉每 tick 逐单查站点。 */
    /**
     * 需求池里是否存在"已经挂着订单"的任务——调用方只要一个布尔。
     *
     * <p>这里原来写的是 `selectList(整个需求池).stream().anyMatch(orderId != null)`：把全池读回 JVM 再判断。
     * A/B 实测积压 2,169 条时**每 tick 送 2,107 行**（500ms tick 下约 4,200 行/秒的空转读），
     * 且成本随积压线性涨——这就是 §6.12 里"同口径重测的旧标准档 3.06 核远高于 §0 记的 1.54"的主因之一。
     * 谓词本身可以下推（`order_id IS NOT NULL`），再配 LIMIT 1 后 MySQL 走 `idx_task_pool_status`
     * 命中第一条就停，只回一个 id 列。隔壁 `hasDispatchDemand()` 用的是 selectCount，不送行，没动。
     */
    private boolean hasGeoDispatchDemand() {
        return !dispatchTaskMapper.selectList(new LambdaQueryWrapper<DispatchTaskEntity>()
                        .select(DispatchTaskEntity::getId)
                        .eq(DispatchTaskEntity::getDeleted, 0)
                        .in(DispatchTaskEntity::getStatus, DISPATCH_DEMAND_STATUSES)
                        .isNotNull(DispatchTaskEntity::getOrderId)
                        .last("LIMIT 1"))
                .isEmpty();
    }

    /** 派单积压且无可派车时，仿真车快速恢复至可派单 SOC 并退出 WAIT_CHARGING。 */
    private void recoverFleetUnderDispatchPressure(String prefix) {
        int targetSoc = fleetChargePolicy.minAssignableSoc();
        for (VehicleEntity vehicle : listPilotVehicles(prefix)) {
            if (!VehicleOnlineStatus.ONLINE.name().equals(vehicle.getOnlineStatus())
                    || !VehicleDispatchStatus.IDLE.name().equals(vehicle.getDispatchStatus())) {
                continue;
            }
            int soc = normalizeBattery(vehicle.getBatteryLevel());
            SimulationMotionState state = simulationMotionStore.get(vehicle.getId());
            if (soc >= targetSoc && fleetChargePolicy.isAssignable(vehicle)) {
                continue;
            }
            if (state != null) {
                if ("WAIT_CHARGING".equals(state.stage)) {
                    state.stage = "STANDBY";
                    parkingFacilityService.releaseReservation(vehicle.getId());
                }
                if (fleetChargePolicy.isActivelyCharging(state.stage)
                        || fleetChargePolicy.isActivelySwapping(state.stage)) {
                    state.stage = "STANDBY";
                    state.route = List.of();
                    state.routeIndex = 0;
                    state.pluggedIn = false;
                    parkingFacilityService.releaseByVehicle(vehicle.getId());
                }
            }
            vehicle.setBatteryLevel(Math.min(
                    fleetEnergyProperties.getFullSoc(),
                    Math.max(targetSoc, soc + fleetEnergyProperties.getChargeRatePerTick() * 2)));
            vehicleMapper.updateById(vehicle);
        }
    }

    private void syncBusyStateIfNeeded(VehicleEntity vehicle, SimulationMotionState state) {
        if (needsBusyResync(vehicle, state)) {
            syncBusyState(vehicle, state);
        }
    }

    private boolean needsBusyResync(VehicleEntity vehicle, SimulationMotionState state) {
        if (!Objects.equals(state.taskId, vehicle.getCurrentTaskId())
                || !Objects.equals(state.orderId, vehicle.getCurrentOrderId())) {
            return true;
        }
        return isIdleLikeMotionStage(state.stage);
    }

    private boolean isIdleLikeMotionStage(String stage) {
        return stage == null
                || "STANDBY".equals(stage)
                || "OFFLINE".equals(stage)
                || "CHARGING".equals(stage)
                || "TO_CHARGING".equals(stage)
                || "WAIT_CHARGING".equals(stage)
                || "TO_SWAP".equals(stage)
                || "SWAPPING".equals(stage)
                || "RETURNING_TO_STANDBY".equals(stage)
                || "EMERGENCY_PARKING".equals(stage);
    }

    private void syncBusyState(VehicleEntity vehicle, SimulationMotionState state) {
        OrderEntity order = orderStateService.getOrder(vehicle.getCurrentOrderId());
        ParkStationResponse pickup = getStation(order.getPickupPointId());
        ParkStationResponse dropoff = getStation(order.getDropoffPointId());
        DispatchTaskEntity task = vehicle.getCurrentTaskId() == null
                ? null : dispatchTaskMapper.selectById(vehicle.getCurrentTaskId());
        // P2-02 接管恢复：EXECUTING 表示车辆已在上车点完成装货（START_EXECUTE 之后），
        // 新持有者不能再从 TO_PICKUP 重跑，否则同一单会被重复取货并卡在取货段。
        boolean pickedUp = task != null && DispatchTaskStatus.EXECUTING.name().equals(task.getStatus());
        ParkStationResponse activeTarget = pickedUp ? dropoff : pickup;
        state.stage = pickedUp ? "TO_DROPOFF" : "TO_PICKUP";
        state.stageStartedAt = LocalDateTime.now();
        state.taskId = vehicle.getCurrentTaskId();
        state.orderId = vehicle.getCurrentOrderId();
        state.nextDeliveryStation = pickedUp ? null : dropoff;
        setDeliveryTarget(vehicle, state, activeTarget, pickedUp ? "DROPOFF" : "PICKUP");
        state.holdUntil = null;
        state.offlineUntil = null;
        state.busyMoveTicks = 0;
        state.pluggedIn = false;
        parkingFacilityService.releaseByVehicle(vehicle.getId());
    }

    private void rotateDropoffTarget(SimulationMotionState state, VehicleEntity vehicle) {
        setDeliveryTarget(vehicle, state, state.nextDeliveryStation, "DROPOFF");
        state.nextDeliveryStation = null;
    }

    private void setDeliveryTarget(VehicleEntity vehicle, SimulationMotionState state,
                                   ParkStationResponse station, String targetType) {
        state.targetX = station.getX();
        state.targetY = station.getY();
        state.targetCode = station.getStationCode();
        state.targetType = targetType;
        if (PilotFleetSupport.isGeoPilotVehicle(vehicle)) {
            planDeliveryLeg(vehicle, state, deliveryEndpoint(station));
        } else {
            state.route = planRoute(vehicle.getId(), vehicle.getCurrentLongitude(), vehicle.getCurrentLatitude(),
                    state.targetX, state.targetY);
            state.routeIndex = 1;
            state.geoFollower = null;
            state.plannedGeoPolyline = List.of();
            state.routeSource = null;
            state.routeInvalid = false;
        }
    }

    private void routeAfterDelivery(VehicleEntity vehicle, SimulationMotionState state) {
        if (shouldReturnToCharge(vehicle)) {
            routeToEnergyRecovery(vehicle, state);
            return;
        }
        if (shouldPreferCharging()) {
            if (isChargeSessionComplete(vehicle)) {
                enterPluggedInStandby(vehicle, state);
            } else {
                routeToCharging(vehicle, state);
            }
            return;
        }
        routeToStandby(vehicle, state);
    }

    private boolean shouldPreferCharging() {
        return fleetEnergyProperties.isIdleChargeWhenNoDemand() && !dispatchDemandActive;
    }

    private boolean hasDispatchDemand() {
        Long count = dispatchTaskMapper.selectCount(new LambdaQueryWrapper<DispatchTaskEntity>()
                .eq(DispatchTaskEntity::getDeleted, 0)
                .in(DispatchTaskEntity::getStatus, DISPATCH_DEMAND_STATUSES));
        return count != null && count > 0;
    }

    private ParkStationResponse getStation(Long stationId) {
        return parkStationService.requireStation(stationId);
    }

    private void maybeGoOffline(SimulationMotionState state) {
        if (!dispatchDemandActive || state.pluggedIn) {
            return;
        }
        if (state.offlineUntil == null
                && "STANDBY".equals(state.stage)
                && ThreadLocalRandom.current().nextDouble() < parkPilotProperties.getSimulation().getOfflineProbability()) {
            state.offlineUntil = LocalDateTime.now().plusSeconds(parkPilotProperties.getSimulation().getOfflineDurationSeconds());
            state.stage = "OFFLINE";
        }
    }

    private void processIdleStage(VehicleEntity vehicle, SimulationMotionState state) {
        redirectIdleVehicleIfNeeded(vehicle, state);
        switch (state.stage) {
            case "WAIT_CHARGING" -> routeToCharging(vehicle, state);
            case "TO_CHARGING" -> {
                moveVehicleAlongRoute(vehicle, state);
                if (state.routeIndex >= state.route.size()) {
                    state.stage = "CHARGING";
                    state.route = List.of();
                    state.routeIndex = 0;
                    state.holdUntil = null;
                    bindCharging(vehicle, state);
                }
            }
            case "CHARGING" -> {
                recoverBattery(vehicle);
                if (dispatchDemandActive && !fleetChargePolicy.isAssignable(vehicle)) {
                    recoverBattery(vehicle);
                }
                if (isChargeSessionComplete(vehicle)) {
                    enterPluggedInStandby(vehicle, state);
                }
            }
            case "EMERGENCY_PARKING" -> {
                vehicle.setDispatchStatus(VehicleDispatchStatus.IDLE.name());
            }
            case "TO_SWAP" -> {
                moveVehicleAlongRoute(vehicle, state);
                if (state.routeIndex >= state.route.size()) {
                    state.stage = "SWAPPING";
                    state.swapTicks = 0;
                    bindSwap(vehicle, state);
                }
            }
            case "SWAPPING" -> {
                state.swapTicks++;
                if (state.swapTicks >= fleetEnergyProperties.getSwapDurationTicks()) {
                    completeSwap(vehicle, state);
                    routeToStandby(vehicle, state);
                }
            }
            case "RETURNING_TO_STANDBY" -> {
                if (shouldPreferCharging() && !isChargeSessionComplete(vehicle)) {
                    routeToCharging(vehicle, state);
                    break;
                }
                moveVehicleAlongRoute(vehicle, state);
                reduceBattery(vehicle, false, state);
                if (state.routeIndex >= state.route.size()) {
                    state.pluggedIn = false;
                    state.stage = "STANDBY";
                    state.route = List.of();
                    state.routeIndex = 0;
                }
            }
            case "STANDBY" -> {
                if (isPluggedInStandby(vehicle, state)) {
                    holdPluggedInStandby(vehicle, state);
                    break;
                }
                if (needsCharging(vehicle, state)) {
                    routeToEnergyRecovery(vehicle, state);
                    break;
                }
                ensureStandbyLocation(vehicle, state);
                if (state.route != null && state.routeIndex < state.route.size()) {
                    moveVehicleAlongRoute(vehicle, state);
                }
                reduceBattery(vehicle, false, state);
            }
            default -> {
                // 同上：补能入口统一按 `energy_recovery_mode` 分流（换电/充电），不在这里写死充电
                if (shouldPreferCharging()) {
                    routeToEnergyRecovery(vehicle, state);
                } else {
                    routeToStandby(vehicle, state);
                }
                processIdleStage(vehicle, state);
            }
        }
    }

    private void redirectIdleVehicleIfNeeded(VehicleEntity vehicle, SimulationMotionState state) {
        if (isChargingStage(state.stage) || "RETURNING_TO_STANDBY".equals(state.stage)) {
            return;
        }
        if (isPluggedInStandby(vehicle, state)) {
            return;
        }
        if (needsCharging(vehicle, state)) {
            routeToEnergyRecovery(vehicle, state);
        }
    }

    private void routeToEnergyRecovery(VehicleEntity vehicle, SimulationMotionState state) {
        String mode = resolveEnergyRecoveryMode();
        if ("SWAP".equalsIgnoreCase(mode) || ("AUTO".equalsIgnoreCase(mode) && vehicle.getId() % 2 == 0)) {
            routeToSwap(vehicle, state);
        } else {
            routeToCharging(vehicle, state);
        }
    }

    private String resolveEnergyRecoveryMode() {
        long parkId = defaultParkId();
        FleetEnergyProperties energy = strategyRuntimeService
                .strategyForAssign(parkId, "park:" + parkId).energy();
        return energy.getEnergyRecoveryMode() == null ? "CHARGE" : energy.getEnergyRecoveryMode();
    }

    private void routeToSwap(VehicleEntity vehicle, SimulationMotionState state) {
        ensureStandbyLocation(vehicle, state);
        state.busyMoveTicks = 0;
        state.pluggedIn = false;
        // 换电不占车位（占的是柜的 slot_count），所以这里可以整量释放；
        // 但位一放掉就要清空引用，否则之后永远不会重新取位。
        parkingFacilityService.releaseByVehicle(vehicle.getId());
        state.standbyPoint = null;
        BatterySwapCabinetEntity cabinet = findSwapCabinet(defaultParkId(), state);
        if (cabinet == null) {
            routeToCharging(vehicle, state);
            return;
        }
        state.swapPoint = ParkPointResponse.builder()
                .code(cabinet.getCabinetCode())
                .x(cabinet.getCoordX())
                .y(cabinet.getCoordY())
                .build();
        state.stage = "TO_SWAP";
        routeToTarget(vehicle, state, state.swapPoint, "SWAP");
        if (state.routeIndex >= state.route.size()) {
            state.stage = "SWAPPING";
            state.swapTicks = 0;
            bindSwap(vehicle, state);
        }
    }

    /**
     * 选一台**还吃得下这台车**的柜，按像素距离取最近。
     *
     * <p>原来这里是 `selectPage(1,1)` 取"第一条 ACTIVE 柜"—— 只有一台柜时看不出来，
     * 补能网络铺开（母港 + 卫星点各带柜）之后，全部车队会被导到同一台柜上排队。
     * 容量按点位算：一台柜的 {@code slot_count} 就是它同时能服务几台车，
     * 所以候选要先用"当前 IN_PROGRESS 会话数 &lt; slot_count"筛一遍。
     */
    private BatterySwapCabinetEntity findSwapCabinet(Long parkId, SimulationMotionState state) {
        List<BatterySwapCabinetEntity> cabinets = batterySwapCabinetMapper.selectList(
                new LambdaQueryWrapper<BatterySwapCabinetEntity>()
                        .eq(BatterySwapCabinetEntity::getDeleted, 0)
                        .eq(BatterySwapCabinetEntity::getStatus, "ACTIVE")
                        .eq(BatterySwapCabinetEntity::getParkId, parkId));
        if (cabinets.isEmpty()) {
            return null;
        }
        BatterySwapCabinetEntity best = null;
        double bestDistance = Double.MAX_VALUE;
        for (BatterySwapCabinetEntity cabinet : cabinets) {
            int capacity = cabinet.getSlotCount() == null || cabinet.getSlotCount() < 1 ? 1 : cabinet.getSlotCount();
            if (batterySwapSessionService.countActiveAtCabinet(cabinet.getId()) >= capacity) {
                continue;
            }
            double distance = pixelDistance(state, cabinet.getCoordX(), cabinet.getCoordY());
            if (distance < bestDistance) {
                bestDistance = distance;
                best = cabinet;
            }
        }
        // 全满时退回"最近的满柜"：让车开过去排队，而不是原地不动（这正是"车停在路边"的成因）
        return best != null ? best : cabinets.stream()
                .min(java.util.Comparator.comparingDouble(c -> pixelDistance(state, c.getCoordX(), c.getCoordY())))
                .orElse(null);
    }

    private double pixelDistance(SimulationMotionState state, java.math.BigDecimal x, java.math.BigDecimal y) {
        if (state == null || state.lastX == null || state.lastY == null || x == null || y == null) {
            return 0D;
        }
        double dx = state.lastX.subtract(x).doubleValue();
        double dy = state.lastY.subtract(y).doubleValue();
        return dx * dx + dy * dy;
    }

    private BatterySwapCabinetEntity findSwapCabinetByCode(Long parkId, String cabinetCode) {
        if (cabinetCode == null || cabinetCode.isBlank()) {
            return null;
        }
        Page<BatterySwapCabinetEntity> page = batterySwapCabinetMapper.selectPage(new Page<>(1, 1, false),
                new LambdaQueryWrapper<BatterySwapCabinetEntity>()
                        .eq(BatterySwapCabinetEntity::getDeleted, 0)
                        .eq(BatterySwapCabinetEntity::getParkId, parkId)
                        .eq(BatterySwapCabinetEntity::getCabinetCode, cabinetCode));
        List<BatterySwapCabinetEntity> records = page.getRecords();
        return records.isEmpty() ? null : records.get(0);
    }

    private void bindSwap(VehicleEntity vehicle, SimulationMotionState state) {
        if (state.swapPoint == null) {
            return;
        }
        // 绑定到"这台车被派去的那台柜"，而不是再选一次 —— 两次选择之间可能已被别的车占满，
        // 那会让会话记在 B 柜、车停在 A 柜。
        BatterySwapCabinetEntity cabinet = findSwapCabinetByCode(defaultParkId(), state.swapPoint.getCode());
        if (cabinet == null) {
            return;
        }
        batterySwapSessionService.startSession(defaultParkId(), vehicle.getId(), cabinet.getId(),
                vehicle.getBatteryLevel() == null ? 0 : vehicle.getBatteryLevel());
    }

    private void completeSwap(VehicleEntity vehicle, SimulationMotionState state) {
        batterySwapSessionService.completeActiveSession(vehicle.getId());
        vehicle.setBatteryLevel(fleetEnergyProperties.getFullSoc());
        state.stage = "STANDBY";
        state.swapTicks = 0;
    }

    private boolean needsCharging(VehicleEntity vehicle, SimulationMotionState state) {
        if (shouldReturnToCharge(vehicle)) {
            return true;
        }
        if (!shouldPreferCharging()) {
            return false;
        }
        return !isChargeSessionComplete(vehicle) || !state.pluggedIn;
    }

    private boolean isPluggedInStandby(VehicleEntity vehicle, SimulationMotionState state) {
        return state.pluggedIn && isFullyCharged(vehicle) && "STANDBY".equals(state.stage);
    }

    private void enterPluggedInStandby(VehicleEntity vehicle, SimulationMotionState state) {
        ensureStandbyLocation(vehicle, state);
        state.pluggedIn = true;
        state.stage = "STANDBY";
        state.route = List.of();
        state.routeIndex = 0;
        state.targetCode = state.chargingPoint.getCode();
        state.targetType = "STANDBY";
        state.targetX = state.chargingPoint.getX();
        state.targetY = state.chargingPoint.getY();
        vehicle.setCurrentLongitude(state.chargingPoint.getX());
        vehicle.setCurrentLatitude(state.chargingPoint.getY());
        syncGeoPositionFromPoint(state, state.chargingPoint);
        bindPluggedStandby(vehicle, state);
    }

    private void holdPluggedInStandby(VehicleEntity vehicle, SimulationMotionState state) {
        ensureStandbyLocation(vehicle, state);
        vehicle.setCurrentLongitude(state.chargingPoint.getX());
        vehicle.setCurrentLatitude(state.chargingPoint.getY());
        syncGeoPositionFromPoint(state, state.chargingPoint);
        state.targetCode = state.chargingPoint.getCode();
        state.targetType = "STANDBY";
        state.targetX = state.chargingPoint.getX();
        state.targetY = state.chargingPoint.getY();
    }

    /**
     * 返充时机判定（ALG-FC 接入点）。
     *
     * <p>阈值判定仍由 {@link FleetChargePolicy} 负责（Redis 热更新、5s 生效）；
     * 在此基础上叠加"补能高峰错峰"：站点/园区预测到站压力达到阈值、且 SOC 距临界值仍有安全余量时，
     * 暂缓返充、等待压力回落后再充。预测缺失/超期时该方法返回 false，行为与接入前完全一致。
     */
    private boolean shouldReturnToCharge(VehicleEntity vehicle) {
        if (!fleetChargePolicy.shouldReturnToCharge(vehicle.getBatteryLevel())) {
            return false;
        }
        boolean defer = energyForecastService.shouldDeferReturnToCharge(
                java.time.LocalDate.now(),
                vehicle.getParkId() != null ? vehicle.getParkId() : defaultParkId(),
                vehicle.getBatteryLevel());
        if (defer && log.isDebugEnabled()) {
            log.debug("return-to-charge deferred by energy forecast: vehicle={}, soc={}",
                    vehicle.getVehicleCode(), vehicle.getBatteryLevel());
        }
        return !defer;
    }

    private boolean isChargeSessionComplete(VehicleEntity vehicle) {
        return fleetChargePolicy.isChargeSessionComplete(vehicle.getBatteryLevel());
    }

    private boolean isFullyCharged(VehicleEntity vehicle) {
        return fleetChargePolicy.isFullyCharged(vehicle.getBatteryLevel());
    }

    private boolean handleCriticalBattery(VehicleEntity vehicle, SimulationMotionState state) {
        if (!fleetChargePolicy.isCriticalSoc(vehicle.getBatteryLevel())) {
            return false;
        }
        if (hasActiveAssignment(vehicle) || isChargingStage(state.stage)) {
            return false;
        }
        state.stage = "EMERGENCY_PARKING";
        state.stageStartedAt = LocalDateTime.now();
        state.route = List.of();
        state.routeIndex = 0;
        vehicle.setOnlineStatus(VehicleOnlineStatus.ONLINE.name());
        vehicle.setDispatchStatus(VehicleDispatchStatus.IDLE.name());
        vehicle.setLastReportTime(LocalDateTime.now());
        vehicleMapper.updateById(vehicle);
        recordPoint(state, vehicle);
        return true;
    }

    private boolean isChargingStage(String stage) {
        return fleetChargePolicy.isActivelyCharging(stage) || fleetChargePolicy.isActivelySwapping(stage);
    }

    private void submitVehicleReport(VehicleEntity vehicle, String reportType, String message) {
        VehicleReportRequest request = new VehicleReportRequest();
        request.setVehicleCode(vehicle.getVehicleCode());
        request.setOnlineStatus(vehicle.getOnlineStatus());
        request.setDispatchStatus(vehicle.getDispatchStatus());
        request.setTaskId(vehicle.getCurrentTaskId());
        request.setOrderId(vehicle.getCurrentOrderId());
        request.setReportType(reportType);
        request.setReportTime(LocalDateTime.now());
        request.setLatitude(vehicle.getCurrentLatitude());
        request.setLongitude(vehicle.getCurrentLongitude());
        request.setBatteryLevel(vehicle.getBatteryLevel());
        request.setResultMessage(message);
        vehicleReportService.handleReport(request);
    }

    private void moveVehicle(VehicleEntity vehicle, BigDecimal targetX, BigDecimal targetY, BigDecimal maxStep) {
        if (targetX == null || targetY == null || vehicle.getCurrentLongitude() == null || vehicle.getCurrentLatitude() == null) {
            return;
        }
        double currentX = vehicle.getCurrentLongitude().doubleValue();
        double currentY = vehicle.getCurrentLatitude().doubleValue();
        double dx = targetX.doubleValue() - currentX;
        double dy = targetY.doubleValue() - currentY;
        double distance = Math.hypot(dx, dy);
        if (distance <= maxStep.doubleValue()) {
            vehicle.setCurrentLongitude(targetX);
            vehicle.setCurrentLatitude(targetY);
            return;
        }
        double ratio = maxStep.doubleValue() / distance;
        vehicle.setCurrentLongitude(BigDecimal.valueOf(currentX + dx * ratio).setScale(3, RoundingMode.HALF_UP));
        vehicle.setCurrentLatitude(BigDecimal.valueOf(currentY + dy * ratio).setScale(3, RoundingMode.HALF_UP));
    }

    private void moveVehicleAlongRoute(VehicleEntity vehicle, SimulationMotionState state) {
        if (state.geoFollower != null && !state.geoFollower.isEmpty()) {
            advanceGeoAlongRoute(state);
            syncParkCoordsFromGeo(vehicle, state);
            if (state.geoFollower.isComplete()) {
                finishRouteSegment(vehicle, state);
            }
            return;
        }
        if (state.route == null || state.route.isEmpty() || state.routeIndex >= state.route.size()) {
            return;
        }
        ParkPointResponse nextPoint = state.route.get(state.routeIndex);
        moveVehicle(vehicle, nextPoint.getX(), nextPoint.getY(), parkPilotProperties.getVehicleSpeedPxPerSecond());
        if (isNear(vehicle.getCurrentLongitude(), vehicle.getCurrentLatitude(), nextPoint.getX(), nextPoint.getY())) {
            vehicle.setCurrentLongitude(nextPoint.getX());
            vehicle.setCurrentLatitude(nextPoint.getY());
            state.routeIndex++;
        }
    }

    private void finishRouteSegment(VehicleEntity vehicle, SimulationMotionState state) {
        if (state.route != null && !state.route.isEmpty()) {
            ParkPointResponse end = state.route.get(state.route.size() - 1);
            vehicle.setCurrentLongitude(end.getX());
            vehicle.setCurrentLatitude(end.getY());
            state.routeIndex = state.route.size();
            return;
        }
        syncParkCoordsFromGeo(vehicle, state);
    }

    private void syncParkCoordsFromGeo(VehicleEntity vehicle, SimulationMotionState state) {
        if (state.geoLongitude == null || state.geoLatitude == null) {
            return;
        }
        parkGeoTransformService.fromGcj02(state.geoLongitude, state.geoLatitude).ifPresent(park -> {
            vehicle.setCurrentLongitude(park.x());
            vehicle.setCurrentLatitude(park.y());
        });
    }

    private void reduceBattery(VehicleEntity vehicle, boolean busy, SimulationMotionState state) {
        if (isChargingStage(state.stage) || isPluggedInStandby(vehicle, state)
                || "WAIT_CHARGING".equals(state.stage)) {
            return;
        }
        if ("LOADING".equals(state.stage) || "UNLOADING".equals(state.stage)) {
            return;
        }
        int current = normalizeBattery(vehicle.getBatteryLevel());
        int floor = fleetEnergyProperties.getReserveSocFloor();
        if (busy && state.geoFollower != null && !state.geoFollower.isEmpty()) {
            drainBatteryByGeoDistance(vehicle, state, current, floor);
            return;
        }
        if (busy) {
            state.busyMoveTicks = state.busyMoveTicks + 1;
            int interval = Math.max(1, fleetEnergyProperties.getBusyDrainIntervalTicks());
            if (state.busyMoveTicks % interval == 0) {
                current = Math.max(floor, current - 1);
            }
        } else if (ThreadLocalRandom.current().nextDouble() < fleetEnergyProperties.getIdleDrainProbability()) {
            current = Math.max(floor, current - 1);
        }
        vehicle.setBatteryLevel(current);
    }

    private void drainBatteryByGeoDistance(VehicleEntity vehicle, SimulationMotionState state, int current, int floor) {
        double traveled = state.geoFollower.traveledMeters();
        double metersPerPercent = Math.max(50D, fleetEnergyProperties.getBusyDrainMetersPerPercent());
        double delta = traveled - state.geoTraveledAtLastDrain;
        if (delta < metersPerPercent) {
            return;
        }
        int steps = (int) (delta / metersPerPercent);
        current = Math.max(floor, current - steps);
        vehicle.setBatteryLevel(current);
        state.geoTraveledAtLastDrain += steps * metersPerPercent;
    }

    private void recoverBattery(VehicleEntity vehicle) {
        int current = normalizeBattery(vehicle.getBatteryLevel());
        int fullLevel = fleetEnergyProperties.getFullSoc();
        vehicle.setBatteryLevel(Math.min(fullLevel, current + fleetEnergyProperties.getChargeRatePerTick()));
    }

    private int normalizeBattery(Integer batteryLevel) {
        return batteryLevel == null ? fleetEnergyProperties.getFullSoc() : batteryLevel;
    }

    private boolean isNear(BigDecimal currentX, BigDecimal currentY, BigDecimal targetX, BigDecimal targetY) {
        if (currentX == null || currentY == null || targetX == null || targetY == null) {
            return false;
        }
        return Math.hypot(currentX.doubleValue() - targetX.doubleValue(),
                currentY.doubleValue() - targetY.doubleValue()) <= parkPilotProperties.getVehicleSpeedPxPerSecond().doubleValue();
    }

    private void recordPoint(SimulationMotionState state, VehicleEntity vehicle) {
        state.lastX = vehicle.getCurrentLongitude();
        state.lastY = vehicle.getCurrentLatitude();
        ParkPointResponse.ParkPointResponseBuilder trailPoint = ParkPointResponse.builder()
                .code(null)
                .x(vehicle.getCurrentLongitude())
                .y(vehicle.getCurrentLatitude());
        if (state.geoLongitude != null && state.geoLatitude != null) {
            trailPoint.longitude(state.geoLongitude).latitude(state.geoLatitude);
            state.geoTrail.add(new GeoPoint(state.geoLongitude, state.geoLatitude));
            while (state.geoTrail.size() > parkPilotProperties.getSimulation().getMaxTrailSize()) {
                state.geoTrail.pollFirst();
            }
        }
        state.trail.addLast(trailPoint.build());
        while (state.trail.size() > parkPilotProperties.getSimulation().getMaxTrailSize()) {
            state.trail.removeFirst();
        }
    }

    private void beginGeoRoute(VehicleEntity vehicle, SimulationMotionState state, GeoPoint from, GeoPoint to) {
        if (from == null || to == null) {
            beginGeoRouteForTarget(state, vehicle.getCurrentLongitude(), vehicle.getCurrentLatitude(),
                    state.targetX, state.targetY);
            return;
        }
        RoadRouteResult route = roadRouteService.planDrivingRoute(from, to);
        state.plannedGeoPolyline = route.polyline();
        state.routeSource = route.source().name();
        state.routeInvalid = route.invalid();
        if (route.invalid() || route.polyline().size() < 2) {
            state.geoFollower = null;
        } else {
            state.geoFollower = RoadRouteFollower.fromPolyline(route.polyline());
            state.geoFollower.reset();
            state.geoTraveledAtLastDrain = 0D;
        }
        syncGeoPosition(state);
    }

    private void beginGeoRouteForTarget(SimulationMotionState state,
                                        BigDecimal fromX, BigDecimal fromY,
                                        BigDecimal toX, BigDecimal toY) {
        GeoPoint from = snapGeo(parkGeoTransformService.toGcj02(fromX, fromY).orElse(null));
        GeoPoint to = snapGeo(parkGeoTransformService.toGcj02(toX, toY).orElse(null));
        if (from == null || to == null) {
            state.geoFollower = null;
            state.plannedGeoPolyline = List.of();
            state.routeSource = null;
            state.routeInvalid = false;
            return;
        }
        RoadRouteResult route = roadRouteService.planDrivingRoute(from, to);
        state.plannedGeoPolyline = route.polyline();
        state.routeSource = route.source().name();
        state.routeInvalid = route.invalid();
        if (route.invalid() || route.polyline().size() < 2) {
            state.geoFollower = null;
        } else {
            state.geoFollower = RoadRouteFollower.fromPolyline(route.polyline());
            state.geoFollower.reset();
            state.geoTraveledAtLastDrain = 0D;
        }
        syncGeoPosition(state);
    }

    private void advanceGeoAlongRoute(SimulationMotionState state) {
        if (state.geoFollower == null || state.geoFollower.isEmpty()) {
            return;
        }
        state.geoFollower.advanceMeters(geoMetersPerTick());
        syncGeoPosition(state);
    }

    private void syncGeoPosition(SimulationMotionState state) {
        if (state.geoFollower == null || state.geoFollower.isEmpty()) {
            return;
        }
        GeoPoint pos = state.geoFollower.currentPosition();
        if (pos == null) {
            return;
        }
        state.geoLongitude = pos.longitude();
        state.geoLatitude = pos.latitude();
        state.headingDegrees = state.geoFollower.headingDegrees();
    }

    private double geoMetersPerTick() {
        ParkPilotProperties.SimulationConfig sim = parkPilotProperties.getSimulation();
        if (sim.getVehicleSpeedKmh() > 0D) {
            double tickSeconds = Math.max(100L, sim.getTickIntervalMs()) / 1000D;
            return sim.getVehicleSpeedKmh() / 3.6D * tickSeconds;
        }
        int mapWidth = parkPilotProperties.getWidth() == null ? 1200 : parkPilotProperties.getWidth();
        double widthMeters = parkPilotProperties.getGeo().getParkWidthMeters() == null
                ? 960D : parkPilotProperties.getGeo().getParkWidthMeters().doubleValue();
        double metersPerPx = widthMeters / mapWidth;
        return parkPilotProperties.getVehicleSpeedPxPerSecond().doubleValue() * metersPerPx;
    }

    private GeoPoint resolveGeo(VehicleEntity vehicle) {
        if (vehicle.getCurrentLongitude() == null || vehicle.getCurrentLatitude() == null) {
            return null;
        }
        return snapGeo(parkGeoTransformService.toGcj02(vehicle.getCurrentLongitude(), vehicle.getCurrentLatitude())
                .orElse(null));
    }

    private GeoPoint deliveryEndpoint(ParkStationResponse station) {
        // 坐标单的示意坐标来自受理时选定的路网节点，原始经纬度保留给下单和追踪展示。
        if (!StationType.GEO_POINT.name().equals(station.getStationType())
                && station.getCoordLng() != null && station.getCoordLat() != null) {
            return new GeoPoint(station.getCoordLng(), station.getCoordLat());
        }
        return parkGeoTransformService.toGcj02(station.getX(), station.getY()).orElse(null);
    }

    private void planDeliveryLeg(VehicleEntity vehicle, SimulationMotionState state, GeoPoint to) {
        state.route = List.of();
        state.routeIndex = 0;
        state.geoFollower = null;
        state.plannedGeoPolyline = List.of();
        state.routeSource = null;
        state.routeInvalid = false;
        GeoPoint from = state.geoLongitude != null && state.geoLatitude != null
                ? new GeoPoint(state.geoLongitude, state.geoLatitude)
                : parkGeoTransformService.toGcj02(vehicle.getCurrentLongitude(), vehicle.getCurrentLatitude())
                        .orElse(null);
        if (from == null || to == null) {
            state.routeInvalid = true;
            return;
        }
        if (GeoPolygonUtils.haversineMeters(from, to) <= DELIVERY_ARRIVAL_TOLERANCE_METERS) {
            state.routeIndex = 1;
            return;
        }
        RoadRouteResult route = roadRouteService.planDrivingRoute(from, to);
        state.routeSource = route.source().name();
        List<GeoPoint> path = route.polyline();
        if (route.invalid() || route.isForbiddenFallback() || path.size() < 2
                || GeoPolygonUtils.haversineMeters(from, path.getFirst()) > DELIVERY_ROUTE_ENDPOINT_TOLERANCE_METERS
                || GeoPolygonUtils.haversineMeters(to, path.getLast()) > DELIVERY_ROUTE_ENDPOINT_TOLERANCE_METERS) {
            state.routeInvalid = true;
            return;
        }
        RoadRouteFollower follower = RoadRouteFollower.fromPolyline(path);
        if (follower.isEmpty()) {
            state.routeInvalid = true;
            return;
        }
        state.geoFollower = follower;
        state.plannedGeoPolyline = path;
        state.geoTraveledAtLastDrain = 0D;
    }

    private GeoPoint snapGeo(GeoPoint point) {
        if (point == null) {
            return null;
        }
        return stationRoadSnapService.snapToNearestRoad(point).orElse(point);
    }

    private SimulationMotionState createIdleState(VehicleEntity vehicle, int index) {
        SimulationMotionState state = new SimulationMotionState();
        if (hasActiveAssignment(vehicle)) {
            parkGeoTransformService.toGcj02(vehicle.getCurrentLongitude(), vehicle.getCurrentLatitude())
                    .ifPresent(point -> {
                        state.geoLongitude = point.longitude();
                        state.geoLatitude = point.latitude();
                    });
            recordPoint(state, vehicle);
            return state;
        }
        state.standbyPoint = getGeoStandbySpot(vehicle, index);
        state.chargingPoint = getChargingSpot(vehicle, index);
        state.stage = "STANDBY";
        state.stageStartedAt = LocalDateTime.now();
        state.targetCode = state.standbyPoint.getCode();
        state.targetType = "STANDBY";
        state.targetX = state.standbyPoint.getX();
        state.targetY = state.standbyPoint.getY();
        if (state.standbyPoint.getLongitude() != null && state.standbyPoint.getLatitude() != null) {
            state.geoLongitude = state.standbyPoint.getLongitude();
            state.geoLatitude = state.standbyPoint.getLatitude();
        }
        // 开机即归位：`recordPoint()` 会把车的位置读成"上一轮停在哪儿就是哪儿"，
        // 于是重启后 35 台里有 29 台散在路上慢慢爬回母港（实测截图就是"一排车停在路边"）。
        // 这里直接把本进程**第一次见到**这台车时的位置摆到它的待命位上；
        // 运行中完成任务的车走 stage 迁移、不会再经过 `createIdleState`，所以不会出现"送完货瞬移"。
        if (state.standbyPoint.getX() != null && state.standbyPoint.getY() != null) {
            state.lastX = state.standbyPoint.getX();
            state.lastY = state.standbyPoint.getY();
            vehicle.setCurrentLongitude(state.lastX);
            vehicle.setCurrentLatitude(state.lastY);
        }
        state.route = List.of();
        state.routeIndex = 0;
        recordPoint(state, vehicle);
        return state;
    }

    private ParkPointResponse getStandbySpot(int index) {
        List<ParkPointResponse> standbySpots = parkPilotProperties.getParkingSpots().stream()
                .map(point -> ParkPointResponse.builder()
                        .code(point.getCode())
                        .x(point.getX())
                        .y(point.getY())
                        .build())
                .toList();
        if (standbySpots.isEmpty()) {
            return ParkPointResponse.builder()
                    .code("P" + (index + 1))
                    .x(BigDecimal.valueOf(120 + index * 60L))
                    .y(BigDecimal.valueOf(700))
                    .build();
        }
        return standbySpots.get(index % standbySpots.size());
    }

    private ParkPointResponse getChargingSpot(VehicleEntity vehicle, int index) {
        List<ParkPointResponse> chargingSpots = listParkChargingSpots();
        if (!chargingSpots.isEmpty()) {
            return selectNearestChargingSpot(vehicle, chargingSpots)
                    .orElseGet(() -> chargingSpots.get(index % chargingSpots.size()));
        }
        return getStandbySpot(index);
    }

    private Optional<ParkPointResponse> selectNearestChargingSpot(VehicleEntity vehicle,
                                                                  List<ParkPointResponse> chargingSpots) {
        GeoPoint position = resolveVehicleGeoPoint(vehicle);
        if (position == null) {
            return Optional.empty();
        }
        ParkPointResponse nearest = null;
        double bestMeters = Double.MAX_VALUE;
        for (ParkPointResponse spot : chargingSpots) {
            if (spot.getLongitude() == null || spot.getLatitude() == null) {
                continue;
            }
            GeoPoint target = new GeoPoint(spot.getLongitude(), spot.getLatitude());
            double meters = GeoPolygonUtils.haversineMeters(position, target);
            if (meters < bestMeters) {
                bestMeters = meters;
                nearest = spot;
            }
        }
        return Optional.ofNullable(nearest);
    }

    private GeoPoint resolveVehicleGeoPoint(VehicleEntity vehicle) {
        Optional<FleetRuntime> runtime = fleetRuntimeService.get(vehicle.getId());
        if (runtime.isPresent()
                && runtime.get().getLongitude() != null
                && runtime.get().getLatitude() != null) {
            return new GeoPoint(runtime.get().getLongitude(), runtime.get().getLatitude());
        }
        SimulationMotionState state = simulationMotionStore.get(vehicle.getId());
        if (state == null) {
            return null;
        }
        BigDecimal parkX = state.lastX != null ? state.lastX : state.targetX;
        BigDecimal parkY = state.lastY != null ? state.lastY : state.targetY;
        return parkGeoTransformService.toGcj02(parkX, parkY).orElse(null);
    }

    /**
     * 空闲车的待命点，三级顺序：
     * ① {@code t_parking_slot} 里 {@code STANDBY} 类型的真车位（有车可占就原子占位；车行还没插入的
     *    首次铺车队按序号轮转）—— 这是唯一带"一致像素 + GCJ-02 坐标 + 进/出节点"的来源；
     * ② 具名站点 {@code PARK-IDLE-01}（若它仍是 ACTIVE）；
     * ③ 最后才是 {@code application.yml} 那组 {@code parking-spots}。
     *
     * <p>为什么把 ③ 降成兜底而不是直接用：②/③ 在当前数据下都是空的/假的 —— 设施 v2 把
     * {@code PARK-IDLE-01} 连同所有 GENERAL 站点置了 INACTIVE，而 yml 那组 x=80..200 / y=700..740
     * 是**老示意图的像素坐标**，对现役 1600×1854 画布没有意义。实测后果：20 台车被分到 6 个凭空点，
     * 3 台因此落在服务围栏外并且叠在同一个坐标上（就是本人截图里"车随便停在路边"）。
     */
    private ParkPointResponse getGeoStandbySpot(VehicleEntity vehicle, int index) {
        try {
            Long parkId = defaultParkId();
            Optional<ParkPointResponse> reserved = vehicle == null
                    ? Optional.empty()
                    : parkingFacilityService.reserveStandbySlot(parkId, vehicle.getId());
            if (reserved.isPresent()) {
                return reserved.get();
            }
            if (vehicle == null) {
                List<ParkPointResponse> slots = parkingFacilityService.listStandbySlots(parkId);
                if (!slots.isEmpty()) {
                    return slots.get(index % slots.size());
                }
            }
        } catch (RuntimeException ex) {
            // 车位服务不可用时继续往下找，不能把整轮仿真打断
        }
        try {
            List<ParkStationResponse> idleStations = parkStationService.listStations(defaultParkId()).stream()
                    .filter(station -> "PARK-IDLE-01".equals(station.getStationCode()))
                    .toList();
            if (!idleStations.isEmpty()) {
                ParkStationResponse idle = idleStations.get(0);
                return ParkPointResponse.builder()
                        .code(idle.getStationCode())
                        .x(idle.getX())
                        .y(idle.getY())
                        .longitude(idle.getCoordLng())
                        .latitude(idle.getCoordLat())
                        .build();
            }
        } catch (RuntimeException ex) {
            // fall through
        }
        return getStandbySpot(index);
    }

    /**
     * 仿真器眼里的"可以去充电的地方"。
     *
     * <p>⚠ 判据原来是 `stationCode.startsWith("PARK-CHG")` —— 设施 v2 之后基地充电桩的编码是
     * {@code FSD-CHG-*}，那个前缀**一个都匹配不到**，于是本方法恒返回空、
     * `getChargingSpot` 一路回退到 yml 里那组假像素坐标。现在按 `stationType` 判，
     * 旧前缀只作为历史数据兜底保留。
     */
    private List<ParkPointResponse> listParkChargingSpots() {
        if (parkChargingSpots != null) {
            return parkChargingSpots;
        }
        try {
            Long parkId = defaultParkId();
            parkChargingSpots = parkStationService.listStations(parkId).stream()
                    .filter(station -> "CHARGING_STATION".equals(station.getStationType())
                            || (station.getStationCode() != null
                                    && (station.getStationCode().startsWith("PARK-CHG")
                                            || station.getStationCode().startsWith("FSD-CHG"))))
                    .map(station -> ParkPointResponse.builder()
                            .code(station.getStationCode())
                            .x(station.getX())
                            .y(station.getY())
                            .longitude(station.getCoordLng())
                            .latitude(station.getCoordLat())
                            .build())
                    .toList();
        } catch (RuntimeException ex) {
            parkChargingSpots = List.of();
        }
        return parkChargingSpots;
    }

    private void routeToStandby(VehicleEntity vehicle, SimulationMotionState state) {
        if (shouldPreferCharging() && !state.pluggedIn) {
            // 走 `routeToEnergyRecovery` 而不是直接 `routeToCharging`：这里是"空闲车去补能"的入口，
            // 直接调充电会让 `energy_recovery_mode` 形同虚设 —— 实测 AUTO 档下 4 台低电车全部
            // 走充电恢复、`t_battery_swap_session` 至今 0 行，"30 s 快速换电"只是文案。
            routeToEnergyRecovery(vehicle, state);
            return;
        }
        ensureStandbyLocation(vehicle, state);
        state.pluggedIn = false;
        state.stage = "RETURNING_TO_STANDBY";
        routeToTarget(vehicle, state, state.standbyPoint, "STANDBY");
        if (state.routeIndex >= state.route.size()) {
            state.stage = "STANDBY";
        }
    }

    private void routeToCharging(VehicleEntity vehicle, SimulationMotionState state) {
        ensureStandbyLocation(vehicle, state);
        state.busyMoveTicks = 0;
        state.pluggedIn = false;
        Long parkId = defaultParkId();
        String preferred = state.chargingPoint != null ? state.chargingPoint.getCode() : null;
        var reserved = parkingFacilityService.reserveChargingSlot(parkId, vehicle.getId(), preferred,
                state.lastX == null ? null : state.lastX.doubleValue(), state.lastY == null ? null : state.lastY.doubleValue());
        if (reserved.isEmpty()) {
            // ⚠ 释放必须放在"真的抢到桩"之后，且等桩的车要回到自己的待命位。
            // 原来这里是无条件 `releaseByVehicle` + 直接 `WAIT_CHARGING`：车先把自己刚占的待命位解开，
            // 然后停在"决定去充电那一刻"的位置上不动（WAIT_CHARGING 每 tick 只是重试抢桩，不会移动）。
            // 本机实测：`idleChargeWhenNoDemand` 开着时全部空闲车都先进这条路径，6 个桩位之外
            // 的 13–16 台就是这么"停在路边"的（本人截图里那条）。
            state.stage = "WAIT_CHARGING";
            if (state.standbyPoint != null && !atStandbyPoint(state)) {
                state.stage = "RETURNING_TO_STANDBY";
                routeToTarget(vehicle, state, state.standbyPoint, "STANDBY");
            }
            return;
        }
        // 抢到桩之后，只让出**自己那一个待命位**（按编码精准释放），不能整量 releaseByVehicle：
        // 那会把自己刚 RESERVED 的桩位一起放回 FREE，下一辆车立刻占走，等这台车到桩前
        // `markCharging` 必然抛 PARKING_SLOT_CONFLICT（生产实测 6 分钟 13 次）。
        String heldStandbyCode = state.standbyPoint != null ? state.standbyPoint.getCode() : null;
        parkingFacilityService.releaseSlotReservation(vehicle.getId(), heldStandbyCode);
        // 位已让出 ⇒ 引用一起清空，`ensureStandbyLocation()` 之后才会重新取位
        state.standbyPoint = null;
        state.chargingPoint = reserved.get();
        state.stage = "TO_CHARGING";
        routeToTarget(vehicle, state, state.chargingPoint, "CHARGING");
        if (state.routeIndex >= state.route.size()) {
            state.stage = "CHARGING";
            bindCharging(vehicle, state);
        }
    }

    /** 车是否已经停在它的待命点上（用来避免"每 tick 重规划一条零长度路线"）。 */
    private boolean atStandbyPoint(SimulationMotionState state) {
        if (state.standbyPoint == null || state.standbyPoint.getX() == null || state.lastX == null) {
            return false;
        }
        boolean sameX = state.lastX.subtract(state.standbyPoint.getX()).abs().compareTo(POSITION_EPS) <= 0;
        boolean sameY = state.lastY != null && state.standbyPoint.getY() != null
                && state.lastY.subtract(state.standbyPoint.getY()).abs().compareTo(POSITION_EPS) <= 0;
        return sameX && sameY;
    }

    private void ensureStandbyLocation(VehicleEntity vehicle, SimulationMotionState state) {
        if (state.standbyPoint == null) {
            state.standbyPoint = getGeoStandbySpot(vehicle, 0);
        }
        if (state.chargingPoint == null) {
            state.chargingPoint = getChargingSpot(vehicle, 0);
        }
    }

    private void routeToTarget(VehicleEntity vehicle, SimulationMotionState state, ParkPointResponse point, String targetType) {
        state.targetCode = point.getCode();
        state.targetType = targetType;
        state.targetX = point.getX();
        state.targetY = point.getY();
        if (state.lastX == null || state.lastY == null) {
            state.route = List.of(point);
            state.routeIndex = 0;
            return;
        }
        if (state.lastX.compareTo(point.getX()) == 0 && state.lastY.compareTo(point.getY()) == 0) {
            state.route = List.of(point);
            state.routeIndex = 1;
            if (PilotFleetSupport.isGeoPilotVehicle(vehicle)) {
                syncGeoPositionFromPoint(state, point);
            }
            return;
        }
        state.route = planRoute(vehicle.getId(), state.lastX, state.lastY, point.getX(), point.getY());
        state.routeIndex = state.route.size() > 1 ? 1 : state.route.size();
        if (PilotFleetSupport.isGeoPilotVehicle(vehicle)) {
            GeoPoint from = state.geoLongitude != null && state.geoLatitude != null
                    ? new GeoPoint(state.geoLongitude, state.geoLatitude)
                    : snapGeo(parkGeoTransformService.toGcj02(state.lastX, state.lastY).orElse(null));
            GeoPoint to = point.getLongitude() != null && point.getLatitude() != null
                    ? new GeoPoint(point.getLongitude(), point.getLatitude())
                    : snapGeo(parkGeoTransformService.toGcj02(point.getX(), point.getY()).orElse(null));
            beginGeoRoute(vehicle, state, from, to);
        } else {
            state.geoFollower = null;
            state.plannedGeoPolyline = List.of();
            state.routeSource = null;
            state.routeInvalid = false;
        }
    }

    private void syncGeoPositionFromPoint(SimulationMotionState state, ParkPointResponse point) {
        if (point.getLongitude() == null || point.getLatitude() == null) {
            return;
        }
        state.geoLongitude = point.getLongitude();
        state.geoLatitude = point.getLatitude();
        state.geoFollower = null;
        state.plannedGeoPolyline = List.of();
        state.routeSource = null;
        state.routeInvalid = false;
    }

    private List<ParkPointResponse> planRoute(Long vehicleId,
                                              BigDecimal startX, BigDecimal startY,
                                              BigDecimal endX, BigDecimal endY) {
        if (mapfRoutePlannerService.isEnabled() && vehicleId != null) {
            MapfRoutePlanResult plan = mapfRoutePlannerService.planAndReserve(
                    defaultParkId(), vehicleId, startX, startY, endX, endY);
            if (plan.isSuccess()) {
                return plan.getRoute();
            }
        }
        return parkRoutePlannerService.buildRoute(defaultParkId(), startX, startY, endX, endY);
    }

    private Long defaultParkId() {
        return parkStationService.requireDefaultPark().getId();
    }

    private void bindCharging(VehicleEntity vehicle, SimulationMotionState state) {
        ensureStandbyLocation(vehicle, state);
        if (state.chargingPoint == null || state.chargingPoint.getCode() == null) {
            return;
        }
        parkingFacilityService.markCharging(defaultParkId(), vehicle.getId(), state.chargingPoint.getCode());
    }

    private void bindPluggedStandby(VehicleEntity vehicle, SimulationMotionState state) {
        ensureStandbyLocation(vehicle, state);
        if (state.chargingPoint == null || state.chargingPoint.getCode() == null) {
            return;
        }
        parkingFacilityService.occupyPluggedStandby(defaultParkId(), vehicle.getId(), state.chargingPoint.getCode());
    }

    private int extractVehicleIndex(VehicleEntity vehicle) {
        String code = vehicle.getVehicleCode();
        if (code == null) {
            return 0;
        }
        String numeric = null;
        if (code.startsWith(PilotFleetSupport.GEO_VEHICLE_PREFIX)) {
            numeric = code.substring(PilotFleetSupport.GEO_VEHICLE_PREFIX.length());
        }
        if (numeric == null) {
            return 0;
        }
        try {
            return Integer.parseInt(numeric) - 1;
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private List<VehicleEntity> listPilotVehicles() {
        return vehicleMapper.selectList(new LambdaQueryWrapper<VehicleEntity>()
                        .eq(VehicleEntity::getDeleted, 0))
                .stream()
                .filter(vehicle -> PilotFleetSupport.isPilotSimVehicleCode(vehicle.getVehicleCode()))
                .filter(this::isSimulationVehicle)
                .sorted(Comparator.comparing(VehicleEntity::getVehicleCode))
                .toList();
    }

    private List<VehicleEntity> listPilotVehicles(String prefix) {
        return listPilotVehicles().stream()
                .filter(vehicle -> vehicle.getVehicleCode() != null && vehicle.getVehicleCode().startsWith(prefix))
                .toList();
    }

    private boolean isSimulationVehicle(VehicleEntity vehicle) {
        return VehicleLinkMode.isSimulated(vehicle.getLinkMode());
    }
}
