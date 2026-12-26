package com.fsd.vehicle.service;

import com.fsd.vehicle.vo.VehicleAdminDetailResponse;
import com.fsd.vehicle.vo.VehicleAdminListItemResponse;
import com.fsd.vehicle.vo.VehicleRoutingDetails;
import java.util.List;

public interface VehicleAdminQueryService {

    List<VehicleAdminListItemResponse> listVehicles();

    List<VehicleAdminListItemResponse> searchVehicles(String keyword, Long numericId, Long parkId, int limit);

    default List<VehicleAdminListItemResponse> listVehicles(Long parkId) {
        return listVehicles().stream()
                .filter(vehicle -> parkId == null || parkId.equals(vehicle.getParkId()))
                .toList();
    }

    VehicleAdminDetailResponse getVehicleDetail(Long vehicleId);

    VehicleAdminListItemResponse findVehicle(Long vehicleId);

    VehicleRoutingDetails findRoutingDetails(Long vehicleId);
}
