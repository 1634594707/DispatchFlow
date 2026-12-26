package com.fsd.vehicle.service;

import com.fsd.vehicle.dto.AdminVehicleMaintenanceUpsertRequest;
import com.fsd.vehicle.dto.AdminVehicleUpsertRequest;
import com.fsd.vehicle.vo.AdminVehicleCredentialResponse;
import com.fsd.vehicle.vo.AdminVehicleMaintenanceResponse;
import com.fsd.vehicle.vo.VehicleAdminDetailResponse;
import java.util.List;

public interface VehicleAdminManageService {

    VehicleAdminDetailResponse createVehicle(AdminVehicleUpsertRequest request);

    VehicleAdminDetailResponse updateVehicle(Long vehicleId, AdminVehicleUpsertRequest request);

    void disableVehicle(Long vehicleId);

    List<AdminVehicleCredentialResponse> listCredentials(Long vehicleId);

    AdminVehicleCredentialResponse createCredential(Long vehicleId);

    void disableCredential(Long credentialId);

    long countMaintenanceRecords(Long vehicleId);

    List<AdminVehicleMaintenanceResponse> listMaintenanceRecords(Long vehicleId);

    AdminVehicleMaintenanceResponse createMaintenanceRecord(AdminVehicleMaintenanceUpsertRequest request,
                                                            String operatorName);
}
