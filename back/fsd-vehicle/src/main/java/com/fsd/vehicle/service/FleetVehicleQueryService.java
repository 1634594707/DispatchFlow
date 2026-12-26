package com.fsd.vehicle.service;

import com.fsd.common.enums.VehicleDispatchStatus;
import com.fsd.vehicle.dto.FleetVehicle;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface FleetVehicleQueryService {

    /** 历史事件、补能和仿真状态回读沿用按主键读取的语义，包含已删除记录。 */
    FleetVehicle findIncludingDeleted(Long vehicleId);

    /** 监控兼容没有删除标记的历史车辆。 */
    FleetVehicle findMonitored(Long vehicleId);

    List<FleetVehicle> listMonitored(Long parkId);

    List<FleetVehicle> findMonitoredByIds(Collection<Long> vehicleIds);

    List<FleetVehicle> listActive(Long parkId);

    List<FleetVehicle> listActiveByCode();

    List<FleetVehicle> listOnline();

    List<FleetVehicle> listByDispatchStatus(VehicleDispatchStatus status);

    List<FleetVehicle> listRealFleet();

    Optional<FleetVehicle> findVda5050(String manufacturer, String serialNumber);
}
