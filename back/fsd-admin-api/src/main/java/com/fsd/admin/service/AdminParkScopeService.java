package com.fsd.admin.service;

import com.fsd.dispatch.vo.ParkVehicleSnapshotResponse;
import com.fsd.vehicle.vo.VehicleAdminListItemResponse;

public interface AdminParkScopeService {

    boolean matchesOrder(Long orderId, Long parkId);

    boolean matchesTask(Long taskId, Long parkId);

    boolean matchesVehicle(VehicleAdminListItemResponse vehicle, Long parkId);

    boolean matchesVehicleSnapshot(ParkVehicleSnapshotResponse vehicle, Long parkId);

    Long resolveDefaultParkId();

}
