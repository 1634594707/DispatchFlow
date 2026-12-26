package com.fsd.admin.service.impl;

import com.fsd.admin.service.AdminParkScopeService;
import com.fsd.dispatch.service.DispatchAdminQueryService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.vo.DispatchTaskListItemResponse;
import com.fsd.dispatch.vo.ParkVehicleSnapshotResponse;
import com.fsd.order.service.OrderQueryService;
import com.fsd.vehicle.vo.VehicleAdminListItemResponse;
import org.springframework.stereotype.Service;

@Service
public class AdminParkScopeServiceImpl implements AdminParkScopeService {

    private final OrderQueryService orderQueryService;
    private final DispatchAdminQueryService dispatchQueryService;
    private final ParkStationService parkStationService;

    public AdminParkScopeServiceImpl(OrderQueryService orderQueryService,
                                     DispatchAdminQueryService dispatchQueryService,
                                     ParkStationService parkStationService) {
        this.orderQueryService = orderQueryService;
        this.dispatchQueryService = dispatchQueryService;
        this.parkStationService = parkStationService;
    }

    @Override
    public boolean matchesOrder(Long orderId, Long parkId) {
        if (parkId == null) {
            return true;
        }
        if (orderId == null) {
            return false;
        }
        return parkId.equals(orderQueryService.findParkId(orderId));
    }

    @Override
    public boolean matchesTask(Long taskId, Long parkId) {
        return parkId == null || matchesOrder(dispatchQueryService.findTaskOrderId(taskId), parkId);
    }

    @Override
    public boolean matchesVehicle(VehicleAdminListItemResponse vehicle, Long parkId) {
        return parkId == null || vehicle == null || matchesVehiclePark(
                vehicle.getParkId(), vehicle.getCurrentOrderId(), vehicle.getCurrentTaskId(), parkId);
    }

    @Override
    public boolean matchesVehicleSnapshot(ParkVehicleSnapshotResponse vehicle, Long parkId) {
        return parkId == null || vehicle == null || matchesVehiclePark(
                vehicle.getParkId(), vehicle.getCurrentOrderId(), vehicle.getCurrentTaskId(), parkId);
    }

    private boolean matchesVehiclePark(Long vehicleParkId, Long orderId, Long taskId, Long parkId) {
        if (vehicleParkId != null) {
            return parkId.equals(vehicleParkId);
        }
        if (orderId != null) {
            return matchesOrder(orderId, parkId);
        }
        if (taskId != null) {
            DispatchTaskListItemResponse task = dispatchQueryService.findActiveTask(taskId);
            return task != null && matchesOrder(task.getOrderId(), parkId);
        }
        return parkId.equals(resolveDefaultParkId());
    }

    @Override
    public Long resolveDefaultParkId() {
        return parkStationService.requireDefaultParkId();
    }

}
