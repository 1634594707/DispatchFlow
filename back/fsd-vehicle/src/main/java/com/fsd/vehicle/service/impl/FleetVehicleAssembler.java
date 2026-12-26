package com.fsd.vehicle.service.impl;

import com.fsd.vehicle.dto.FleetVehicle;
import com.fsd.vehicle.entity.VehicleEntity;

final class FleetVehicleAssembler {

    private FleetVehicleAssembler() {
    }

    static FleetVehicle snapshot(VehicleEntity vehicle) {
        FleetVehicle snapshot = new FleetVehicle();
        snapshot.setId(vehicle.getId());
        snapshot.setParkId(vehicle.getParkId());
        snapshot.setVehicleCode(vehicle.getVehicleCode());
        snapshot.setVehicleName(vehicle.getVehicleName());
        snapshot.setVehicleType(vehicle.getVehicleType());
        snapshot.setLinkMode(vehicle.getLinkMode());
        snapshot.setVdaManufacturer(vehicle.getVdaManufacturer());
        snapshot.setVdaSerialNumber(vehicle.getVdaSerialNumber());
        snapshot.setVdaInterfaceName(vehicle.getVdaInterfaceName());
        snapshot.setOnlineStatus(vehicle.getOnlineStatus());
        snapshot.setDispatchStatus(vehicle.getDispatchStatus());
        snapshot.setCurrentTaskId(vehicle.getCurrentTaskId());
        snapshot.setCurrentOrderId(vehicle.getCurrentOrderId());
        snapshot.setCurrentLatitude(vehicle.getCurrentLatitude());
        snapshot.setCurrentLongitude(vehicle.getCurrentLongitude());
        snapshot.setBatteryLevel(vehicle.getBatteryLevel());
        snapshot.setLastReportTime(vehicle.getLastReportTime());
        snapshot.setMaxLoadCapacity(vehicle.getMaxLoadCapacity());
        snapshot.setCurrentHeading(vehicle.getCurrentHeading());
        snapshot.setManualOverride(vehicle.getManualOverride());
        snapshot.setRemark(vehicle.getRemark());
        return snapshot;
    }

    static VehicleEntity simulationState(FleetVehicle vehicle) {
        VehicleEntity state = new VehicleEntity();
        state.setId(vehicle.getId());
        state.setOnlineStatus(vehicle.getOnlineStatus());
        state.setDispatchStatus(vehicle.getDispatchStatus());
        state.setCurrentLatitude(vehicle.getCurrentLatitude());
        state.setCurrentLongitude(vehicle.getCurrentLongitude());
        state.setBatteryLevel(vehicle.getBatteryLevel());
        state.setLastReportTime(vehicle.getLastReportTime());
        return state;
    }
}
