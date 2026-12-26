package com.fsd.dispatch.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fsd.common.enums.VehicleDispatchStatus;
import com.fsd.common.enums.VehicleLinkMode;
import com.fsd.common.enums.VehicleOnlineStatus;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.config.ParkPilotProperties;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.entity.ParkEntity;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.fleet.service.FleetSnapshotAssembler;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.dispatch.service.ParkGeofenceService;
import com.fsd.dispatch.service.ParkRoutePlannerService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.dispatch.vo.ParkTrackResponse;
import com.fsd.dispatch.vo.ParkVehicleSnapshotResponse;
import com.fsd.order.dto.OrderSnapshot;
import com.fsd.order.service.OrderQueryService;
import com.fsd.vehicle.dto.FleetVehicle;
import com.fsd.vehicle.service.FleetVehicleQueryService;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * `/admin/park/track` 的读模型门（路线图 §16.3 / §16.8）。
 *
 * <p>为什么值得单独立一个门：这是个**匿名可读**的端点（移动页没有 token），而它新引入了一个
 * 调用方可控的入参 {@code orderId}。匿名接口上任何"按 id 取一条"的能力都必须先证明
 * 它跨不了园区 —— 否则整园读法反而成了更安全的那一个。
 */
@ExtendWith(MockitoExtension.class)
class ParkPilotServiceImplTrackTest {

    @Mock private ParkPilotProperties parkPilotProperties;
    @Mock private ParkStationService parkStationService;
    @Mock private ParkPilotSimulationService parkPilotSimulationService;
    @Mock private FleetVehicleQueryService fleetQueryService;
    @Mock private ParkRoutePlannerService parkRoutePlannerService;
    @Mock private OrderQueryService orderQueryService;
    @Mock private DispatchTaskMapper dispatchTaskMapper;
    @Mock private FleetRuntimeService fleetRuntimeService;
    @Mock private FleetSnapshotAssembler fleetSnapshotAssembler;
    @Mock private ParkGeofenceService parkGeofenceService;
    @Mock private com.fsd.dispatch.geo.VehiclePositionResolver vehiclePositionResolver;

    @InjectMocks private ParkPilotServiceImpl service;

    private static final long PARK_ID = 1L;
    private static final long OTHER_PARK_ID = 2L;
    private static final long PICKUP_STATION_ID = 501L;
    private static final long DROPOFF_STATION_ID = 506L;
    private static final long ORDER_ID = 4001L;
    private static final long TASK_ID = 7001L;
    private static final long VEHICLE_ID = 9001L;

    @BeforeEach
    void parkHasTwoStations() {
        when(parkStationService.requirePark(PARK_ID)).thenReturn(park(PARK_ID));
        when(parkStationService.listStations(PARK_ID)).thenReturn(List.of(
                station(PICKUP_STATION_ID, "PARK-PICK-01"),
                station(DROPOFF_STATION_ID, "PARK-DROP-01")));
    }

    @Test
    void trackedOrderReturnsItsOwnVehicleSnapshotInsteadOfTheWholeFleet() {
        stubRecentQuery(List.of(order(ORDER_ID, PARK_ID)));
        when(orderQueryService.findTrackedOrder(ORDER_ID)).thenReturn(order(ORDER_ID, PARK_ID));
        when(dispatchTaskMapper.selectById(TASK_ID)).thenReturn(task());
        when(fleetQueryService.findMonitored(VEHICLE_ID)).thenReturn(vehicle());
        when(parkPilotSimulationService.buildSnapshots(anyList()))
                .thenReturn(List.of(vehicleSnapshot()));
        when(orderQueryService.countActiveOrders(PARK_ID)).thenReturn(3L);

        ParkTrackResponse response = service.buildTrackSnapshot(PARK_ID, ORDER_ID, 8);

        assertNotNull(response.getOrder());
        assertEquals(ORDER_ID, response.getOrder().getOrderId());
        assertEquals(VEHICLE_ID, response.getOrder().getVehicleId());
        assertNotNull(response.getVehicle(), "派给这一单的车必须在这一条响应里回来");
        assertEquals(3L, response.getActiveCount(), "页头的\"N 单配送中\"用服务端的计数，不用截过的列表长度");
        assertEquals(1, response.getRecentOrders().size());
        // 这条是这次改动的全部意义：车侧只构建**一辆**，不是把 35 台连折线一起装配回来
        verify(parkPilotSimulationService).buildSnapshots(anyList());
        verify(fleetQueryService).findMonitored(VEHICLE_ID);
    }

    @Test
    void anotherParksOrderIsNotReadableById() {
        stubRecentQuery(List.of());
        // 别的园区的单：站点不属本园区 ⇒ matchesParkOrder 判不过（与整园读法同一套口径）
        when(orderQueryService.findTrackedOrder(ORDER_ID))
                .thenReturn(order(ORDER_ID, OTHER_PARK_ID));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.buildTrackSnapshot(PARK_ID, ORDER_ID, 8));

        assertEquals("PARK_SCOPE_DENIED", ex.getCode());
        verify(parkPilotSimulationService, never()).buildSnapshots(anyList());
    }

    @Test
    void missingOrderIsReportedAsNotFoundNotAsAnEmptyEnvelope() {
        stubRecentQuery(List.of());
        when(orderQueryService.findTrackedOrder(ORDER_ID)).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.buildTrackSnapshot(PARK_ID, ORDER_ID, 8));

        assertEquals("ORDER_NOT_FOUND", ex.getCode());
    }

    @Test
    void withoutOrderIdItPicksTheNewestUnfinishedOrderAndNoVehicleYet() {
        stubRecentQuery(List.of(order(ORDER_ID, PARK_ID), order(ORDER_ID - 1, PARK_ID)));
        when(dispatchTaskMapper.selectById(TASK_ID)).thenReturn(null);
        when(orderQueryService.countActiveOrders(PARK_ID)).thenReturn(2L);

        ParkTrackResponse response = service.buildTrackSnapshot(PARK_ID, null, 8);

        // 候选按主键倒序给出，第一条就是"最新那一单"；它还没有任务 ⇒ 没有车，但响应仍然是成功形状
        assertEquals(ORDER_ID, response.getOrder().getOrderId());
        assertNull(response.getVehicle());
        verify(fleetQueryService, never()).findMonitored(any());
    }

    @Test
    void candidateOrdersThatHaveNoTaskYetDoNotBreakTheRecentList() {
        // 集群压测里移动页 48% 的请求 500 就是这个形状：候选窗口整批都是"还没配上任务"的单，
        // 于是 loadTasksFor 走 Map.of() 那条早退分支，再按 null 键去查它 —— JDK 的不可变 Map
        // 对 null 键抛 NPE（HashMap 返回 null）。其余三个用例的候选都带 dispatchTaskId，
        // 拿到的是 Collectors.toMap 造的 HashMap，所以这条必须单独立一个门。
        stubRecentQuery(List.of(unassignedOrder(ORDER_ID), unassignedOrder(ORDER_ID - 1),
                unassignedOrder(ORDER_ID - 2)));
        when(orderQueryService.countActiveOrders(PARK_ID)).thenReturn(3L);

        ParkTrackResponse response = service.buildTrackSnapshot(PARK_ID, null, 8);

        assertEquals(3, response.getRecentOrders().size());
        assertNull(response.getRecentOrders().get(0).getVehicleId());
        verify(dispatchTaskMapper, never()).selectBatchIds(any());
    }

    private void stubRecentQuery(List<OrderSnapshot> candidates) {
        when(orderQueryService.recentOrders(24, null)).thenReturn(candidates);
    }

    private static ParkEntity park(Long id) {
        ParkEntity park = new ParkEntity();
        park.setId(id);
        return park;
    }

    private static ParkStationResponse station(Long id, String code) {
        return ParkStationResponse.builder().parkId(PARK_ID).stationId(id).stationCode(code).area("PARK").build();
    }

    private static OrderSnapshot order(Long id, Long parkId) {
        OrderSnapshot order = new OrderSnapshot();
        order.setId(id);
        order.setOrderNo("ORD-" + id);
        order.setStatus("EXECUTING");
        order.setParkId(parkId);
        order.setPickupPointId(PICKUP_STATION_ID);
        order.setDropoffPointId(DROPOFF_STATION_ID);
        order.setDispatchTaskId(TASK_ID);
        return order;
    }

    /** 刚下完、还没派到车的单：线上绝大多数候选行是这一形状（压测那轮 939 单里 817 单 WAITING_DISPATCH）。 */
    private static OrderSnapshot unassignedOrder(Long id) {
        OrderSnapshot order = order(id, PARK_ID);
        order.setStatus("WAITING_DISPATCH");
        order.setDispatchTaskId(null);
        return order;
    }

    private static DispatchTaskEntity task() {
        DispatchTaskEntity task = new DispatchTaskEntity();
        task.setId(TASK_ID);
        task.setTaskNo("TSK-" + TASK_ID);
        task.setOrderId(ORDER_ID);
        task.setVehicleId(VEHICLE_ID);
        task.setStatus("ASSIGNED");
        task.setDeleted(0);
        return task;
    }

    private static FleetVehicle vehicle() {
        FleetVehicle vehicle = new FleetVehicle();
        vehicle.setId(VEHICLE_ID);
        vehicle.setVehicleCode("PARK-AV-01");
        vehicle.setVehicleName("无人车 01");
        vehicle.setParkId(PARK_ID);
        vehicle.setLinkMode(VehicleLinkMode.SIM.name());
        vehicle.setOnlineStatus(VehicleOnlineStatus.ONLINE.name());
        vehicle.setDispatchStatus(VehicleDispatchStatus.BUSY.name());
        return vehicle;
    }

    private static ParkVehicleSnapshotResponse vehicleSnapshot() {
        return ParkVehicleSnapshotResponse.builder()
                .vehicleId(VEHICLE_ID)
                .vehicleCode("PARK-AV-01")
                .currentTaskId(TASK_ID)
                .currentOrderId(ORDER_ID)
                .linkMode(VehicleLinkMode.SIM.name())
                .runtimeStage("HEADING_TO_PICKUP")
                .build();
    }
}
