package com.fsd.admin.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

import com.fsd.dispatch.service.DispatchAdminQueryService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.vo.DispatchTaskDetailResponse;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.order.service.OrderQueryService;
import com.fsd.order.vo.OrderDetailResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TaskAdminDetailServiceTest {

    @Mock
    private DispatchAdminQueryService dispatchAdminQueryService;
    @Mock
    private OrderQueryService orderQueryService;
    @Mock
    private ParkStationService parkStationService;

    @InjectMocks
    private TaskAdminDetailService taskAdminDetailService;

    @Test
    void shouldEnrichPickupAndDropoffStations() {
        when(dispatchAdminQueryService.getTaskDetail(10L)).thenReturn(
                DispatchTaskDetailResponse.builder().taskId(10L).orderId(100L).build()
        );
        when(orderQueryService.findOrderDetail(100L)).thenReturn(OrderDetailResponse.builder()
                .orderId(100L)
                .pickupPointId(1L)
                .dropoffPointId(2L)
                .build());
        when(parkStationService.requireStation(1L)).thenReturn(
                ParkStationResponse.builder().stationCode("PARK-PICK-01").stationName("门市 A").build()
        );
        when(parkStationService.requireStation(2L)).thenReturn(
                ParkStationResponse.builder().stationCode("PARK-DROP-01").stationName("代发仓").build()
        );

        DispatchTaskDetailResponse detail = taskAdminDetailService.getEnrichedDetail(10L);

        assertEquals("PARK-PICK-01", detail.getPickupStationCode());
        assertEquals("门市 A", detail.getPickupPointName());
        assertEquals("PARK-DROP-01", detail.getDropoffStationCode());
        assertEquals("代发仓", detail.getDropoffPointName());
    }
}
