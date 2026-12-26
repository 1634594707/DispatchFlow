package com.fsd.bootstrap.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import com.fsd.admin.dto.AdminOperateLogQueryRequest;
import com.fsd.admin.service.AdminAuthService;
import com.fsd.admin.service.AdminParkScopeService;
import com.fsd.admin.service.OperateLogAdminService;
import com.fsd.admin.service.TaskPriorityAdminService;
import com.fsd.admin.service.VehicleHealthAdminService;
import com.fsd.bootstrap.config.OpenApiAuthInterceptor;
import com.fsd.bootstrap.FsdCoreApplication;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.dto.DispatchTaskCreateRequest;
import com.fsd.dispatch.dto.DispatchTaskQueryRequest;
import com.fsd.dispatch.mapper.ParkingSlotMapper;
import com.fsd.dispatch.service.DispatchAdminQueryService;
import com.fsd.dispatch.service.DispatchDecisionQueryService;
import com.fsd.dispatch.service.DispatchExceptionService;
import com.fsd.dispatch.service.DispatchPauseControlService;
import com.fsd.dispatch.service.DispatchTaskService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.service.ParkingFacilityService;
import com.fsd.dispatch.service.PeakModeService;
import com.fsd.dispatch.service.TrafficZoneControlService;
import com.fsd.dispatch.infra.DispatchLockService;
import com.fsd.dispatch.infra.DispatchReportIdempotencyService;
import com.fsd.dispatch.event.DispatchEventPublisher;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.vo.DispatchTaskAssignResponse;
import com.fsd.dispatch.vo.DispatchTaskCreateResponse;
import com.fsd.order.dto.OrderCreateRequest;
import com.fsd.order.mapper.OrderMapper;
import com.fsd.order.service.OrderQueryService;
import com.fsd.order.service.OrderService;
import com.fsd.order.vo.OrderCreateResponse;
import com.fsd.vehicle.dto.AdminVehicleMaintenanceUpsertRequest;
import com.fsd.vehicle.dto.AdminVehicleUpsertRequest;
import com.fsd.vehicle.dto.FleetVehicle;
import com.fsd.vehicle.dto.VehicleReportRequest;
import com.fsd.vehicle.entity.VehicleEntity;
import com.fsd.vehicle.mapper.VehicleMapper;
import com.fsd.vehicle.service.FleetVehicleQueryService;
import com.fsd.vehicle.service.VehicleAdminManageService;
import com.fsd.vehicle.service.VehicleReportService;
import com.fsd.vehicle.service.VehicleService;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest(classes = FsdCoreApplication.class)
@TestPropertySource(properties = {
        "spring.task.scheduling.enabled=false",
        "fsd.park.simulation.enabled=false",
        "fsd.fleet.telemetry.scheduler-enabled=false",
        "fsd.report.mail.enabled=false",
        "fsd.peak-mode.cron-enabled=false"
})
class DispatchFlowIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private OrderService orderService;
    @Autowired
    private DispatchTaskService dispatchTaskService;
    @Autowired
    private DispatchAdminQueryService dispatchQueryService;
    @Autowired
    private DispatchExceptionService exceptionService;
    @Autowired
    private OperateLogAdminService logService;
    @Autowired
    private DispatchDecisionQueryService decisionQueryService;
    @Autowired
    private OrderQueryService orderQueryService;
    @Autowired
    private TaskPriorityAdminService taskPriorityService;
    @Autowired
    private ParkStationService parkStationService;
    @Autowired
    private ParkingFacilityService parkingFacilityService;
    @Autowired
    private ParkingSlotMapper parkingSlotMapper;
    @Autowired
    private VehicleReportService vehicleReportService;
    @Autowired
    private OrderMapper orderMapper;
    @Autowired
    private VehicleMapper vehicleMapper;
    @Autowired
    private VehicleAdminManageService vehicleManagement;
    @Autowired
    private VehicleHealthAdminService vehicleHealth;
    @Autowired
    private VehicleService vehicleService;
    @Autowired
    private FleetVehicleQueryService fleetQuery;
    @Autowired
    private OpenApiAuthInterceptor openApiAuth;

    @MockBean(name = "redisDispatchLockService")
    private DispatchLockService dispatchLockService;
    @MockBean(name = "redisDispatchReportIdempotencyService")
    private DispatchReportIdempotencyService dispatchReportIdempotencyService;
    @MockBean(name = "rabbitDispatchEventPublisher")
    private DispatchEventPublisher dispatchEventPublisher;
    @MockBean
    private AdminAuthService adminAuthService;
    @MockBean
    private AdminParkScopeService adminParkScopeService;
    @MockBean
    private FleetRuntimeService fleetRuntimeService;
    @MockBean
    private DispatchPauseControlService dispatchPauseControlService;
    @MockBean
    private PeakModeService peakModeService;
    @MockBean
    private TrafficZoneControlService trafficZoneControlService;

    @BeforeEach
    void setUp() {
        IntegrationTestSchema.recreateSchema(jdbcTemplate);
        IntegrationTestSchema.seedParkData(jdbcTemplate);
        when(dispatchLockService.acquireTaskLock(anyLong())).thenAnswer(invocation -> "lock-" + invocation.getArgument(0));
        doNothing().when(dispatchLockService).releaseTaskLock(anyLong(), any());
        when(dispatchReportIdempotencyService.markIfFirstReport(any())).thenReturn(true);
        when(fleetRuntimeService.get(anyLong())).thenReturn(Optional.empty());
        when(dispatchPauseControlService.isDispatchPaused(any())).thenReturn(false);
        when(dispatchPauseControlService.isGlobalDispatchPaused()).thenReturn(false);
        when(peakModeService.isPeakMode(any())).thenReturn(false);
        when(trafficZoneControlService.isPointInPausedZone(any(), any(), any())).thenReturn(false);
    }

    private void seedParkScopeOrders() {
        jdbcTemplate.update("""
                INSERT INTO t_order (id, order_no, source_type, biz_type, park_id, priority, status, deleted) VALUES
                (1, 'ORD-1', 'MANUAL', 'DELIVERY', 1, 'P1', 'WAITING_DISPATCH', 0),
                (2, 'ORD-2', 'MANUAL', 'DELIVERY', 2, 'P1', 'WAITING_DISPATCH', 0),
                (3, 'ORD-3', 'MANUAL', 'DELIVERY', 1, 'P1', 'WAITING_DISPATCH', 1)
                """);
    }

    @Test
    void taskSearchAndPriorityShouldRespectParkAndDeletionFilters() {
        seedParkScopeOrders();
        jdbcTemplate.update("""
                INSERT INTO t_dispatch_task (id, task_no, order_id, dispatch_type, status, deleted) VALUES
                (10, 'TSK-A', 1, 'AUTO', 'PENDING', 0),
                (11, 'TSK-10', 2, 'AUTO', 'PENDING', 0),
                (12, 'TSK-B', 1, 'AUTO', 'PENDING', 1),
                (13, 'TSK-C', 3, 'AUTO', 'PENDING', 0)
                """);

        var numeric = dispatchQueryService.searchTasks("10", 10L, 1L, 3);
        assertEquals(1, numeric.size());
        assertEquals(10L, numeric.getFirst().getTaskId());
        assertEquals(1, dispatchQueryService.searchTasks("TSK", null, 1L, 3).size());
        assertEquals(13L, dispatchQueryService.searchTasks("TSK", null, null, 1).getFirst().getTaskId());
        var filter = new DispatchTaskQueryRequest();
        filter.setParkId(1L);
        assertEquals(1L, dispatchQueryService.queryTasks(filter).getTotal());
        filter.setPoolStatus("ALL_POOL");
        filter.setTaskNo("TSK");
        assertEquals(10L, dispatchQueryService.queryTasks(filter).getRecords().getFirst().getTaskId());
        filter.setParkId(99L);
        assertEquals(0L, dispatchQueryService.queryTasks(filter).getTotal());
        assertEquals(1L, dispatchQueryService.getSummary(1L).getPendingCount());
        assertEquals(3L, dispatchQueryService.getSummary(null).getPendingCount());
        assertEquals(1, dispatchQueryService.getInterventionCounts(1L).getPendingCount());
        assertEquals(0, dispatchQueryService.getInterventionCounts(99L).getPendingCount());
        assertEquals(1L, dispatchQueryService.findTaskOrderId(12L));
        assertNull(dispatchQueryService.findActiveTask(12L));
        var missing = assertThrows(BusinessException.class, () -> taskPriorityService.bumpTaskPriority(12L));
        assertEquals("DISPATCH_TASK_NOT_FOUND", missing.getCode());
        taskPriorityService.bumpTaskPriority(10L);
        var orders = orderQueryService.findDispatchOrders(List.of(1L, 3L));
        assertEquals(1, orders.size());
        assertEquals("P0", orders.get(1L).priority());
        assertNotNull(orderQueryService.findOrderCreation(3L));
    }

    @Test
    void openExceptionsShouldMatchEitherActiveOwnerBeforeApplyingLimit() {
        seedParkScopeOrders();
        jdbcTemplate.update("""
                INSERT INTO t_vehicle (id, park_id, vehicle_code, vehicle_name, online_status, dispatch_status, deleted) VALUES
                (10, 1, 'V1', 'V1', 'ONLINE', 'IDLE', 0), (11, 1, 'V2', 'V2', 'ONLINE', 'IDLE', 1)
                """);
        jdbcTemplate.update("""
                INSERT INTO t_dispatch_exception_record (id, order_id, vehicle_id, exception_type, exception_status, occur_time) VALUES
                (1, 1, NULL, 'DELAY', 'OPEN', '2026-01-01'),
                (2, 1, 10, 'DELAY', 'OPEN', '2026-01-02'),
                (3, 2, 10, 'DELAY', 'OPEN', '2026-01-03'),
                (4, NULL, 10, 'DELAY', 'OPEN', '2026-01-04'),
                (5, 3, 11, 'DELAY', 'OPEN', '2026-01-05'),
                (6, 1, 10, 'DELAY', 'RESOLVED', '2026-01-06')
                """);
        assertEquals(4, dispatchQueryService.getInterventionCounts(1L).getOpenExceptionCount());
        assertEquals(List.of(4L, 3L), exceptionService.listOpenExceptions(1L, 2).stream().map(row -> row.getId()).toList());
        assertEquals(1L, exceptionService.countOpenExceptions(2L));
        assertEquals(5, exceptionService.listOpenExceptions().size());
        assertTrue(exceptionService.listOpenExceptions(99L, 0).isEmpty());
    }

    @Test
    void operateLogPagesAndExportsShouldApplyTheSameScopeAndRetainGlobalHistory() {
        seedParkScopeOrders();
        jdbcTemplate.update("""
                INSERT INTO t_dispatch_task (id, task_no, order_id, vehicle_id, dispatch_type, status, deleted) VALUES
                (10, 'TSK-A', 1, 7, 'AUTO', 'PENDING', 0), (11, 'TSK-B', 2, 7, 'AUTO', 'PENDING', 0),
                (12, 'TSK-C', 1, 7, 'AUTO', 'PENDING', 1), (13, 'TSK-D', 3, 7, 'AUTO', 'PENDING', 0)
                """);
        jdbcTemplate.update("""
                INSERT INTO t_dispatch_task_operate_log (id, task_id, operate_type, operator_type, operator_name, created_at) VALUES
                (1, 10, 'ASSIGN', 'USER', 'OPS-007', '2026-01-01'), (2, 10, 'ASSIGN', 'USER', 'OPS-007', '2026-01-02'),
                (3, 11, 'ASSIGN', 'USER', 'OPS-007', '2026-01-03'), (4, 12, 'ASSIGN', 'USER', 'OPS-007', '2026-01-04'),
                (5, 13, 'ASSIGN', 'USER', 'OPS-007', '2026-01-05'), (6, 99, 'ASSIGN', 'USER', 'OPS-007', '2026-01-06')
                """);
        var filter = new AdminOperateLogQueryRequest();
        var global = logService.queryLogs(filter);
        assertEquals(6, global.getTotal());
        assertNull(global.getRecords().getFirst().getTaskNo());
        assertEquals(1, logService.listByTaskId(12L).size());
        assertTrue(logService.listByTaskId(12L, 1L).isEmpty());
        assertEquals(1L, logService.listByTaskId(10L, 1L).getFirst().getId());
        assertEquals(4, logService.listByVehicleId(7L).size());
        assertEquals(2, logService.listByVehicleId(7L, 1L).size());
        filter.setParkId(1L);
        filter.setVehicleId(7L);
        filter.setOperatorName(" 007 ");
        filter.setOperateType("ASSIGN");
        filter.setStartTime(LocalDateTime.of(2026, 1, 1, 0, 0));
        filter.setEndTime(LocalDateTime.of(2026, 1, 2, 0, 0));
        filter.setPageSize(1);
        filter.setPageNo(2);
        var page = logService.queryLogs(filter);
        assertEquals(2L, page.getTotal());
        assertEquals(1L, page.getRecords().getFirst().getId());
        assertEquals("TSK-A", page.getRecords().getFirst().getTaskNo());
        assertEquals(3L, logService.exportCsv(filter).lines().count());
        filter.setPageNo(Integer.MAX_VALUE);
        filter.setPageSize(20);
        assertTrue(logService.queryLogs(filter).getRecords().isEmpty());
        filter.setEndTime(null);
        filter.setTaskId(11L);
        assertEquals(0L, logService.queryLogs(filter).getTotal());
    }

    @Test
    void trackingWindowAndClientHistoryShouldHaveDifferentScopes() {
        jdbcTemplate.update("""
                INSERT INTO t_order (id, order_no, source_type, biz_type, park_id, priority, status, deleted,
                                     created_by, updated_at, route_id, pickup_point_id, dropoff_point_id) VALUES
                (1, 'A', 'MOBILE', 'DELIVERY', 1, 'P1', 'COMPLETED', 0, 'client-a', '2020-01-01', 11, 101, 201),
                (2, 'B', 'MOBILE', 'DELIVERY', 2, 'P1', 'IN_PROGRESS', 0, 'client-a', '2020-01-01', 12, 202, 102),
                (3, 'C', 'MOBILE', 'DELIVERY', 1, 'P1', 'CANCELLED', 0, 'client-b', CURRENT_TIMESTAMP, 12, 201, 101),
                (4, 'D', 'MOBILE', 'DELIVERY', 1, 'P1', 'IN_PROGRESS', 1, 'client-a', CURRENT_TIMESTAMP, 11, 101, 201)
                """);
        var history = orderQueryService.pageClientOrders("client-a", 1L, 1, 10);
        assertEquals(1L, history.getTotal());
        assertEquals(1L, history.getRecords().getFirst().getId());
        assertEquals(2L, orderQueryService.pageClientOrders("client-a", null, 1, 1).getTotal());
        var recent = orderQueryService.recentOrders(10, LocalDateTime.now().minusDays(1));
        assertEquals(List.of(3L, 2L), recent.stream().map(order -> order.getId()).toList());
        assertEquals(1, orderQueryService.recentOrders(1, null).size());
        assertEquals(0L, orderQueryService.countActiveOrders(1L));
        assertEquals(1L, orderQueryService.countActiveOrders(2L));
        assertEquals(List.of(1L), orderQueryService.orderIdsOnRoute(11L));
        assertEquals(List.of(1L, 3L), orderQueryService.orderIdsAtStation(101L).stream().sorted().toList());
        assertNull(orderQueryService.findTrackedOrder(4L));
        assertEquals(1L, orderQueryService.findHistoricalParkId(4L));
    }

    @Test
    void energyReconciliationShouldRespectPresenceSessionsAndReservations() {
        jdbcTemplate.update("""
                INSERT INTO t_vehicle (id, vehicle_code, vehicle_name, online_status, dispatch_status,
                                       current_longitude, current_latitude, deleted) VALUES
                (1, 'SIM', 'SIM', 'ONLINE', 'IDLE', 101, 201, 0),
                (2, 'GPS', 'GPS', 'ONLINE', 'IDLE', 120.00001, 30.00001, 0),
                (3, 'GONE', 'GONE', 'OFFLINE', 'IDLE', 100, 200, 1),
                (4, 'AWAY', 'AWAY', 'ONLINE', 'IDLE', 102, 200, 0)
                """);
        jdbcTemplate.update("""
                INSERT INTO t_parking_slot (id, park_id, slot_code, slot_name, slot_type, coord_x, coord_y,
                                            coord_lng, coord_lat, status, occupied_vehicle_id) VALUES
                (1, 1, 'A', 'A', 'STANDBY', 100, 200, NULL, NULL, 'OCCUPIED', 1),
                (2, 1, 'B', 'B', 'STANDBY', 100, 200, 120, 30, 'CHARGING', 2),
                (3, 1, 'C', 'C', 'STANDBY', 100, 200, NULL, NULL, 'OCCUPIED', 3),
                (4, 1, 'D', 'D', 'STANDBY', 100, 200, NULL, NULL, 'CHARGING', 4),
                (5, 1, 'E', 'E', 'STANDBY', 100, 200, NULL, NULL, 'RESERVED', 5),
                (6, 1, 'F', 'F', 'STANDBY', 100, 200, NULL, NULL, 'CHARGING', 6),
                (7, 1, 'G', 'G', 'STANDBY', 100, 200, NULL, NULL, 'OCCUPIED', 7)
                """);
        jdbcTemplate.update("""
                INSERT INTO t_charging_pile (id, park_id, pile_code, pile_name, parking_slot_id, status, occupied_vehicle_id)
                SELECT id, park_id, slot_code, slot_name, id, status, occupied_vehicle_id FROM t_parking_slot WHERE id < 7
                """);
        jdbcTemplate.update("""
                INSERT INTO t_charging_session (park_id, vehicle_id, parking_slot_id, session_status)
                VALUES (1, 6, 6, 'ACTIVE')
                """);

        // 即使扫描时拿到旧的占用关系，释放语句本身也必须按当前车辆、坐标和会话复核。
        assertEquals(0, parkingSlotMapper.releaseOrphanEnergySlot(4L, 3L));
        assertEquals(0, parkingSlotMapper.releaseOrphanEnergySlot(1L, 1L));
        assertEquals(0, parkingSlotMapper.releaseOrphanEnergySlot(6L, 6L));
        assertEquals(2, parkingFacilityService.releaseOrphanEnergySlots());
        assertEquals(List.of(3L, 4L), jdbcTemplate.queryForList(
                "SELECT id FROM t_parking_slot WHERE status = 'FREE' AND occupied_vehicle_id IS NULL ORDER BY id", Long.class));
        assertEquals(List.of(3L, 4L), jdbcTemplate.queryForList(
                "SELECT id FROM t_charging_pile WHERE status = 'FREE' AND occupied_vehicle_id IS NULL ORDER BY id", Long.class));
        assertEquals(0, parkingFacilityService.releaseOrphanEnergySlots());
    }

    @Test
    void vehicleManagementShouldValidateParkAndPreserveCredentialAndMaintenanceRules() {
        var create = new AdminVehicleUpsertRequest();
        create.setVehicleCode("VDA-1");
        create.setVehicleName("AGV");
        create.setLinkMode("VDA5050");
        create.setVdaManufacturer("Factory");
        create.setVdaSerialNumber("SN-1");
        create.setParkId(888L);
        var missing = assertThrows(BusinessException.class, () -> vehicleManagement.createVehicle(create));
        assertEquals("PARK_NOT_FOUND", missing.getCode());
        create.setParkId(1L);
        Long id = vehicleManagement.createVehicle(create).getVehicleId();
        assertEquals(id, fleetQuery.findVda5050(" Factory ", "SN-1").orElseThrow().getId());
        vehicleManagement.createCredential(id);
        assertEquals("ACTIVE", vehicleManagement.listCredentials(id).getFirst().getStatus());
        var maintenance = new AdminVehicleMaintenanceUpsertRequest();
        maintenance.setVehicleId(id);
        maintenance.setMaintenanceAt(LocalDateTime.now());
        maintenance.setMaintenanceType("INSPECTION");
        maintenance.setDescription("routine inspection");
        vehicleManagement.createMaintenanceRecord(maintenance, "operator");
        assertEquals(1L, vehicleHealth.getHealth(id).getMaintenanceCount());
        vehicleManagement.disableVehicle(id);
        assertTrue(fleetQuery.findVda5050("Factory", "SN-1").isEmpty());
        assertNull(fleetQuery.findMonitored(id));
        assertEquals("DISABLED", jdbcTemplate.queryForObject(
                "SELECT status FROM t_vehicle_credential WHERE vehicle_id = ?", String.class, id));
    }

    @Test
    void staleSimulationTickShouldNotUndoAssignmentOrOverwriteVehicleConfiguration() {
        var vehicle = new FleetVehicle();
        vehicle.setVehicleCode("PARK-AV-03");
        vehicle.setVehicleName("Simulator");
        vehicle.setParkId(1L);
        vehicle.setLinkMode("SIM");
        vehicle.setOnlineStatus("ONLINE");
        vehicle.setDispatchStatus("IDLE");
        Long id = vehicleService.registerSimulatedVehicle(vehicle);
        var tick = fleetQuery.listMonitored(1L).getFirst();
        tick.setBatteryLevel(90);
        tick.setVehicleName("stale name");
        vehicleService.updateSimulationState(tick);
        assertEquals(90, vehicleService.getById(id).getBatteryLevel());
        assertEquals("Simulator", vehicleService.getById(id).getVehicleName());
        vehicleService.occupyVehicle(id, 10L, 20L);
        vehicleService.updateSimulationState(tick);
        var assigned = fleetQuery.findMonitoredByIds(List.of(id)).getFirst();
        assertEquals("BUSY", assigned.getDispatchStatus());
        assertEquals(10L, assigned.getCurrentTaskId());
        assertEquals(20L, assigned.getCurrentOrderId());
        jdbcTemplate.update("UPDATE t_vehicle SET deleted = NULL WHERE id = ?", id);
        assertEquals(1, fleetQuery.listMonitored(1L).size());
        assertTrue(fleetQuery.listActive(1L).isEmpty());
    }

    @Test
    void openApiInterceptorShouldUseHeaderAndExposeOnlyTheAuthenticatedIdentity() {
        String key = java.util.UUID.randomUUID().toString();
        jdbcTemplate.update("INSERT INTO t_external_api_key (key_name, api_key) VALUES ('partner', ?)", key);
        var request = new MockHttpServletRequest();
        request.setParameter("apiKey", key);
        var missing = assertThrows(BusinessException.class, () -> openApiAuth.preHandle(request, null, null));
        assertEquals("OPEN_API_KEY_REQUIRED", missing.getCode());
        request.addHeader("X-Api-Key", key);
        assertTrue(openApiAuth.preHandle(request, null, null));
        assertEquals("partner", request.getAttribute("openApiKeyName"));
        assertNotNull(request.getAttribute("openApiKeyId"));
        assertTrue(openApiAuth.preHandle(request, null, null));
        assertEquals(1L, jdbcTemplate.queryForObject("SELECT total_calls FROM t_external_api_key", Long.class));
        jdbcTemplate.update("UPDATE t_external_api_key SET status = 'DISABLED'");
        var disabled = assertThrows(BusinessException.class, () -> openApiAuth.preHandle(request, null, null));
        assertEquals("OPEN_API_KEY_INVALID", disabled.getCode());
    }

    @Test
    void metadataShouldUseOnlyTheExplicitDefaultPark() {
        var metadata = parkStationService.findParkMetadata(null).orElseThrow();
        assertEquals(1L, metadata.parkId());
        assertEquals(1200, metadata.parkWidthPx());
        assertEquals(800, metadata.parkHeightPx());
        jdbcTemplate.update("UPDATE t_park SET default_flag = 0 WHERE id = 1");
        assertTrue(parkStationService.findParkMetadata(null).isEmpty());
        assertEquals(metadata, parkStationService.findParkMetadata(1L).orElseThrow());
        assertEquals(1L, parkStationService.requireDefaultParkId());
    }

    @Test
    void shouldCompleteMainFlowFromOrderToTaskSuccess() {
        // 车辆停放在 A1 取货站（GPS 与 schematic 双坐标对齐，确保 Phase 4 haversine 距离计算有效）
        insertVehicle("PARK-AV-01", "Vehicle 1", "ONLINE", "IDLE", 121.0744, 31.9604);

        OrderCreateRequest orderRequest = new OrderCreateRequest();
        orderRequest.setExternalOrderNo("EXT-001");
        orderRequest.setSourceType("MANUAL");
        orderRequest.setBizType("DELIVERY");
        orderRequest.setPickupPointId(101L);
        orderRequest.setDropoffPointId(201L);
        orderRequest.setPriority("P1");
        orderRequest.setRemark("integration");

        OrderCreateResponse orderResponse = orderService.createOrder(orderRequest);

        DispatchTaskCreateRequest taskRequest = new DispatchTaskCreateRequest();
        taskRequest.setOrderId(orderResponse.getOrderId());
        taskRequest.setDispatchType("AUTO");
        taskRequest.setRemark("integration");
        DispatchTaskCreateResponse taskResponse = dispatchTaskService.createTask(taskRequest);

        DispatchTaskAssignResponse assignResponse = dispatchTaskService.autoAssignTask(taskResponse.getTaskId());
        assertEquals("ASSIGNED", assignResponse.getStatus());

        // §7.3 的端到端契约：任一历史任务要能被事后追问「为什么是这台车、与次优差多少分」。
        // 这条断言以前写不了 —— 集成夹具的 H2 schema 早于 V54，快照写入一直失败并降级成一条 WARN，
        // 于是"决策可证明性"在这套测试里其实是空缺的（§13.15 记的同一族问题：降级没有信号）。
        Long snapshotRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM t_dispatch_decision_snapshot WHERE order_id = ?",
                Long.class, orderResponse.getOrderId());
        assertEquals(1L, snapshotRows.longValue(), "一次派单留一行快照");
        String snapshotWinner = jdbcTemplate.queryForObject(
                "SELECT winner_vehicle_code FROM t_dispatch_decision_snapshot WHERE order_id = ?",
                String.class, orderResponse.getOrderId());
        assertEquals("PARK-AV-01", snapshotWinner);
        BigDecimal snapshotGap = jdbcTemplate.queryForObject(
                "SELECT score_gap FROM t_dispatch_decision_snapshot WHERE order_id = ?",
                BigDecimal.class, orderResponse.getOrderId());
        assertNotNull(snapshotGap, "分差必须落库，否则快照回答不了\"换成次优会差多少\"");
        String snapshotPolicy = jdbcTemplate.queryForObject(
                "SELECT policy_id FROM t_dispatch_decision_snapshot WHERE order_id = ?",
                String.class, orderResponse.getOrderId());
        assertNotNull(snapshotPolicy, "必须能回溯到当时命中的决策策略与版本");

        var decision = decisionQueryService.latest(null, orderResponse.getOrderId(), 1).getFirst();
        assertEquals(snapshotWinner, decision.getWinner().getVehicleCode());
        assertEquals(snapshotPolicy, decision.getPolicyId());
        assertEquals(snapshotGap, decision.getScoreGap());
        assertEquals(decision, decisionQueryService.latest(taskResponse.getTaskId(), null, 1).getFirst());

        VehicleReportRequest startRequest = buildReport("PARK-AV-01", assignResponse.getTaskId(), orderResponse.getOrderId(), "START_EXECUTE");
        vehicleReportService.handleReport(startRequest);

        VehicleReportRequest successRequest = buildReport("PARK-AV-01", assignResponse.getTaskId(), orderResponse.getOrderId(), "TASK_SUCCESS");
        vehicleReportService.handleReport(successRequest);

        assertEquals("COMPLETED", orderMapper.selectById(orderResponse.getOrderId()).getStatus());
        VehicleEntity vehicleEntity = vehicleMapper.selectById(assignResponse.getVehicleId());
        assertEquals("IDLE", vehicleEntity.getDispatchStatus());
        assertEquals("ONLINE", vehicleEntity.getOnlineStatus());
    }

    private VehicleReportRequest buildReport(String vehicleCode, Long taskId, Long orderId, String reportType) {
        VehicleReportRequest request = new VehicleReportRequest();
        request.setVehicleCode(vehicleCode);
        request.setOnlineStatus("ONLINE");
        request.setDispatchStatus("BUSY");
        request.setTaskId(taskId);
        request.setOrderId(orderId);
        request.setReportType(reportType);
        request.setReportTime(LocalDateTime.now());
        request.setBatteryLevel(90);
        return request;
    }

    private void insertVehicle(String vehicleCode,
                               String vehicleName,
                               String onlineStatus,
                               String dispatchStatus,
                               Double currentLongitude,
                               Double currentLatitude) {
        jdbcTemplate.update("""
                INSERT INTO t_vehicle (
                    vehicle_code, vehicle_name, vehicle_type, online_status, dispatch_status,
                    current_task_id, current_order_id, current_latitude, current_longitude,
                    battery_level, last_report_time, remark, deleted
                ) VALUES (?, ?, ?, ?, ?, NULL, NULL, ?, ?, ?, CURRENT_TIMESTAMP, NULL, 0)
                """,
                vehicleCode, vehicleName, "CAR", onlineStatus, dispatchStatus, currentLatitude, currentLongitude, 100);
    }

}
