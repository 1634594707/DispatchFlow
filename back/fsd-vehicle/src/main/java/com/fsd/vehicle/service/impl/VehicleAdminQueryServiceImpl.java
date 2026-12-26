package com.fsd.vehicle.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.vehicle.dto.FleetVehicle;
import com.fsd.vehicle.entity.VehicleEntity;
import com.fsd.vehicle.mapper.VehicleMapper;
import com.fsd.vehicle.service.VehicleAdminQueryService;
import com.fsd.vehicle.service.VehicleService;
import com.fsd.vehicle.vo.VehicleAdminDetailResponse;
import com.fsd.vehicle.vo.VehicleAdminListItemResponse;
import com.fsd.vehicle.vo.VehicleRoutingDetails;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class VehicleAdminQueryServiceImpl implements VehicleAdminQueryService {

    private final VehicleMapper vehicleMapper;
    private final VehicleService vehicleService;

    public VehicleAdminQueryServiceImpl(VehicleMapper vehicleMapper, VehicleService vehicleService) {
        this.vehicleMapper = vehicleMapper;
        this.vehicleService = vehicleService;
    }

    @Override
    public List<VehicleAdminListItemResponse> listVehicles() {
        return vehicleMapper.selectList(new LambdaQueryWrapper<VehicleEntity>()
                        .eq(VehicleEntity::getDeleted, 0)
                        .orderByDesc(VehicleEntity::getUpdatedAt))
                .stream()
                .map(this::toListItem)
                .toList();
    }

    @Override
    public List<VehicleAdminListItemResponse> listVehicles(Long parkId) {
        LambdaQueryWrapper<VehicleEntity> wrapper = new LambdaQueryWrapper<VehicleEntity>()
                .eq(VehicleEntity::getDeleted, 0)
                .orderByDesc(VehicleEntity::getUpdatedAt);
        if (parkId != null) {
            wrapper.eq(VehicleEntity::getParkId, parkId);
        }
        return vehicleMapper.selectList(wrapper).stream()
                .map(this::toListItem)
                .toList();
    }

    @Override
    public List<VehicleAdminListItemResponse> searchVehicles(String keyword, Long numericId, Long parkId, int limit) {
        LambdaQueryWrapper<VehicleEntity> wrapper = new LambdaQueryWrapper<VehicleEntity>()
                .eq(VehicleEntity::getDeleted, 0)
                .and(query -> query.like(VehicleEntity::getVehicleCode, keyword)
                        .or()
                        .like(VehicleEntity::getVehicleName, keyword)
                        .or()
                        .eq(numericId != null, VehicleEntity::getId, numericId))
                .orderByDesc(VehicleEntity::getId);
        if (parkId != null) {
            wrapper.eq(VehicleEntity::getParkId, parkId);
        }
        return vehicleMapper.selectPage(new Page<>(1, limit), wrapper).getRecords().stream()
                .map(this::toListItem)
                .toList();
    }

    @Override
    public VehicleAdminDetailResponse getVehicleDetail(Long vehicleId) {
        FleetVehicle vehicle = vehicleService.getById(vehicleId);
        return VehicleAdminDetailResponse.builder()
                .vehicleId(vehicle.getId())
                .parkId(vehicle.getParkId())
                .vehicleCode(vehicle.getVehicleCode())
                .vehicleName(vehicle.getVehicleName())
                .vehicleType(vehicle.getVehicleType())
                .linkMode(vehicle.getLinkMode())
                .vdaManufacturer(vehicle.getVdaManufacturer())
                .vdaSerialNumber(vehicle.getVdaSerialNumber())
                .vdaInterfaceName(vehicle.getVdaInterfaceName())
                .onlineStatus(vehicle.getOnlineStatus())
                .dispatchStatus(vehicle.getDispatchStatus())
                .currentTaskId(vehicle.getCurrentTaskId())
                .currentOrderId(vehicle.getCurrentOrderId())
                .currentLatitude(vehicle.getCurrentLatitude())
                .currentLongitude(vehicle.getCurrentLongitude())
                .batteryLevel(vehicle.getBatteryLevel())
                .lastReportTime(vehicle.getLastReportTime())
                .remark(vehicle.getRemark())
                .build();
    }

    @Override
    public VehicleAdminListItemResponse findVehicle(Long vehicleId) {
        if (vehicleId == null) {
            return null;
        }
        VehicleEntity vehicle = vehicleMapper.selectById(vehicleId);
        return vehicle == null || Integer.valueOf(1).equals(vehicle.getDeleted()) ? null : toListItem(vehicle);
    }

    private VehicleAdminListItemResponse toListItem(VehicleEntity vehicle) {
        return VehicleAdminListItemResponse.builder()
                        .vehicleId(vehicle.getId())
                        .parkId(vehicle.getParkId())
                        .vehicleCode(vehicle.getVehicleCode())
                        .vehicleName(vehicle.getVehicleName())
                        .onlineStatus(vehicle.getOnlineStatus())
                        .dispatchStatus(vehicle.getDispatchStatus())
                        .currentTaskId(vehicle.getCurrentTaskId())
                        .currentOrderId(vehicle.getCurrentOrderId())
                        .batteryLevel(vehicle.getBatteryLevel())
                        .lastReportTime(vehicle.getLastReportTime())
                .build();
    }

    @Override
    public VehicleRoutingDetails findRoutingDetails(Long vehicleId) {
        if (vehicleId == null) {
            return null;
        }
        VehicleEntity vehicle = vehicleMapper.selectById(vehicleId);
        if (vehicle == null || Integer.valueOf(1).equals(vehicle.getDeleted())) {
            return null;
        }
        return VehicleRoutingDetails.builder()
                .vehicleId(vehicle.getId())
                .vehicleType(vehicle.getVehicleType())
                .widthCm(vehicle.getWidthCm())
                .lengthCm(vehicle.getLengthCm())
                .turningRadiusM(vehicle.getTurningRadiusM())
                .allowedRoadClasses(vehicle.getAllowedRoadClasses())
                .safetyBufferMeters(vehicle.getSafetyBufferMeters())
                .build();
    }
}
