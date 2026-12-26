package com.fsd.dispatch.fleet.vda5050;

import com.fsd.vehicle.dto.FleetVehicle;
import com.fsd.vehicle.service.FleetVehicleQueryService;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class Vda5050VehicleRegistry {

    private final FleetVehicleQueryService fleetQueryService;

    public Vda5050VehicleRegistry(FleetVehicleQueryService fleetQueryService) {
        this.fleetQueryService = fleetQueryService;
    }

    public Optional<FleetVehicle> findByIdentity(String manufacturer, String serialNumber) {
        return fleetQueryService.findVda5050(manufacturer, serialNumber);
    }

    public String resolveInterfaceName(FleetVehicle vehicle) {
        if (vehicle.getVdaInterfaceName() != null && !vehicle.getVdaInterfaceName().isBlank()) {
            return vehicle.getVdaInterfaceName().trim();
        }
        return "uagv/v2";
    }
}
