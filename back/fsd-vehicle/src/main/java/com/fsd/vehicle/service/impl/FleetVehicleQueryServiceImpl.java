package com.fsd.vehicle.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.common.enums.VehicleDispatchStatus;
import com.fsd.common.enums.VehicleLinkMode;
import com.fsd.common.enums.VehicleOnlineStatus;
import com.fsd.vehicle.dto.FleetVehicle;
import com.fsd.vehicle.entity.VehicleEntity;
import com.fsd.vehicle.mapper.VehicleMapper;
import com.fsd.vehicle.service.FleetVehicleQueryService;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class FleetVehicleQueryServiceImpl implements FleetVehicleQueryService {

    private final VehicleMapper vehicleMapper;

    public FleetVehicleQueryServiceImpl(VehicleMapper vehicleMapper) {
        this.vehicleMapper = vehicleMapper;
    }

    @Override
    public FleetVehicle findIncludingDeleted(Long vehicleId) {
        VehicleEntity vehicle = vehicleId == null ? null : vehicleMapper.selectById(vehicleId);
        return vehicle == null ? null : FleetVehicleAssembler.snapshot(vehicle);
    }

    @Override
    public FleetVehicle findMonitored(Long vehicleId) {
        VehicleEntity vehicle = vehicleId == null ? null : vehicleMapper.selectById(vehicleId);
        if (vehicle == null || (vehicle.getDeleted() != null && vehicle.getDeleted() != 0)) {
            return null;
        }
        return FleetVehicleAssembler.snapshot(vehicle);
    }

    @Override
    public List<FleetVehicle> listMonitored(Long parkId) {
        return list(monitored().eq(parkId != null, VehicleEntity::getParkId, parkId));
    }

    @Override
    public List<FleetVehicle> findMonitoredByIds(Collection<Long> vehicleIds) {
        if (vehicleIds == null || vehicleIds.isEmpty()) {
            return List.of();
        }
        return list(monitored().in(VehicleEntity::getId, vehicleIds));
    }

    @Override
    public List<FleetVehicle> listActive(Long parkId) {
        return list(active().eq(parkId != null, VehicleEntity::getParkId, parkId));
    }

    @Override
    public List<FleetVehicle> listActiveByCode() {
        return list(active().orderByAsc(VehicleEntity::getVehicleCode));
    }

    @Override
    public List<FleetVehicle> listOnline() {
        return list(active().eq(VehicleEntity::getOnlineStatus, VehicleOnlineStatus.ONLINE.name()));
    }

    @Override
    public List<FleetVehicle> listByDispatchStatus(VehicleDispatchStatus status) {
        return list(active().eq(VehicleEntity::getDispatchStatus, status.name()));
    }

    @Override
    public List<FleetVehicle> listRealFleet() {
        return list(active().in(VehicleEntity::getLinkMode, VehicleLinkMode.REAL.name(), VehicleLinkMode.VDA5050.name()));
    }

    @Override
    public Optional<FleetVehicle> findVda5050(String manufacturer, String serialNumber) {
        if (manufacturer == null || manufacturer.isBlank() || serialNumber == null || serialNumber.isBlank()) {
            return Optional.empty();
        }
        var page = vehicleMapper.selectPage(new Page<>(1, 1, false), active()
                .eq(VehicleEntity::getLinkMode, VehicleLinkMode.VDA5050.name())
                .eq(VehicleEntity::getVdaManufacturer, manufacturer.trim())
                .eq(VehicleEntity::getVdaSerialNumber, serialNumber.trim()));
        return page.getRecords().stream().findFirst().map(FleetVehicleAssembler::snapshot);
    }

    private LambdaQueryWrapper<VehicleEntity> active() {
        return new LambdaQueryWrapper<VehicleEntity>().eq(VehicleEntity::getDeleted, 0);
    }

    private LambdaQueryWrapper<VehicleEntity> monitored() {
        return new LambdaQueryWrapper<VehicleEntity>()
                .and(query -> query.eq(VehicleEntity::getDeleted, 0).or().isNull(VehicleEntity::getDeleted));
    }

    private List<FleetVehicle> list(LambdaQueryWrapper<VehicleEntity> query) {
        return vehicleMapper.selectList(query).stream().map(FleetVehicleAssembler::snapshot).toList();
    }
}
