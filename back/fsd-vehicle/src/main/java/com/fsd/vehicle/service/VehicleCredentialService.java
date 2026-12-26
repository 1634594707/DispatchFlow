package com.fsd.vehicle.service;

import com.fsd.vehicle.dto.FleetVehicle;

public interface VehicleCredentialService {

    FleetVehicle authenticate(String vehicleCode, String apiKey);
}
