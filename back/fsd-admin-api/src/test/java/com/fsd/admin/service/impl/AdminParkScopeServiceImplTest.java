package com.fsd.admin.service.impl;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.fsd.dispatch.service.DispatchAdminQueryService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.order.service.OrderQueryService;
import com.fsd.vehicle.vo.VehicleAdminListItemResponse;
import org.junit.jupiter.api.Test;

class AdminParkScopeServiceImplTest {

    @Test
    void explicitVehicleParkShouldTakePrecedenceOverCurrentOrderInference() {
        AdminParkScopeServiceImpl service = new AdminParkScopeServiceImpl(
                mock(OrderQueryService.class),
                mock(DispatchAdminQueryService.class),
                mock(ParkStationService.class)
        );
        VehicleAdminListItemResponse vehicle = VehicleAdminListItemResponse.builder()
                .parkId(2L)
                .currentOrderId(100L)
                .build();

        assertTrue(service.matchesVehicle(vehicle, 2L));
        assertFalse(service.matchesVehicle(vehicle, 1L));
    }
}
