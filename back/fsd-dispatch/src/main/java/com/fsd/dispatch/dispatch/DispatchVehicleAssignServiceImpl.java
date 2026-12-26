package com.fsd.dispatch.dispatch;

import com.fsd.common.enums.DispatchAssignFailReason;
import com.fsd.dispatch.config.DispatchScoringProperties;
import com.fsd.dispatch.config.FleetEnergyProperties;
import com.fsd.dispatch.core.DecisionInput;
import com.fsd.dispatch.core.DecisionOutcome;
import com.fsd.dispatch.core.DecisionPolicy;
import com.fsd.dispatch.core.DecisionTrace;
import com.fsd.dispatch.core.DecisionWeights;
import com.fsd.dispatch.core.RankedCandidate;
import com.fsd.dispatch.core.RulePolicy;
import com.fsd.dispatch.fleet.PilotFleetSupport;
import com.fsd.dispatch.fleet.model.FleetRuntime;
import com.fsd.dispatch.fleet.policy.TelemetryFreshnessPolicy;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.metrics.DispatchDecisionMetrics;
import com.fsd.dispatch.policy.DecisionPolicyRouter;
import com.fsd.dispatch.service.DispatchStrategyRuntimeService;
import com.fsd.dispatch.service.ParkRoutePlannerService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.service.DispatchAutomationRuleService;
import com.fsd.dispatch.service.DispatchDecisionSnapshotService;
import com.fsd.dispatch.service.DispatchDecisionSnapshotService.DecisionOrder;
import com.fsd.dispatch.service.DispatchPauseControlService;
import com.fsd.dispatch.service.DispatchRouteService;
import com.fsd.dispatch.service.HubCapacityService;
import com.fsd.dispatch.service.PeakModeService;
import com.fsd.dispatch.service.TrafficZoneControlService;
import com.fsd.dispatch.geo.DispatchGeoDistanceService;
import com.fsd.dispatch.geo.ParkGeoTransformService.ParkPoint;
import com.fsd.dispatch.geo.VehiclePositionResolver;
import com.fsd.dispatch.road.ParkRoadGraph;
import com.fsd.dispatch.mapf.MapfRoutePlanResult;
import com.fsd.dispatch.mapf.MapfRoutePlannerService;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.DispatchRouteEntity;
import com.fsd.dispatch.vo.ParkPointResponse;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.order.dto.OrderSnapshot;
import com.fsd.vehicle.dto.FleetVehicle;
import com.fsd.vehicle.service.VehicleService;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;

@Service
public class DispatchVehicleAssignServiceImpl implements DispatchVehicleAssignService {

    private final VehicleService vehicleService;
    private final ParkStationService parkStationService;
    private final ParkRoutePlannerService parkRoutePlannerService;
    private final DispatchStrategyRuntimeService strategyRuntimeService;
    private final FleetRuntimeService fleetRuntimeService;
    private final TrafficZoneControlService trafficZoneControlService;
    private final DispatchPauseControlService dispatchPauseControlService;
    private final HubCapacityService hubCapacityService;
    private final DispatchRouteService dispatchRouteService;
    private final PeakModeService peakModeService;
    private final DispatchAutomationRuleService automationRuleService;
    private final DispatchGeoDistanceService dispatchGeoDistanceService;
    private final VehiclePositionResolver vehiclePositionResolver;
    private final MapfRoutePlannerService mapfRoutePlannerService;
    private final com.fsd.dispatch.service.ChargingSessionService chargingSessionService;
    private final TelemetryFreshnessPolicy telemetryFreshnessPolicy;
    private final DispatchDecisionSnapshotService decisionSnapshotService;
    private final DecisionPolicyRouter policyRouter;
    private final DispatchDecisionMetrics decisionMetrics;

    public DispatchVehicleAssignServiceImpl(VehicleService vehicleService,
                                            ParkStationService parkStationService,
                                            ParkRoutePlannerService parkRoutePlannerService,
                                            DispatchStrategyRuntimeService strategyRuntimeService,
                                            FleetRuntimeService fleetRuntimeService,
                                            TrafficZoneControlService trafficZoneControlService,
                                            DispatchPauseControlService dispatchPauseControlService,
                                            HubCapacityService hubCapacityService,
                                            DispatchRouteService dispatchRouteService,
                                            PeakModeService peakModeService,
                                            DispatchAutomationRuleService automationRuleService,
                                            DispatchGeoDistanceService dispatchGeoDistanceService,
                                            VehiclePositionResolver vehiclePositionResolver,
                                            MapfRoutePlannerService mapfRoutePlannerService,
                                            com.fsd.dispatch.service.ChargingSessionService chargingSessionService,
                                            TelemetryFreshnessPolicy telemetryFreshnessPolicy,
                                            DispatchDecisionSnapshotService decisionSnapshotService,
                                            DecisionPolicyRouter policyRouter,
                                            DispatchDecisionMetrics decisionMetrics) {
        this.vehicleService = vehicleService;
        this.parkStationService = parkStationService;
        this.parkRoutePlannerService = parkRoutePlannerService;
        this.strategyRuntimeService = strategyRuntimeService;
        this.fleetRuntimeService = fleetRuntimeService;
        this.trafficZoneControlService = trafficZoneControlService;
        this.dispatchPauseControlService = dispatchPauseControlService;
        this.hubCapacityService = hubCapacityService;
        this.dispatchRouteService = dispatchRouteService;
        this.peakModeService = peakModeService;
        this.automationRuleService = automationRuleService;
        this.dispatchGeoDistanceService = dispatchGeoDistanceService;
        this.vehiclePositionResolver = vehiclePositionResolver;
        this.mapfRoutePlannerService = mapfRoutePlannerService;
        this.chargingSessionService = chargingSessionService;
        this.telemetryFreshnessPolicy = telemetryFreshnessPolicy;
        this.decisionSnapshotService = decisionSnapshotService;
        this.policyRouter = policyRouter;
        this.decisionMetrics = decisionMetrics;
    }

    @Override
    public DispatchAssignResult selectBestVehicle(OrderSnapshot order) {
        return selectBestVehicleForTask(order, order.getDispatchTaskId());
    }

    @Override
    public DispatchAssignResult selectBestVehicleForTask(OrderSnapshot order, Long taskId) {
        return selectBestVehicle(order, "GREEDY", taskId);
    }

    @Override
    public DispatchAssignResult validateManualVehicle(OrderSnapshot order, Long vehicleId) {
        Pool pool = buildPool(order, new DecisionTrace());
        if (pool.failure() != null) {
            return pool.failure();
        }
        FleetVehicle vehicle = pool.vehiclesById().get(vehicleId);
        if (vehicle == null) {
            return DispatchAssignResult.failure(DispatchAssignFailReason.NO_MATCHING_VEHICLE,
                    "所选车辆不满足此订单的派车条件，请检查电量、遥测、车型、载重和道路可达性");
        }
        return DispatchAssignResult.success(vehicle, "人工指定车辆通过派车条件复核",
                0D, 0D, 0D, 0D);
    }

    @Override
    public DispatchAssignResult selectBestVehicle(OrderSnapshot order, String matchAlgorithm) {
        return selectBestVehicle(order, matchAlgorithm, order.getDispatchTaskId());
    }

    private DispatchAssignResult selectBestVehicle(OrderSnapshot order, String matchAlgorithm, Long taskId) {
        long startedAtNanos = System.nanoTime();
        DecisionTrace trace = new DecisionTrace();
        trace.setMatchAlgorithm(matchAlgorithm == null || matchAlgorithm.isBlank() ? "GREEDY" : matchAlgorithm);
        DispatchAssignResult result = null;
        try {
            result = assignWithTrace(order, trace);
            return result;
        } finally {
            long elapsedNanos = System.nanoTime() - startedAtNanos;
            // result 为 null 只剩一种可能：漏斗之前抛了业务异常（如园区暂停）。它既不是成功也不该
            // 混进失败原因分布，但**必须**进时延与"异常"计数 —— 否则这条路径在监控里等于不存在。
            decisionMetrics.recordAssignment(result, Duration.ofNanos(elapsedNanos));
            if (result != null) {
                DecisionOrder decisionOrder = new DecisionOrder(order.getId(), order.getOrderNo(), taskId);
                decisionSnapshotService.record(decisionOrder, trace, result, elapsedNanos / 1_000L);
            }
        }
    }

    @Override
    public List<RankedCandidate> rankCandidatesForBatch(OrderSnapshot order) {
        DecisionTrace trace = new DecisionTrace();
        Pool pool = buildPool(order, trace);
        return pool.failure() == null ? pool.ranked() : List.of();
    }

    private DispatchAssignResult assignWithTrace(OrderSnapshot order, DecisionTrace trace) {
        Pool pool = buildPool(order, trace);
        if (pool.failure() != null) {
            return pool.failure();
        }
        RankedCandidate best = selectWithMapfReservation(pool.parkId(), pool.pickup(), pool.ranked(), pool.vehiclesById());
        if (best == null) {
            return DispatchAssignResult.failure(DispatchAssignFailReason.UNREACHABLE,
                    "No conflict-free MAPF route to pickup from any candidate vehicle");
        }
        String explanation = RulePolicy.explain(best,
                dispatchGeoDistanceService.isGeoBlendEnabled(),
                mapfRoutePlannerService.isEnabled());
        return DispatchAssignResult.success(pool.vehiclesById().get(best.vehicleId()), explanation, best.totalScore(),
                best.distanceScore(), best.socScore(), best.pluggedBonus());
    }

    /**
     * 候选漏斗 + 打分，<b>不带任何写入副作用</b>（MAPF 预约、快照、状态都不在这里）。
     *
     * <p>抽出来是为了让"批量撮合算成本矩阵"与"逐单派车"共用同一套可行性判据（§2.3）：
     * 矩阵判定可行的单，真正派车时必须走同样的过滤，否则撮合收益只是纸面排序。
     */
    private Pool buildPool(OrderSnapshot order, DecisionTrace trace) {
        Long parkId = resolveParkId(order);
        trace.setParkId(parkId);
        if (dispatchPauseControlService.isDispatchPaused(parkId)) {
            throw new BusinessException("DISPATCH_PAUSED", "当前园区已暂停新派单");
        }
        // 一单只解析一次策略：能量阈值与打分权重必须来自同一侧，否则灰度会混档（§7.2）
        String bucketKey = strategyBucketKey(order);
        DispatchStrategyRuntimeService.AssignStrategy strategy =
                strategyRuntimeService.strategyForAssign(parkId, bucketKey);
        FleetEnergyProperties energy = strategy.energy();
        DispatchScoringProperties scoring = strategy.scoring();
        trace.setProfileId(strategy.profileId());
        trace.setProfileType(strategy.profileType());
        trace.setGrayPercent(strategy.grayPercent());
        trace.setGrayBucket(strategy.bucket());
        trace.setProductionSide(strategy.productionSide());
        trace.setRoadGraphVersion(parkRoutePlannerService.graphVersion(parkId));
        ParkStationResponse pickup = parkStationService.requireStation(order.getPickupPointId());
        parkStationService.assertStationInPark(order.getPickupPointId(), parkId);
        ParkStationResponse dropoff = parkStationService.requireStation(order.getDropoffPointId());

        if (hubCapacityService.isHubLikeStation(pickup) && !hubCapacityService.isHubCapacityAvailable(pickup.getStationId())) {
            return Pool.failed(DispatchAssignResult.failure(DispatchAssignFailReason.HUB_CAPACITY_FULL,
                    "Pickup hub/buffer capacity full: " + pickup.getStationName()));
        }
        if (hubCapacityService.isHubLikeStation(dropoff) && !hubCapacityService.isHubCapacityAvailable(dropoff.getStationId())) {
            return Pool.failed(DispatchAssignResult.failure(DispatchAssignFailReason.HUB_CAPACITY_FULL,
                    "Dropoff hub/mothership capacity full: " + dropoff.getStationName()));
        }

        if (order.getRouteId() != null) {
            DispatchRouteEntity route = dispatchRouteService.findRoute(order.getRouteId()).orElse(null);
            if (route != null) {
                if (!dispatchRouteService.isRouteWithinServiceWindow(route)) {
                    return Pool.failed(DispatchAssignResult.failure(DispatchAssignFailReason.UNREACHABLE,
                            "Route outside service window: " + route.getRouteName()));
                }
                if (!dispatchRouteService.isRouteOccupancyAvailable(route)) {
                    return Pool.failed(DispatchAssignResult.failure(DispatchAssignFailReason.ROUTE_OCCUPANCY_FULL,
                            "Route concurrent task limit reached: " + route.getRouteName()));
                }
            }
        }

        if (trafficZoneControlService.isPointInPausedZone(parkId, pickup.getX(), pickup.getY())) {
            return Pool.failed(DispatchAssignResult.failure(DispatchAssignFailReason.ZONE_PAUSED,
                    "Pickup station is inside a traffic pause zone; dispatch suspended for this area"));
        }

        List<FleetVehicle> idleOnline = vehicleService.listAssignableVehicles();
        trace.setCandidateTotal(idleOnline.size());
        if (idleOnline.isEmpty()) {
            return Pool.failed(DispatchAssignResult.failure(DispatchAssignFailReason.NO_VEHICLE,
                    "No online idle vehicle available in fleet"));
        }

        // 遥测新鲜度门禁（路线图 5.1）：数据年龄超过统一阈值或从未上报的车辆禁止派车
        List<FleetVehicle> freshTelemetry = idleOnline.stream()
                .filter(vehicle -> !telemetryFreshnessPolicy.isStale(vehicle.getLastReportTime()))
                .toList();
        trace.setFreshTelemetry(freshTelemetry.size());
        if (freshTelemetry.isEmpty() && !idleOnline.isEmpty()) {
            return Pool.failed(DispatchAssignResult.failure(DispatchAssignFailReason.TELEMETRY_STALE,
                    "All idle vehicles have stale telemetry beyond threshold "
                            + telemetryFreshnessPolicy.threshold().toSeconds() + "s"));
        }

        List<FleetVehicle> socEligible = freshTelemetry.stream()
                .filter(vehicle -> normalizeSoc(vehicle.getBatteryLevel()) >= energy.getMinAssignableSoc())
                .toList();
        trace.setSocEligible(socEligible.size());
        if (socEligible.isEmpty()) {
            return Pool.failed(DispatchAssignResult.failure(DispatchAssignFailReason.LOW_SOC,
                    "All idle vehicles are below minimum assignable SOC"));
        }

        // §7.2：这五个约束过滤器原本和 SOC 挤在同一层，任何一条不满足都对外报 LOW_SOC ⇒
        // "派单失败原因分布"里的低电量占比其实混进了车型/车队池/配送区/载重/维保。拆开后各报各的；
        // 筛选与诊断共用同一张过滤器表（下面的 survivors 就是逐层存活数），所以消息不会和实际判定漂移。
        List<FleetVehicle> constraintEligible = socEligible;
        Map<String, Integer> survivors = new LinkedHashMap<>();
        String binding = "COMBINATION";
        for (Map.Entry<String, Predicate<FleetVehicle>> filter : orderConstraintFilters(order).entrySet()) {
            constraintEligible = constraintEligible.stream().filter(filter.getValue()).toList();
            survivors.put(filter.getKey(), constraintEligible.size());
            if (constraintEligible.isEmpty()) {
                binding = filter.getKey();
                break;
            }
        }
        if (constraintEligible.isEmpty()) {
            return Pool.failed(DispatchAssignResult.failure(DispatchAssignFailReason.NO_MATCHING_VEHICLE,
                    "No idle vehicle satisfies the order constraints (SOC-passing candidates: "
                            + socEligible.size() + "; survivors per filter " + survivors
                            + "; binding: " + binding + ")"));
        }

        double dropoffDistance = estimateRouteDistance(parkId, pickup, dropoff);
        if (!Double.isFinite(dropoffDistance)) {
            return Pool.failed(DispatchAssignResult.failure(DispatchAssignFailReason.UNREACHABLE,
                    "Dropoff station is not reachable from pickup on the road network"));
        }
        double returnDistance = chargingSessionService.estimateDistanceToNearestChargingPile(
                parkId, dropoff.getCoordLng(), dropoff.getCoordLat());
        if (!Double.isFinite(returnDistance) || returnDistance >= Double.MAX_VALUE / 2) {
            returnDistance = 200D;
        }
        double sharedDistance = dropoffDistance + returnDistance;

        ParkRoadGraph graph = parkRoutePlannerService.loadGraph(parkId);
        Set<String> canReachPickup = graph == null || graph.isEmpty()
                ? Set.of() : parkRoutePlannerService.nodesThatCanReach(parkId, pickup.getX(), pickup.getY());
        List<FleetVehicle> reachableVehicles = new ArrayList<>();
        List<Double> parkDistances = new ArrayList<>();
        int reachableCount = 0;
        for (FleetVehicle vehicle : constraintEligible) {
            Optional<ParkPoint> position = vehiclePositionResolver.toPark(vehicle);
            if (position.isEmpty()) {
                continue;
            }
            ParkPoint at = position.get();
            if (!canReachPickup.isEmpty() && !canReachPickup.contains(graph.nearestNodeCode(at.x(), at.y()))) {
                continue;
            }
            double distance = estimateRouteDistance(parkId, vehicle, at, pickup);
            if (!Double.isFinite(distance)) {
                continue;
            }
            reachableCount++;
            if (canCompleteTaskWithSoc(vehicle, distance + sharedDistance, energy)) {
                reachableVehicles.add(vehicle);
                parkDistances.add(distance);
            }
        }
        trace.setReachable(reachableCount);
        trace.setSocChainEligible(reachableVehicles.size());
        if (reachableCount == 0) {
            return Pool.failed(DispatchAssignResult.failure(DispatchAssignFailReason.UNREACHABLE,
                    "No idle vehicle can reach the pickup station on the road network"));
        }
        if (reachableVehicles.isEmpty()) {
            return Pool.failed(DispatchAssignResult.failure(DispatchAssignFailReason.LOW_SOC,
                    "All reachable idle vehicles lack the charge to complete the full task chain"));
        }

        List<Double> blendedDistances = dispatchGeoDistanceService.applyGeoBlend(reachableVehicles, pickup, parkDistances);
        Map<Long, FleetVehicle> vehiclesById = indexById(reachableVehicles);
        DecisionInput input = new DecisionInput(
                order.getPriority(),
                peakModeService.isPeakMode(parkId),
                automationRuleService.resolvePeakDistanceFactor(parkId, 0.85D),
                toWeights(energy, scoring),
                toCandidateStates(reachableVehicles, blendedDistances, energy));
        // §2.2：每单只解析一次策略并向下传递；OFF/SHADOW 下拿到的都是在位策略，结果不变
        DecisionPolicy policy = policyRouter.selectForOrder(bucketKey);
        DecisionOutcome outcome = policy.decide(input);
        policyRouter.shadowCompare(input, outcome, trace);
        List<RankedCandidate> reachable = outcome.ranked();
        trace.setRanked(reachable);
        trace.setPolicyId(outcome.policyId());
        trace.setPolicyVersion(outcome.policyVersion());
        return new Pool(parkId, pickup, reachable, vehiclesById, null);
    }

    /** 漏斗与打分的产物；{@code failure} 非空表示本单没有可打分候选，原因在 failure 里。 */
    private record Pool(Long parkId,
                        ParkStationResponse pickup,
                        List<RankedCandidate> ranked,
                        Map<Long, FleetVehicle> vehiclesById,
                        DispatchAssignResult failure) {

        static Pool failed(DispatchAssignResult failure) {
            return new Pool(null, null, List.of(), Map.of(), failure);
        }
    }

    private static Map<Long, FleetVehicle> indexById(List<FleetVehicle> vehicles) {
        Map<Long, FleetVehicle> byId = new LinkedHashMap<>(vehicles.size());
        for (FleetVehicle vehicle : vehicles) {
            if (vehicle.getId() != null) {
                byId.put(vehicle.getId(), vehicle);
            }
        }
        return byId;
    }

    private DecisionWeights toWeights(FleetEnergyProperties energy, DispatchScoringProperties scoring) {
        return new DecisionWeights(
                scoring.getWeightDistance(),
                scoring.getWeightSocMargin(),
                scoring.getWeightPluggedStandbyBonus(),
                scoring.getWeightFairness(),
                scoring.getMaxIdleBonus(),
                energy.getFullSoc(),
                DecisionWeights.DEFAULT_PRIORITY_HIGH_FACTOR,
                DecisionWeights.DEFAULT_PRIORITY_LOW_FACTOR,
                DecisionWeights.DEFAULT_PEAK_SOC_DAMPING,
                DecisionWeights.DEFAULT_PLUGGED_BONUS_FALLOFF_METRES);
    }

    private List<DecisionInput.CandidateState> toCandidateStates(List<FleetVehicle> vehicles,
                                                                 List<Double> distances,
                                                                 FleetEnergyProperties energy) {
        List<DecisionInput.CandidateState> states = new ArrayList<>(vehicles.size());
        for (int i = 0; i < vehicles.size(); i++) {
            FleetVehicle vehicle = vehicles.get(i);
            int soc = normalizeSoc(vehicle.getBatteryLevel());
            states.add(new DecisionInput.CandidateState(
                    new DecisionInput.RankedCandidateIdentity(vehicle.getId(), vehicle.getVehicleCode()),
                    soc,
                    distances.get(i),
                    isPluggedFullStandby(vehicle, soc, energy),
                    idleMinutes(vehicle)));
        }
        return states;
    }

    private boolean isPluggedFullStandby(FleetVehicle vehicle, int soc, FleetEnergyProperties energy) {
        Optional<FleetRuntime> runtime = fleetRuntimeService.get(vehicle.getId());
        return runtime.isPresent()
                && Boolean.TRUE.equals(runtime.get().getPluggedIn())
                && "STANDBY".equals(runtime.get().getRuntimeStage())
                && soc == energy.getFullSoc();
    }

    private static long idleMinutes(FleetVehicle vehicle) {
        if (vehicle.getLastReportTime() == null) {
            return 0L;
        }
        return java.time.Duration.between(vehicle.getLastReportTime(), java.time.LocalDateTime.now()).toMinutes();
    }

    private RankedCandidate selectWithMapfReservation(Long parkId, ParkStationResponse pickup,
                                                      List<RankedCandidate> ranked,
                                                      Map<Long, FleetVehicle> vehiclesById) {
        if (!mapfRoutePlannerService.isEnabled()) {
            return ranked.get(0);
        }
        for (RankedCandidate candidate : ranked) {
            FleetVehicle vehicle = vehiclesById.get(candidate.vehicleId());
            Optional<ParkPoint> parkPoint = vehiclePositionResolver.toPark(vehicle);
            if (parkPoint.isEmpty()) {
                continue;
            }
            MapfRoutePlanResult plan = mapfRoutePlannerService.planAndReserve(
                    parkId,
                    vehicle.getId(),
                    parkPoint.get().x(),
                    parkPoint.get().y(),
                    pickup.getX(),
                    pickup.getY());
            if (plan.isSuccess() && plan.isReserved()) {
                return candidate;
            }
        }
        return ranked.isEmpty() ? null : ranked.get(0);
    }

    /** 灰度分桶键：稳定、可复现，同一单重放必须落进同一侧。 */
    private String strategyBucketKey(OrderSnapshot order) {
        return "order:" + (order.getId() != null ? order.getId() : order.getOrderNo());
    }

    private Long resolveParkId(OrderSnapshot order) {
        if (order.getParkId() != null) {
            return order.getParkId();
        }
        ParkStationResponse pickup = parkStationService.requireStation(order.getPickupPointId());
        return pickup.getParkId() != null ? pickup.getParkId() : parkStationService.requireDefaultPark().getId();
    }

    private double estimateRouteDistance(Long parkId, FleetVehicle vehicle, ParkPoint at,
                                         ParkStationResponse station) {
        List<ParkPointResponse> route = buildRouteIfReachable(parkId, at.x(), at.y(), station.getX(), station.getY());
        enrichRouteEndpointsGeo(route, vehicle, station);
        return pathLength(route);
    }

    private double estimateRouteDistance(Long parkId, ParkStationResponse from, ParkStationResponse to) {
        List<ParkPointResponse> route = buildRouteIfReachable(parkId, from.getX(), from.getY(), to.getX(), to.getY());
        enrichRouteEndpointsGeo(route, from, to);
        return pathLength(route);
    }

    private List<ParkPointResponse> buildRouteIfReachable(Long parkId, BigDecimal startX, BigDecimal startY,
                                                         BigDecimal endX, BigDecimal endY) {
        try {
            return parkRoutePlannerService.buildRoute(parkId, startX, startY, endX, endY);
        } catch (BusinessException ex) {
            if ("PARK_ROUTE_NOT_FOUND".equals(ex.getCode())) {
                return List.of();
            }
            throw ex;
        }
    }

    /**
     * Phase 4：为路径的 START/END 端点补全 GPS 坐标。中间节点已由 buildRouteFromNodePath
     * 携带 coordLng/coordLat。补全后 pathLength 可全程使用 haversine，避免米与像素混用。
     * GPS 解析为尽力而为：失败时按示意坐标的两轴比例折算为米（仅 START→node 段受影响）。
     */
    private void enrichRouteEndpointsGeo(List<ParkPointResponse> route, FleetVehicle vehicle,
                                         ParkStationResponse station) {
        if (route == null || route.isEmpty()) {
            return;
        }
        ParkPointResponse start = route.get(0);
        if (start.getLongitude() == null) {
            try {
                dispatchGeoDistanceService.resolveVehicleGeo(vehicle).ifPresent(geo -> {
                    start.setLongitude(geo.longitude());
                    start.setLatitude(geo.latitude());
                });
            } catch (RuntimeException ex) {
                // GPS 解析依赖未就绪（如 fleetGeoResolver 未配置）时回退到 schematic
            }
        }
        enrichEnd(route, station.getCoordLng(), station.getCoordLat());
    }

    private void enrichRouteEndpointsGeo(List<ParkPointResponse> route,
                                         ParkStationResponse from, ParkStationResponse to) {
        if (route == null || route.isEmpty()) {
            return;
        }
        ParkPointResponse start = route.get(0);
        if (start.getLongitude() == null && from.getCoordLng() != null && from.getCoordLat() != null) {
            start.setLongitude(from.getCoordLng());
            start.setLatitude(from.getCoordLat());
        }
        enrichEnd(route, to.getCoordLng(), to.getCoordLat());
    }

    private void enrichEnd(List<ParkPointResponse> route, BigDecimal endLng, BigDecimal endLat) {
        int last = route.size() - 1;
        ParkPointResponse end = route.get(last);
        if (end.getLongitude() == null && endLng != null && endLat != null) {
            end.setLongitude(endLng);
            end.setLatitude(endLat);
        }
    }

    private boolean canCompleteTaskWithSoc(FleetVehicle vehicle, double distance, FleetEnergyProperties energy) {
        double metersPerPercent = Math.max(50D, energy.getBusyDrainMetersPerPercent());
        double consumedSoc = Math.ceil(distance / metersPerPercent);
        return normalizeSoc(vehicle.getBatteryLevel()) - consumedSoc >= energy.getMinAssignableSoc();
    }

    private int normalizeSoc(Integer batteryLevel) {
        return batteryLevel == null ? 100 : batteryLevel;
    }

    /**
     * SOC 之外的派单约束，**同一张表既用来筛车、也用来报"是哪一层把候选清零"**（§7.2）。
     * 顺序即诊断顺序：维保 → 车型 → 车队池 → 配送区 → 载重。新增约束只改这里，
     * 不要再往调用点塞 filter —— 一旦两处不一致，失败原因就会又开始骗人。
     */
    private Map<String, Predicate<FleetVehicle>> orderConstraintFilters(OrderSnapshot order) {
        Map<String, Predicate<FleetVehicle>> filters = new LinkedHashMap<>();
        filters.put("MAINTENANCE", vehicle -> !isUnderMaintenance(vehicle));
        filters.put("VEHICLE_TYPE", vehicle -> matchesRequiredVehicleType(order, vehicle));
        filters.put("FLEET_POOL", PilotFleetSupport::matchesOrderFleet);
        filters.put("LOAD_CAPACITY", vehicle -> matchesLoadCapacity(order, vehicle));
        return filters;
    }

    private boolean isUnderMaintenance(FleetVehicle vehicle) {
        // listAssignableVehicles 已按 IDLE 过滤，此处对 UNAVAILABLE（维保中）再做一次防御性过滤
        return "UNAVAILABLE".equals(vehicle.getDispatchStatus());
    }

    private boolean matchesRequiredVehicleType(OrderSnapshot order, FleetVehicle vehicle) {
        if (order.getRouteId() == null) {
            return true;
        }
        return dispatchRouteService.findRoute(order.getRouteId())
                .map(DispatchRouteEntity::getRequiredVehicleType)
                .map(required -> required == null || required.isBlank()
                        || required.equalsIgnoreCase(vehicle.getVehicleType())
                        || "GENERAL".equalsIgnoreCase(vehicle.getVehicleType()))
                .orElse(true);
    }

    private boolean matchesLoadCapacity(OrderSnapshot order, FleetVehicle vehicle) {
        Integer capacity = vehicle.getMaxLoadCapacity();
        if (capacity == null || capacity <= 0) {
            return true; // 未配置载重则跳过
        }
        if (order.getWeight() == null || order.getWeight().compareTo(BigDecimal.ZERO) <= 0) {
            return true;
        }
        return order.getWeight().compareTo(BigDecimal.valueOf(capacity)) <= 0;
    }

    private double pathLength(List<ParkPointResponse> route) {
        if (route == null || route.size() < 2) {
            return Double.POSITIVE_INFINITY;
        }
        double total = 0D;
        ParkPointResponse previous = route.get(0);
        for (int i = 1; i < route.size(); i++) {
            ParkPointResponse current = route.get(i);
            // Phase 4：当两端均携带 GPS 时用 haversine（米），否则用示意坐标折算为米。
            if (previous.getLongitude() != null && previous.getLatitude() != null
                    && current.getLongitude() != null && current.getLatitude() != null) {
                total += com.fsd.dispatch.geo.GeoPolygonUtils.haversineMeters(
                        new com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint(
                                previous.getLongitude(), previous.getLatitude()),
                        new com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint(
                                current.getLongitude(), current.getLatitude()));
            } else {
                if (current.getX() == null || current.getY() == null
                        || previous.getX() == null || previous.getY() == null) {
                    return Double.POSITIVE_INFINITY;
                }
                total += Math.hypot(
                        (current.getX().doubleValue() - previous.getX().doubleValue()) * ParkRoadGraph.METRES_PER_PX_X,
                        (current.getY().doubleValue() - previous.getY().doubleValue()) * ParkRoadGraph.METRES_PER_PX_Y);
            }
            previous = current;
        }
        return total;
    }
}
