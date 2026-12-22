package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fsd.common.enums.VehicleLinkMode;import com.fsd.dispatch.fleet.PilotFleetSupport;
import com.fsd.dispatch.fleet.model.FleetRuntime;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.fleet.service.FleetSnapshotAssembler;
import com.fsd.dispatch.config.ParkPilotProperties;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.entity.ParkEntity;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.dispatch.service.ParkGeofenceService;
import com.fsd.dispatch.service.ParkingFacilityService;
import com.fsd.dispatch.service.ParkPilotService;
import com.fsd.dispatch.service.ParkRoutePlannerService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.vo.ParkGeofenceResponse;
import com.fsd.dispatch.vo.ParkLayoutResponse;
import com.fsd.dispatch.vo.ParkOverviewResponse;
import com.fsd.dispatch.vo.ParkResponse;
import com.fsd.dispatch.vo.ParkOrderSnapshotListResponse;
import com.fsd.dispatch.vo.ParkOrderSnapshotResponse;
import com.fsd.dispatch.vo.ParkPointResponse;
import com.fsd.dispatch.vo.ParkRoadNodeResponse;
import com.fsd.dispatch.vo.ParkRoadSegmentResponse;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.dispatch.vo.ParkTrackResponse;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.vo.ParkVehicleSnapshotResponse;
import com.fsd.order.mapper.OrderMapper;
import com.fsd.vehicle.entity.VehicleEntity;
import com.fsd.vehicle.mapper.VehicleMapper;
import com.fsd.order.entity.OrderEntity;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class ParkPilotServiceImpl implements ParkPilotService {

    private final ParkPilotProperties parkPilotProperties;
    private final ParkStationService parkStationService;
    private final ParkPilotSimulationService parkPilotSimulationService;
    private final VehicleMapper vehicleMapper;
    private final ParkRoutePlannerService parkRoutePlannerService;
    private final OrderMapper orderMapper;
    private final DispatchTaskMapper dispatchTaskMapper;
    private final FleetRuntimeService fleetRuntimeService;
    private final FleetSnapshotAssembler fleetSnapshotAssembler;
    private final ParkGeofenceService parkGeofenceService;
    private final com.fsd.dispatch.geo.VehiclePositionResolver vehiclePositionResolver;
    private final ParkingFacilityService parkingFacilityService;
    private final com.fsd.dispatch.geo.local.DbRoadGraphRouteService dbRoadGraphRouteService;

    /**
     * 整园快照的请求合流（性能优化方案 P0-2）。数据源头是 500ms 一次的仿真 tick —— 500ms 内这份
     * 快照根本不会变，而 {@code /park/vehicles}、{@code /park/orders}、每秒广播调度器、SSE 四条路
     * 各自独立重跑一次组装（一次 = 41 次 MySQL SELECT + 70 次 Redis 往返，见 loadVehicleSnapshots）。
     *
     * <p>键用 {@code Optional}：{@code parkId == null} 是"全园区"语义，不是"园区 0"，
     * 拿哨兵 Long 去代表它随时会和真实自增 id 撞车。
     *
     * <p>选 {@code expireAfterWrite} 而不是 {@code refreshAfterWrite}：500ms 是对调用方承诺的新鲜度
     * 上界，refreshAfterWrite 允许把跨过一个 tick 的旧值发出去。Caffeine 的 LoadingCache 到期后
     * 只放一个线程进 loader、其余等同一个结果，这已经是方案要的"单飞合流"。
     *
     * <p><b>前提是单副本</b>（README 副本模型）：这是 JVM 内缓存，多副本会各持一份、各自重建，
     * 且各副本 TTL 相位不同 ⇒ 同一时刻不同实例给出的快照能差一个 TTL。真要横向扩展，前置工作是
     * 先解决 13 个 {@code @Scheduled} 无分布式锁，而不是把这层缓存挪到 Redis。
     */
    private static final Duration SNAPSHOT_TTL = Duration.ofMillis(500);

    /** maximumSize 是给 {@code parkId} 查询参数兜底的：键空间由调用方决定，不能不限。 */
    private final LoadingCache<Optional<Long>, List<ParkVehicleSnapshotResponse>> vehicleSnapshotCache =
            Caffeine.newBuilder()
                    .expireAfterWrite(SNAPSHOT_TTL)
                    .maximumSize(64)
                    // lambda 而非 this::method —— SpotBugs 4.9 会把字段初始化里的方法引用
                    // 误解析成构造器直呼可覆写方法（MC_OVERRIDABLE_METHOD_CALL_IN_CONSTRUCTOR）。
                    .build(key -> loadVehicleSnapshots(key));

    private final LoadingCache<Optional<Long>, ParkOrderSnapshotListResponse> orderSnapshotCache =
            Caffeine.newBuilder()
                    .expireAfterWrite(SNAPSHOT_TTL)
                    .maximumSize(64)
                    .build(key -> loadOrderSnapshots(key));

    public ParkPilotServiceImpl(ParkPilotProperties parkPilotProperties,
                                ParkStationService parkStationService,
                                ParkPilotSimulationService parkPilotSimulationService,
                                VehicleMapper vehicleMapper,
                                ParkRoutePlannerService parkRoutePlannerService,
                                OrderMapper orderMapper,
                                DispatchTaskMapper dispatchTaskMapper,
                                FleetRuntimeService fleetRuntimeService,
                                FleetSnapshotAssembler fleetSnapshotAssembler,
                                ParkGeofenceService parkGeofenceService,
                                com.fsd.dispatch.geo.VehiclePositionResolver vehiclePositionResolver,
                                ParkingFacilityService parkingFacilityService,
                                com.fsd.dispatch.geo.local.DbRoadGraphRouteService dbRoadGraphRouteService) {
        this.parkPilotProperties = parkPilotProperties;
        this.parkStationService = parkStationService;
        this.parkPilotSimulationService = parkPilotSimulationService;
        this.vehicleMapper = vehicleMapper;
        this.parkRoutePlannerService = parkRoutePlannerService;
        this.orderMapper = orderMapper;
        this.dispatchTaskMapper = dispatchTaskMapper;
        this.fleetRuntimeService = fleetRuntimeService;
        this.fleetSnapshotAssembler = fleetSnapshotAssembler;
        this.parkGeofenceService = parkGeofenceService;
        this.vehiclePositionResolver = vehiclePositionResolver;
        this.parkingFacilityService = parkingFacilityService;
        this.dbRoadGraphRouteService = dbRoadGraphRouteService;
    }

    @Override
    public List<ParkResponse> listParks() {
        return parkStationService.listActiveParks();
    }

    @Override
    public ParkLayoutResponse getLayout() {
        return getLayout(parkStationService.requireDefaultPark().getId());
    }

    @Override
    public ParkLayoutResponse getLayout(Long parkId) {
        if (parkId == null) {
            return getLayout();
        }
        ParkEntity park = parkStationService.requirePark(parkId);
        return ParkLayoutResponse.builder()
                .enabled(parkPilotProperties.isEnabled())
                .parkId(park.getId())
                .parkCode(park.getParkCode())
                .parkName(park.getParkName())
                .width(resolveMapDimension(park.getMapWidth(), parkPilotProperties.getWidth()))
                .height(resolveMapDimension(park.getMapHeight(), parkPilotProperties.getHeight()))
                .minZoom(resolveMapDimension(park.getMinZoom(), parkPilotProperties.getMinZoom()))
                .maxZoom(resolveMapDimension(park.getMaxZoom(), parkPilotProperties.getMaxZoom()))
                .vehicleSpeedPxPerSecond(park.getVehicleSpeedPxPerSecond() != null
                        ? park.getVehicleSpeedPxPerSecond()
                        : parkPilotProperties.getVehicleSpeedPxPerSecond())
                .xFieldAlias(parkPilotProperties.getXFieldAlias())
                .yFieldAlias(parkPilotProperties.getYFieldAlias())
                .centerLng(resolveCenterLng(park))
                .centerLat(resolveCenterLat(park))
                .mapProvider(resolveMapProvider(park))
                .roadGeoSegments(dbRoadGraphRouteService == null
                        ? List.of() : dbRoadGraphRouteService.roadSegments(parkId))
                .stations(listStations(parkId))
                // 车位层来自 t_parking_slot。原来这里给的是 application.yml 的 P1..P6 ——
                // 那组是老示意图像素坐标（x=80..200 / y=700..740），对现役 1600×1854 画布没有意义，
                // 而真 35 个待命位从没进过响应，于是"车明明停在位上"在大屏上读起来像乱停。
                .parkingSpots(parkingFacilityService.listSlotMarkers(parkId))
                .roadNodes(parkPilotProperties.getRoadNodes().stream()
                        .map(node -> ParkRoadNodeResponse.builder()
                                .code(node.getCode())
                                .x(node.getX())
                                .y(node.getY())
                                .build())
                        .toList())
                .roadSegments(parkPilotProperties.getRoadSegments().stream()
                        .map(segment -> ParkRoadSegmentResponse.builder()
                                .from(segment.getFrom())
                                .to(segment.getTo())
                                .build())
                        .toList())
                .build();
    }

    @Override
    public List<ParkStationResponse> listStations() {
        return listStations(parkStationService.requireDefaultPark().getId());
    }

    @Override
    public List<ParkStationResponse> listStations(Long parkId) {
        return parkStationService.listStations(parkId);
    }

    @Override
    public ParkStationResponse getStation(Long stationId) {
        return parkStationService.requireStation(stationId);
    }

    private Integer resolveMapDimension(Integer parkValue, Integer fallback) {
        return parkValue != null ? parkValue : fallback;
    }

    private BigDecimal resolveCenterLng(ParkEntity park) {
        if (park.getCenterLng() != null) {
            return park.getCenterLng();
        }
        ParkPilotProperties.GeoConfig geo = parkPilotProperties.getGeo();
        return geo != null && geo.isEnabled() ? geo.getAnchorLng() : null;
    }

    private BigDecimal resolveCenterLat(ParkEntity park) {
        if (park.getCenterLat() != null) {
            return park.getCenterLat();
        }
        ParkPilotProperties.GeoConfig geo = parkPilotProperties.getGeo();
        return geo != null && geo.isEnabled() ? geo.getAnchorLat() : null;
    }

    private String resolveMapProvider(ParkEntity park) {
        if ("PARK_DIAGRAM".equalsIgnoreCase(park.getMapProvider())) {
            return "PARK_DIAGRAM";
        }
        ParkPilotProperties.GeoConfig geo = parkPilotProperties.getGeo();
        return geo != null && geo.isEnabled() ? "LEAFLET" : null;
    }

    @Override
    public VehicleEntity selectNearestVehicle(List<VehicleEntity> candidates, Long stationId) {
        ParkStationResponse station = getStation(stationId);
        return candidates.stream()
                .min(Comparator.comparingDouble(vehicle -> calculateRouteDistance(vehicle, station)))
                .orElseThrow(() -> new BusinessException("VEHICLE_NOT_ASSIGNABLE", "Vehicle is not assignable"));
    }

    @Override
    public List<ParkVehicleSnapshotResponse> listVehicleSnapshots() {
        return listVehicleSnapshots(null);
    }

    @Override
    public List<ParkVehicleSnapshotResponse> listVehicleSnapshots(Long parkId) {
        return vehicleSnapshotCache.get(Optional.ofNullable(parkId));
    }

    /**
     * 整园车队快照的真组装（缓存未命中时才走）。
     *
     * <p>一次 = 一遍 t_vehicle 全表读 + 每台车一次 Redis 运行态读与一次回写，实测稳态
     * 41 次 MySQL SELECT + 70 次 Redis 往返（{@code /api/admin/park/vehicles} 连打 10 次取均值）。
     * 数据源头是 500ms 一次的仿真 tick，所以 500ms 内这份结果根本不会变 —— 交给上面的缓存合流。
     */
    private List<ParkVehicleSnapshotResponse> loadVehicleSnapshots(Optional<Long> parkKey) {
        Long parkId = parkKey.orElse(null);
        parkPilotSimulationService.initializeVehiclesIfNeeded();
        List<VehicleEntity> vehicles = vehicleMapper.selectList(null).stream()
                .filter(vehicle -> vehicle.getDeleted() == null || vehicle.getDeleted() == 0)
                .filter(vehicle -> parkId == null || parkId.equals(vehicle.getParkId()))
                .filter(vehicle -> isMonitorVehicle(vehicle.getVehicleCode()))
                .toList();
        List<VehicleEntity> simVehicles = vehicles.stream().filter(this::isSimulationVehicle).toList();
        List<VehicleEntity> realVehicles = vehicles.stream().filter(this::isRealVehicle).toList();

        List<ParkVehicleSnapshotResponse> snapshots = new ArrayList<>();
        if (!simVehicles.isEmpty()) {
            snapshots.addAll(parkPilotSimulationService.buildSnapshots(simVehicles));
        }
        for (VehicleEntity realVehicle : realVehicles) {
            FleetRuntime runtime = fleetRuntimeService.get(realVehicle.getId()).orElse(null);
            snapshots.add(fleetSnapshotAssembler.assemble(realVehicle, runtime));
        }
        return snapshots.stream()
                .sorted(Comparator.comparing(ParkVehicleSnapshotResponse::getVehicleCode))
                .toList();
    }

    private boolean isMonitorVehicle(String vehicleCode) {
        return vehicleCode != null
                && (PilotFleetSupport.isPilotSimVehicleCode(vehicleCode)
                || vehicleCode.startsWith("REAL-")
                || vehicleCode.startsWith("VDA5050-"));
    }

    private boolean isSimulationVehicle(VehicleEntity vehicle) {
        return VehicleLinkMode.isSimulated(vehicle.getLinkMode());
    }

    private boolean isRealVehicle(VehicleEntity vehicle) {
        return VehicleLinkMode.issuesExternalCommands(vehicle.getLinkMode());
    }

    @Override
    public ParkOrderSnapshotListResponse listOrderSnapshots() {
        return listOrderSnapshots(null);
    }

    @Override
    public ParkOrderSnapshotListResponse listOrderSnapshots(Long parkId) {
        return orderSnapshotCache.get(Optional.ofNullable(parkId));
    }

    /** 上屏条数：与收敛前一致（原来就是读全表后 {@code limit(20)}），这一项改的是"读多少行"，不是"给几条"。 */
    private static final int ORDER_SNAPSHOT_LIMIT = 20;

    /**
     * 候选窗：按主键倒序读这么多行就停 ⇒ 读侧成本与表大小无关。
     * 3 倍上屏数是为了吸收"窗内混着别的园区/孤儿站点的单"，与 {@code buildTrackSnapshot} 同一口径。
     */
    private static final int ORDER_SNAPSHOT_CANDIDATE_WINDOW = ORDER_SNAPSHOT_LIMIT * 3;

    /** 终态单还露多久：超出就交给报表/分页接口，大屏快照不背历史。 */
    private static final Duration ORDER_SNAPSHOT_RECENT_WINDOW = Duration.ofHours(24);

    /**
     * 整园订单快照的真组装（缓存未命中时才走）。
     *
     * <p>三处无界读都在这里收掉（性能优化方案 P0-3）：
     * <ul>
     *   <li>订单：原来 {@code selectList(null)} 把整张 t_order 读回内存再排序，积压上来这条读线性变差；
     *       现在按主键倒序读一个固定候选窗就停，谓词是"非终态 OR 24h 内动过"。</li>
     *   <li>任务：原来 {@code dispatchTaskMapper.selectList(null)} 全表读整张任务表建索引；
     *       现在只按上屏的那 ≤20 条单批量回查（复用 {@code loadTasksFor}）。</li>
     *   <li>站点：原来每行两次 {@code requireStation}（20 行 = 40 次回查，占这条读 41 次 SELECT 里的 40 次）；
     *       现在复用本方法一开始就读回来的那张园区站点表。取送点标签拿不到就留 null，
     *       不再让一个孤儿站点引用把整轮轮询打成 500。</li>
     * </ul>
     *
     * <p>内嵌的 {@code listVehicleSnapshots()} 走 P0-2 那条缓存，车队不会再被订单读重铺一遍。
     */
    private ParkOrderSnapshotListResponse loadOrderSnapshots(Optional<Long> parkKey) {
        Long parkId = parkKey.orElse(null);
        ParkEntity park = parkId == null
                ? parkStationService.requireDefaultPark()
                : parkStationService.requirePark(parkId);
        Map<Long, ParkStationResponse> stationById = parkStationService.listStations(park.getId()).stream()
                .collect(Collectors.toMap(ParkStationResponse::getStationId, Function.identity(),
                        (left, right) -> left, LinkedHashMap::new));

        java.time.LocalDateTime windowStart = java.time.LocalDateTime.now().minus(ORDER_SNAPSHOT_RECENT_WINDOW);
        List<OrderEntity> inWindow = orderMapper.selectList(Wrappers.<OrderEntity>lambdaQuery()
                        .eq(OrderEntity::getDeleted, 0)
                        .and(condition -> condition.notIn(OrderEntity::getStatus, TERMINAL_ORDER_STATUSES)
                                .or().ge(OrderEntity::getUpdatedAt, windowStart))
                        .orderByDesc(OrderEntity::getId)
                        .last("LIMIT " + ORDER_SNAPSHOT_CANDIDATE_WINDOW))
                .stream()
                .filter(order -> matchesParkOrder(order, park.getId(), stationById.keySet()))
                .toList();

        List<OrderEntity> visible = inWindow.stream()
                .sorted(Comparator.comparing(OrderEntity::getUpdatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(ORDER_SNAPSHOT_LIMIT)
                .toList();

        Map<Long, DispatchTaskEntity> taskById = loadTasksFor(visible);
        Map<Long, ParkVehicleSnapshotResponse> vehicleByTaskId = listVehicleSnapshots().stream()
                .filter(vehicle -> vehicle.getCurrentTaskId() != null)
                .collect(Collectors.toMap(ParkVehicleSnapshotResponse::getCurrentTaskId, Function.identity(), (left, right) -> left));

        return ParkOrderSnapshotListResponse.builder()
                .items(visible.stream()
                        // 未派到车的单 dispatchTaskId 就是 null，而 loadTasksFor 的空返回是不可变 Map
                        // ——对 null 键直接 NPE。这一句判空是它唯一的调用方约定（buildTrackSnapshot 同形）。
                        .map(order -> toOrderSnapshot(order,
                                order.getDispatchTaskId() == null ? null : taskById.get(order.getDispatchTaskId()),
                                vehicleByTaskId, stationById))
                        .toList())
                // 窗被填满 = 窗后面还有没读到的行；窗没满但匹配数大于上屏数 = 被 limit 切掉。
                // 两种都算"这份列表不代表全部"，因为调用方分不清。
                .truncated(inWindow.size() >= ORDER_SNAPSHOT_CANDIDATE_WINDOW || inWindow.size() > visible.size())
                .build();
    }

    /** "这一单不用再追踪了"的终态集合：自动挑单、activeCount 与精简行的阶段判定共用这一份定义。 */
    private static final List<String> TERMINAL_ORDER_STATUSES = List.of("COMPLETED", "FAILED", "CANCELLED");

    @Override
    public ParkTrackResponse buildTrackSnapshot(Long parkId, Long orderId, int recentLimit) {
        ParkEntity park = parkId == null ? parkStationService.requireDefaultPark() : parkStationService.requirePark(parkId);
        // 一次读回园区站点表：既是"这一单属不属于本园区"的判据集合，也是精简行的标签来源。
        // 精简行原来按行 requireStation（8 条单 = 16 次回查），而这张表本来就已经读过了。
        Map<Long, ParkStationResponse> parkStations = parkStationService.listStations(park.getId()).stream()
                .collect(Collectors.toMap(ParkStationResponse::getStationId, Function.identity(),
                        (left, right) -> left, LinkedHashMap::new));
        Set<Long> parkStationIds = parkStations.keySet();
        int limit = Math.min(Math.max(recentLimit, 1), 20);

        // 最近列表：按主键倒序取一小撮候选，再按园区归属过滤。
        // 为什么不像 listOrderSnapshots 那样 selectList(null) 再在内存里排序：那条在读侧是 O(全表)，
        // 手机页每 1.5 s 打一次 —— 本机预压实测"积压 968 单时 tracking_poll p95 从 155 ms 涨到 1.07 s"
        // 就是它，体积也只是次要的那一半。
        // 为什么按 id 不按 updated_at：t_order 实测没有 updated_at 索引（只有 idx_park_id 与
        // idx_status_created_at），按 updated_at 排会全表 filesort，等于把省下的开销换个地方付；
        // id 单调递增，"最新的一单"与产品语义一致。
        // 候选取 limit×3：吸收候选里混着别的园区/站点已删的单被过滤掉的情况。
        List<OrderEntity> candidates = orderMapper.selectList(Wrappers.<OrderEntity>lambdaQuery()
                        .eq(OrderEntity::getDeleted, 0)
                        .orderByDesc(OrderEntity::getId)
                        .last("LIMIT " + (limit * 3)))
                .stream()
                .filter(order -> matchesParkOrder(order, park.getId(), parkStationIds))
                .limit(limit)
                .toList();

        Map<Long, DispatchTaskEntity> taskById = loadTasksFor(candidates);

        OrderEntity tracked;
        if (orderId != null) {
            OrderEntity byId = orderMapper.selectById(orderId);
            if (byId == null || (byId.getDeleted() != null && byId.getDeleted() != 0)) {
                throw new BusinessException("ORDER_NOT_FOUND", "订单不存在或已删除");
            }
            if (!matchesParkOrder(byId, park.getId(), parkStationIds)) {
                throw new BusinessException("PARK_SCOPE_DENIED", "记录不属于当前园区");
            }
            tracked = byId;
        } else {
            tracked = candidates.stream()
                    .filter(order -> !isTerminalOrder(order.getStatus()))
                    .findFirst()
                    .orElse(candidates.isEmpty() ? null : candidates.get(0));
        }

        ParkOrderSnapshotResponse orderSnapshot = null;
        ParkVehicleSnapshotResponse vehicleSnapshot = null;
        if (tracked != null) {
            DispatchTaskEntity task = tracked.getDispatchTaskId() == null
                    ? null
                    : dispatchTaskMapper.selectById(tracked.getDispatchTaskId());
            vehicleSnapshot = snapshotOfTrackedVehicle(task);
            Map<Long, ParkVehicleSnapshotResponse> vehicleByTaskId = task == null || vehicleSnapshot == null
                    ? Map.of()
                    : Map.of(task.getId(), vehicleSnapshot);
            orderSnapshot = toOrderSnapshot(tracked, task, vehicleByTaskId, parkStations);
        }

        return ParkTrackResponse.builder()
                .order(orderSnapshot)
                .vehicle(vehicleSnapshot)
                .activeCount(orderMapper.selectCount(Wrappers.<OrderEntity>lambdaQuery()
                        .eq(OrderEntity::getParkId, park.getId())
                        .eq(OrderEntity::getDeleted, 0)
                        .notIn(OrderEntity::getStatus, TERMINAL_ORDER_STATUSES)))
                .recentOrders(candidates.stream()
                        // 派发中的单 dispatchTaskId 为 null，不能直接拿去 get：loadTasksFor 在"候选一条
                        // 任务都没配上"时返回 Map.of()，而 JDK 的不可变 Map 对 null 键**抛 NPE**（HashMap
                        // 才返回 null）。本机 k8s 集群压测实测：候选窗口全是 WAITING_DISPATCH 的那些次
                        // 轮询因此 500，占移动页请求 48%。
                        .map(order -> toRecentOrder(order, order.getDispatchTaskId() == null
                                ? null : taskById.get(order.getDispatchTaskId()), parkStations))
                        .toList())
                .build();
    }

    /**
     * P2-01：个人订单历史分页。读取范围是"该 clientId 的全部订单"，
     * 不受整园快照的 20 条 / 24 小时窗口限制。
     */
    @Override
    public com.fsd.common.model.PageResponse<ParkOrderSnapshotResponse> listOrderHistoryByClient(
            String clientId, Long parkId, int pageNo, int pageSize) {
        String owner = clientId == null ? "" : clientId.trim();
        if (!owner.matches("^[A-Za-z0-9._:-]{8,64}$")) {
            throw new BusinessException("ORDER_CLIENT_ID_INVALID",
                    "clientId 格式非法：仅允许字母数字与 . _ : -，长度 8-64");
        }
        int page = Math.max(1, pageNo);
        int size = Math.min(Math.max(1, pageSize), 50);
        var wrapper = Wrappers.<OrderEntity>lambdaQuery()
                .eq(OrderEntity::getDeleted, 0)
                .eq(OrderEntity::getCreatedBy, owner)
                .orderByDesc(OrderEntity::getId);
        if (parkId != null) {
            wrapper.eq(OrderEntity::getParkId, parkId);
        }
        var orderPage = orderMapper.selectPage(
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(page, size), wrapper);
        List<OrderEntity> orders = orderPage.getRecords();
        Map<Long, DispatchTaskEntity> taskById = loadTasksFor(orders);
        // 历史可能跨园区：按订单所属园区分别加载站点表，避免拿错园区的标签。
        Map<Long, Map<Long, ParkStationResponse>> stationsByPark = orders.stream()
                .map(OrderEntity::getParkId)
                .filter(Objects::nonNull)
                .distinct()
                .collect(Collectors.toMap(Function.identity(), this::stationMapOfPark));
        Map<Long, ParkVehicleSnapshotResponse> vehicleByTaskId = snapshotVehiclesByTask(taskById.values());
        List<ParkOrderSnapshotResponse> records = orders.stream()
                .map(order -> toOrderSnapshot(order, order.getDispatchTaskId() == null
                        ? null
                        : taskById.get(order.getDispatchTaskId()), vehicleByTaskId,
                        stationsByPark.getOrDefault(order.getParkId(), Map.of())))
                .toList();
        return com.fsd.common.model.PageResponse.<ParkOrderSnapshotResponse>builder()
                .total(orderPage.getTotal())
                .pageNo(page)
                .pageSize(size)
                .records(records)
                .build();
    }

    private Map<Long, ParkStationResponse> stationMapOfPark(Long parkId) {
        try {
            return parkStationService.listStations(parkId).stream()
                    .collect(Collectors.toMap(ParkStationResponse::getStationId, Function.identity(),
                            (left, right) -> left, LinkedHashMap::new));
        } catch (RuntimeException ex) {
            // 园区被删/站点读取失败只影响该页的站点标签，不应让整页历史 500。
            return Map.of();
        }
    }

    /** 一次批量取候选订单对应的任务，避免按行回查（候选最多 20 条）。 */
    private Map<Long, DispatchTaskEntity> loadTasksFor(List<OrderEntity> orders) {
        Set<Long> taskIds = orders.stream()
                .map(OrderEntity::getDispatchTaskId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (taskIds.isEmpty()) {
            return Map.of();
        }
        return dispatchTaskMapper.selectBatchIds(taskIds).stream()
                .filter(task -> task.getDeleted() == null || task.getDeleted() == 0)
                .collect(Collectors.toMap(DispatchTaskEntity::getId, Function.identity(), (left, right) -> left));
    }

    /**
     * P1-03：一页历史里的车辆按页批读。
     *
     * <p>之前逐任务 {@code snapshotOfTrackedVehicle}：每条任务一次 t_vehicle 回查，SIM 车还要各自
     * 走一遍 buildSnapshots（含 Redis 运行态读）。一页 50 条就是 50 次车辆读；这里收成一次
     * {@code selectBatchIds} + 一次仿真快照装配。</p>
     */
    private Map<Long, ParkVehicleSnapshotResponse> snapshotVehiclesByTask(Collection<DispatchTaskEntity> tasks) {
        List<Long> vehicleIds = tasks.stream()
                .map(DispatchTaskEntity::getVehicleId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (vehicleIds.isEmpty()) {
            return Map.of();
        }
        List<VehicleEntity> vehicles = vehicleMapper.selectBatchIds(vehicleIds).stream()
                .filter(vehicle -> vehicle.getDeleted() == null || vehicle.getDeleted() == 0)
                .filter(vehicle -> isMonitorVehicle(vehicle.getVehicleCode()))
                .toList();
        if (vehicles.isEmpty()) {
            return Map.of();
        }
        Map<Long, ParkVehicleSnapshotResponse> byVehicleId = new LinkedHashMap<>();
        List<VehicleEntity> simVehicles = vehicles.stream().filter(this::isSimulationVehicle).toList();
        if (!simVehicles.isEmpty()) {
            for (ParkVehicleSnapshotResponse snapshot : parkPilotSimulationService.buildSnapshots(simVehicles)) {
                byVehicleId.put(snapshot.getVehicleId(), snapshot);
            }
        }
        for (VehicleEntity realVehicle : vehicles.stream().filter(this::isRealVehicle).toList()) {
            FleetRuntime runtime = fleetRuntimeService.get(realVehicle.getId()).orElse(null);
            ParkVehicleSnapshotResponse snapshot = fleetSnapshotAssembler.assemble(realVehicle, runtime);
            byVehicleId.put(realVehicle.getId(), snapshot);
        }
        Map<Long, ParkVehicleSnapshotResponse> byTaskId = new LinkedHashMap<>();
        for (DispatchTaskEntity task : tasks) {
            ParkVehicleSnapshotResponse snapshot = task.getVehicleId() == null
                    ? null
                    : byVehicleId.get(task.getVehicleId());
            if (snapshot != null) {
                byTaskId.put(task.getId(), snapshot);
            }
        }
        return byTaskId;
    }

    /**
     * 只构建**这一辆**车的快照。
     *
     * <p>不复用 listVehicleSnapshots(parkId)：那函数除了把 35 台车连同三条折线一起装配出来，
     * 还会先调 initializeVehiclesIfNeeded()，并对每台车 publishTelemetry —— 一个被 1.5 s 轮询一次的
     * 只读接口不该每次重铺车队并写遥测。这里 SIM 行走 buildSnapshots(List.of(vehicle))（与整园读法
     * 逐字一致，只是只有一台），真行走 fleetSnapshotAssembler。
     */
    private ParkVehicleSnapshotResponse snapshotOfTrackedVehicle(DispatchTaskEntity task) {
        if (task == null || task.getVehicleId() == null) {
            return null;
        }
        VehicleEntity vehicle = vehicleMapper.selectById(task.getVehicleId());
        if (vehicle == null
                || (vehicle.getDeleted() != null && vehicle.getDeleted() != 0)
                || !isMonitorVehicle(vehicle.getVehicleCode())) {
            return null;
        }
        if (isSimulationVehicle(vehicle)) {
            List<ParkVehicleSnapshotResponse> one = parkPilotSimulationService.buildSnapshots(List.of(vehicle));
            return one.isEmpty() ? null : one.get(0);
        }
        FleetRuntime runtime = fleetRuntimeService.get(vehicle.getId()).orElse(null);
        return fleetSnapshotAssembler.assemble(vehicle, runtime);
    }

    /**
     * 切换芯片用的精简行。runtimeStage 刻意**不**带车队实时阶段（那是 resolveRuntimeStage 收到
     * vehicleSnapshot 时才有的口径）：这里只需要"这单还在不在跑"，为此把 N 台车快照读回来
     * 就把这个接口的意义抵消了。精确阶段由 order/vehicle 两个完整快照提供。
     */
    private ParkTrackResponse.RecentOrder toRecentOrder(OrderEntity order, DispatchTaskEntity task,
                                                        Map<Long, ParkStationResponse> parkStations) {
        // 站点在这份响应里只是标签来源：拿不到就留 null，绝不让一次轮询因为一个孤儿站点引用而 500
        ParkStationResponse pickup = parkStations.get(order.getPickupPointId());
        ParkStationResponse dropoff = parkStations.get(order.getDropoffPointId());
        return ParkTrackResponse.RecentOrder.builder()
                .orderId(order.getId())
                .orderNo(order.getOrderNo())
                .orderStatus(order.getStatus())
                .runtimeStage(resolveRuntimeStage(order, task, null))
                .vehicleId(task == null ? null : task.getVehicleId())
                .pickupStationCode(pickup == null ? null : pickup.getStationCode())
                .pickupStationArea(pickup == null ? null : pickup.getArea())
                .dropoffStationCode(dropoff == null ? null : dropoff.getStationCode())
                .dropoffStationArea(dropoff == null ? null : dropoff.getArea())
                .build();
    }

    private boolean isTerminalOrder(String status) {
        return TERMINAL_ORDER_STATUSES.contains(status);
    }

    private double calculateRouteDistance(VehicleEntity vehicle, ParkStationResponse station) {
        Optional<com.fsd.dispatch.geo.ParkGeoTransformService.ParkPoint> parkPoint =
                vehiclePositionResolver.toPark(vehicle);
        if (parkPoint.isEmpty()) {
            return Double.MAX_VALUE;
        }
        BigDecimal currentX = parkPoint.get().x();
        BigDecimal currentY = parkPoint.get().y();
        try {
            Long parkId = station.getParkId() != null
                    ? station.getParkId()
                    : parkStationService.requireDefaultPark().getId();
            return calculatePathLength(parkRoutePlannerService.buildRoute(
                    parkId, currentX, currentY, station.getX(), station.getY()));
        } catch (BusinessException ex) {
            double dx = currentX.doubleValue() - station.getX().doubleValue();
            double dy = currentY.doubleValue() - station.getY().doubleValue();
            return Math.hypot(dx, dy);
        }
    }

    private boolean matchesParkOrder(OrderEntity order, Long defaultParkId, Set<Long> defaultParkStationIds) {
        if (order.getParkId() != null && !defaultParkId.equals(order.getParkId())) {
            return false;
        }
        return defaultParkStationIds.contains(order.getPickupPointId())
                && defaultParkStationIds.contains(order.getDropoffPointId());
    }

    private double calculatePathLength(List<ParkPointResponse> route) {
        if (route == null || route.size() < 2) {
            return 0D;
        }
        double total = 0D;
        ParkPointResponse previous = route.get(0);
        for (int i = 1; i < route.size(); i++) {
            ParkPointResponse current = route.get(i);
            // Phase 4：当两端均携带 GPS 时用 haversine（米），否则回退 schematic 欧几里得。
            if (previous.getLongitude() != null && previous.getLatitude() != null
                    && current.getLongitude() != null && current.getLatitude() != null) {
                total += com.fsd.dispatch.geo.GeoPolygonUtils.haversineMeters(
                        new com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint(
                                previous.getLongitude(), previous.getLatitude()),
                        new com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint(
                                current.getLongitude(), current.getLatitude()));
            } else {
                total += Math.hypot(
                        current.getX().doubleValue() - previous.getX().doubleValue(),
                        current.getY().doubleValue() - previous.getY().doubleValue());
            }
            previous = current;
        }
        return total;
    }

    private ParkOrderSnapshotResponse toOrderSnapshot(OrderEntity order,
                                                      DispatchTaskEntity task,
                                                      Map<Long, ParkVehicleSnapshotResponse> vehicleByTaskId,
                                                      Map<Long, ParkStationResponse> stationById) {
        ParkVehicleSnapshotResponse vehicleSnapshot = task == null ? null : vehicleByTaskId.get(task.getId());
        return ParkOrderSnapshotResponse.builder()
                .orderId(order.getId())
                .orderNo(order.getOrderNo())
                .orderStatus(order.getStatus())
                .taskId(task == null ? null : task.getId())
                .taskNo(task == null ? null : task.getTaskNo())
                .taskStatus(task == null ? null : task.getStatus())
                .vehicleId(task == null ? null : task.getVehicleId())
                .vehicleCode(vehicleSnapshot == null ? null : vehicleSnapshot.getVehicleCode())
                .vehicleName(vehicleSnapshot == null ? null : vehicleSnapshot.getVehicleName())
                .runtimeStage(resolveRuntimeStage(order, task, vehicleSnapshot))
                .pickupStation(order.getPickupPointId() == null
                        ? null : stationById.get(order.getPickupPointId()))
                .dropoffStation(order.getDropoffPointId() == null
                        ? null : stationById.get(order.getDropoffPointId()))
                .assignTime(task == null ? null : task.getAssignTime())
                .startTime(task == null ? null : task.getStartTime())
                .finishTime(task == null ? null : task.getFinishTime())
                .updatedAt(resolveUpdatedAt(order, task))
                .build();
    }

    private String resolveRuntimeStage(OrderEntity order,
                                       DispatchTaskEntity task,
                                       ParkVehicleSnapshotResponse vehicleSnapshot) {
        if ("COMPLETED".equals(order.getStatus())) {
            return "COMPLETED";
        }
        if ("FAILED".equals(order.getStatus()) || (task != null && "FAILED".equals(task.getStatus()))) {
            return "FAILED";
        }
        if (vehicleSnapshot != null && vehicleSnapshot.getRuntimeStage() != null) {
            return switch (vehicleSnapshot.getRuntimeStage()) {
                case "TO_PICKUP" -> "HEADING_TO_PICKUP";
                case "LOADING" -> "LOADING";
                case "TO_DROPOFF" -> "HEADING_TO_DROPOFF";
                case "UNLOADING" -> "UNLOADING";
                default -> vehicleSnapshot.getRuntimeStage();
            };
        }
        if (task == null) {
            return "PENDING_ASSIGNMENT";
        }
        return switch (task.getStatus()) {
            case "PENDING", "ASSIGNING" -> "PENDING_ASSIGNMENT";
            case "ASSIGNED" -> "HEADING_TO_PICKUP";
            case "EXECUTING" -> "HEADING_TO_DROPOFF";
            case "SUCCESS" -> "COMPLETED";
            case "FAILED", "MANUAL_PENDING", "CANCELLED" -> task.getStatus();
            default -> task.getStatus();
        };
    }

    private java.time.LocalDateTime resolveUpdatedAt(OrderEntity order, DispatchTaskEntity task) {
        List<java.time.LocalDateTime> candidates = new ArrayList<>();
        if (order != null && order.getUpdatedAt() != null) {
            candidates.add(order.getUpdatedAt());
        }
        if (task != null && task.getUpdatedAt() != null) {
            candidates.add(task.getUpdatedAt());
        }
        return candidates.stream().filter(Objects::nonNull).max(java.time.LocalDateTime::compareTo).orElse(null);
    }

    @Override
    public List<ParkGeofenceResponse> listGeofences(Long parkId) {
        Long effectiveParkId = parkId != null ? parkId : parkStationService.requireDefaultPark().getId();
        return parkGeofenceService.listActiveByPark(effectiveParkId);
    }

    @Override
    public List<ParkOverviewResponse> listParkOverview() {
        List<ParkVehicleSnapshotResponse> vehicles = listVehicleSnapshots();
        ParkEntity defaultPark = parkStationService.requireDefaultPark();
        return parkStationService.listActiveParks().stream()
                .map(park -> {
                    ParkEntity entity = parkStationService.requirePark(park.getParkId());
                    boolean isDefault = defaultPark.getId().equals(park.getParkId());
                    List<ParkVehicleSnapshotResponse> parkVehicles = isDefault ? vehicles : List.of();
                    long online = parkVehicles.stream()
                            .filter(v -> "ONLINE".equals(v.getOnlineStatus()))
                            .count();
                    long busy = parkVehicles.stream()
                            .filter(v -> "BUSY".equals(v.getDispatchStatus()))
                            .count();
                    return ParkOverviewResponse.builder()
                            .parkId(park.getParkId())
                            .parkCode(park.getParkCode())
                            .parkName(park.getParkName())
                            .centerLng(entity.getCenterLng())
                            .centerLat(entity.getCenterLat())
                            .mapProvider(entity.getMapProvider())
                            .vehicleCount(parkVehicles.size())
                            .onlineCount(online)
                            .busyCount(busy)
                            .build();
                })
                .toList();
    }
}
