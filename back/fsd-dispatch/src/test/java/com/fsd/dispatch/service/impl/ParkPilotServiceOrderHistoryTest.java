package com.fsd.dispatch.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fsd.common.exception.BusinessException;
import com.fsd.common.model.PageResponse;
import com.fsd.dispatch.config.ParkPilotProperties;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.fleet.service.FleetSnapshotAssembler;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.dispatch.service.ParkGeofenceService;
import com.fsd.dispatch.service.ParkRoutePlannerService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.service.ParkingFacilityService;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.order.dto.OrderSnapshot;
import com.fsd.order.service.OrderQueryService;
import com.fsd.vehicle.service.FleetVehicleQueryService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * P2-01：个人订单历史只按 created_by 分页，不套用整园快照的 20 条 / 24 小时窗口，
 * 且页大小有上限、非法归属直接拒绝。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ParkPilotServiceOrderHistoryTest {

    @Mock
    private ParkPilotProperties parkPilotProperties;
    @Mock
    private ParkStationService parkStationService;
    @Mock
    private ParkPilotSimulationService parkPilotSimulationService;
    @Mock
    private FleetVehicleQueryService fleetQueryService;
    @Mock
    private ParkRoutePlannerService parkRoutePlannerService;
    @Mock
    private OrderQueryService orderQueryService;
    @Mock
    private DispatchTaskMapper dispatchTaskMapper;
    @Mock
    private FleetRuntimeService fleetRuntimeService;
    @Mock
    private FleetSnapshotAssembler fleetSnapshotAssembler;
    @Mock
    private ParkGeofenceService parkGeofenceService;
    @Mock
    private com.fsd.dispatch.geo.VehiclePositionResolver vehiclePositionResolver;
    @Mock
    private ParkingFacilityService parkingFacilityService;

    @InjectMocks
    private ParkPilotServiceImpl service;

    private ParkStationResponse station(long id, String code) {
        return ParkStationResponse.builder()
                .parkId(1L).parkCode("PARK").stationId(id).stationCode(code)
                .stationName(code).area("PARK").build();
    }

    @Test
    void historyShouldFilterByClientIdAndClampPageSize() {
        OrderSnapshot order = new OrderSnapshot();
        order.setId(7001L);
        order.setOrderNo("MO-7001");
        order.setStatus("COMPLETED");
        order.setParkId(1L);
        order.setPickupPointId(504L);
        order.setDropoffPointId(506L);

        when(orderQueryService.pageClientOrders(any(OrderQueryService.ClientOrderQuery.class), eq(1), eq(50)))
                .thenReturn(PageResponse.<OrderSnapshot>builder().records(List.of(order)).total(1).build());
        when(orderQueryService.countClientOrderStatusGroups(any(OrderQueryService.ClientOrderQuery.class)))
                .thenReturn(Map.of("ALL", 1L, "COMPLETED", 1L));
        when(parkStationService.listStations(1L)).thenReturn(List.of(
                station(504L, "PARK-PICK-01"), station(506L, "PARK-DROP-01")));

        var response = service.listOrderHistoryByClient("client-aaaa-0001", null, 1, 200);

        assertEquals(1, response.getTotal());
        assertEquals(1, response.getRecords().size());
        assertEquals("PARK-PICK-01", response.getRecords().getFirst().getPickupStation().getStationCode());

        verify(orderQueryService).pageClientOrders(
                new OrderQueryService.ClientOrderQuery("client-aaaa-0001", null, "ALL", null, null), 1, 50);
    }

    @Test
    void filteredHistoryShouldReturnCountsAndPassStatusGroup() {
        OrderSnapshot order = new OrderSnapshot();
        order.setId(7002L);
        order.setOrderNo("MO-7002");
        order.setStatus("CANCELLED");
        order.setParkId(1L);
        order.setPickupPointId(504L);
        order.setDropoffPointId(506L);

        var query = new OrderQueryService.ClientOrderQuery(
                "client-aaaa-0001", 2L, "CANCELLED", "MO-70", "2026-12-25");
        when(orderQueryService.pageClientOrders(query, 1, 10))
                .thenReturn(PageResponse.<OrderSnapshot>builder().records(List.of(order)).total(1).build());
        when(orderQueryService.countClientOrderStatusGroups(query))
                .thenReturn(Map.of("ALL", 11L, "ACTIVE", 1L, "CANCELLED", 1L));
        when(parkStationService.listStations(1L)).thenReturn(List.of(
                station(504L, "PARK-PICK-01"), station(506L, "PARK-DROP-01")));

        var response = service.listOrderHistoryByClient(query, 1, 10);

        assertEquals(1, response.getTotal());
        assertEquals(1, response.getRecords().size());
        assertEquals("CANCELLED", response.getRecords().getFirst().getOrderStatus());
        assertEquals(11L, response.getCounts().get("ALL"));
        assertEquals(1L, response.getCounts().get("ACTIVE"));
        verify(orderQueryService).pageClientOrders(query, 1, 10);
    }

    @Test
    void invalidClientIdShouldBeRejected() {
        assertThrows(BusinessException.class,
                () -> service.listOrderHistoryByClient("bad id with spaces", null, 1, 10));
    }
}
