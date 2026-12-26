package com.fsd.admin.service.impl;

import com.fsd.admin.dto.AdminMapDataVersionUpsertRequest;
import com.fsd.admin.dto.AdminStationServicePositionUpsertRequest;
import com.fsd.admin.service.StationServicePositionAdminService;
import com.fsd.admin.vo.AdminMapDataVersionResponse;
import com.fsd.admin.vo.AdminStationServicePositionResponse;
import com.fsd.dispatch.service.StationServicePositionManagementService;
import com.fsd.dispatch.service.StationServicePositionManagementService.MapVersionView;
import com.fsd.dispatch.service.StationServicePositionManagementService.PositionView;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class StationServicePositionAdminServiceImpl implements StationServicePositionAdminService {

    private final StationServicePositionManagementService managementService;

    public StationServicePositionAdminServiceImpl(StationServicePositionManagementService managementService) {
        this.managementService = managementService;
    }

    @Override
    public List<AdminStationServicePositionResponse> listByStation(Long stationId) {
        return managementService.listByStation(stationId).stream()
                .map(this::toPositionResponse)
                .toList();
    }

    @Override
    public AdminStationServicePositionResponse create(AdminStationServicePositionUpsertRequest request) {
        return toPositionResponse(managementService.create(toPositionCommand(request)));
    }

    @Override
    public AdminStationServicePositionResponse update(Long positionId,
                                                      AdminStationServicePositionUpsertRequest request) {
        return toPositionResponse(managementService.update(positionId, toPositionCommand(request)));
    }

    @Override
    public AdminStationServicePositionResponse toggleStatus(Long positionId) {
        return toPositionResponse(managementService.toggleStatus(positionId));
    }

    @Override
    public void delete(Long positionId) {
        managementService.delete(positionId);
    }

    @Override
    public List<AdminStationServicePositionResponse> listAvailable(Long stationId) {
        return managementService.listAvailable(stationId).stream()
                .map(this::toPositionResponse)
                .toList();
    }

    @Override
    public List<AdminMapDataVersionResponse> listMapVersions(Long parkId) {
        return managementService.listMapVersions(parkId).stream()
                .map(this::toMapVersionResponse)
                .toList();
    }

    @Override
    public AdminMapDataVersionResponse getActiveMapVersion(Long parkId) {
        MapVersionView version = managementService.getActiveMapVersion(parkId);
        return version == null ? null : toMapVersionResponse(version);
    }

    @Override
    public AdminMapDataVersionResponse createMapVersion(AdminMapDataVersionUpsertRequest request) {
        return toMapVersionResponse(managementService.createMapVersion(toMapVersionCommand(request)));
    }

    @Override
    public AdminMapDataVersionResponse activateMapVersion(Long versionId) {
        return toMapVersionResponse(managementService.activateMapVersion(versionId));
    }

    private StationServicePositionManagementService.UpsertPositionCommand toPositionCommand(
            AdminStationServicePositionUpsertRequest request) {
        return new StationServicePositionManagementService.UpsertPositionCommand(
                request.getStationId(),
                request.getPositionCode(),
                request.getPositionName(),
                request.getCoordLng(),
                request.getCoordLat(),
                request.getCoordX(),
                request.getCoordY(),
                request.getAccessNodeCode(),
                request.getServiceDirection(),
                request.getAllowedVehicleTypes(),
                request.getCapacityLimit(),
                request.getStatus(),
                request.getRemark());
    }

    private StationServicePositionManagementService.UpsertMapVersionCommand toMapVersionCommand(
            AdminMapDataVersionUpsertRequest request) {
        return new StationServicePositionManagementService.UpsertMapVersionCommand(
                request.getParkId(),
                request.getVersionCode(),
                request.getVersionLabel(),
                request.getRoadNodeCount(),
                request.getRoadSegmentCount(),
                request.getStationCount(),
                request.getBuildingBlockCount(),
                request.getPublishedBy(),
                request.getIsActive(),
                request.getChecksum(),
                request.getRemark());
    }

    private AdminStationServicePositionResponse toPositionResponse(PositionView position) {
        return AdminStationServicePositionResponse.builder()
                .id(position.id())
                .stationId(position.stationId())
                .stationCode(position.stationCode())
                .stationName(position.stationName())
                .positionCode(position.positionCode())
                .positionName(position.positionName())
                .coordLng(position.coordLng())
                .coordLat(position.coordLat())
                .coordX(position.coordX())
                .coordY(position.coordY())
                .accessNodeCode(position.accessNodeCode())
                .serviceDirection(position.serviceDirection())
                .allowedVehicleTypes(position.allowedVehicleTypes())
                .capacityLimit(position.capacityLimit())
                .status(position.status())
                .reservedVehicleId(position.reservedVehicleId())
                .reservedUntil(position.reservedUntil())
                .remark(position.remark())
                .createdAt(position.createdAt())
                .updatedAt(position.updatedAt())
                .build();
    }

    private AdminMapDataVersionResponse toMapVersionResponse(MapVersionView version) {
        return AdminMapDataVersionResponse.builder()
                .id(version.id())
                .parkId(version.parkId())
                .parkName(version.parkName())
                .versionCode(version.versionCode())
                .versionLabel(version.versionLabel())
                .roadNodeCount(version.roadNodeCount())
                .roadSegmentCount(version.roadSegmentCount())
                .stationCount(version.stationCount())
                .buildingBlockCount(version.buildingBlockCount())
                .publishedAt(version.publishedAt())
                .publishedBy(version.publishedBy())
                .isActive(version.isActive())
                .checksum(version.checksum())
                .remark(version.remark())
                .createdAt(version.createdAt())
                .updatedAt(version.updatedAt())
                .build();
    }
}
