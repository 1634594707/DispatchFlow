package com.fsd.dispatch.service;

import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.vo.VehicleCommandResponse;
import com.fsd.order.dto.OrderSnapshot;
import com.fsd.vehicle.dto.FleetVehicle;

public interface VehicleCommandService {

    void issueDispatchCommandIfNeeded(FleetVehicle vehicle, DispatchTaskEntity task, OrderSnapshot order);

    VehicleCommandResponse pollNextCommand(String vehicleCode);

    void acknowledgeCommand(String vehicleCode, Long commandId);

    void failCommand(String vehicleCode, Long commandId, String reason);
}
