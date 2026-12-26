package com.fsd.dispatch.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public interface StationServicePositionManagementService {

    List<PositionView> listByStation(Long stationId);

    PositionView create(UpsertPositionCommand command);

    PositionView update(Long positionId, UpsertPositionCommand command);

    PositionView toggleStatus(Long positionId);

    void delete(Long positionId);

    List<PositionView> listAvailable(Long stationId);

    List<MapVersionView> listMapVersions(Long parkId);

    MapVersionView getActiveMapVersion(Long parkId);

    MapVersionView createMapVersion(UpsertMapVersionCommand command);

    MapVersionView activateMapVersion(Long versionId);

    record UpsertPositionCommand(Long stationId,
                                 String positionCode,
                                 String positionName,
                                 BigDecimal coordLng,
                                 BigDecimal coordLat,
                                 BigDecimal coordX,
                                 BigDecimal coordY,
                                 String accessNodeCode,
                                 String serviceDirection,
                                 String allowedVehicleTypes,
                                 Integer capacityLimit,
                                 String status,
                                 String remark) {
    }

    record PositionView(Long id,
                        Long stationId,
                        String stationCode,
                        String stationName,
                        String positionCode,
                        String positionName,
                        BigDecimal coordLng,
                        BigDecimal coordLat,
                        BigDecimal coordX,
                        BigDecimal coordY,
                        String accessNodeCode,
                        String serviceDirection,
                        String allowedVehicleTypes,
                        Integer capacityLimit,
                        String status,
                        Long reservedVehicleId,
                        LocalDateTime reservedUntil,
                        String remark,
                        LocalDateTime createdAt,
                        LocalDateTime updatedAt) {
    }

    record UpsertMapVersionCommand(Long parkId,
                                   String versionCode,
                                   String versionLabel,
                                   Integer roadNodeCount,
                                   Integer roadSegmentCount,
                                   Integer stationCount,
                                   Integer buildingBlockCount,
                                   String publishedBy,
                                   Integer isActive,
                                   String checksum,
                                   String remark) {
    }

    record MapVersionView(Long id,
                          Long parkId,
                          String parkName,
                          String versionCode,
                          String versionLabel,
                          Integer roadNodeCount,
                          Integer roadSegmentCount,
                          Integer stationCount,
                          Integer buildingBlockCount,
                          LocalDateTime publishedAt,
                          String publishedBy,
                          Integer isActive,
                          String checksum,
                          String remark,
                          LocalDateTime createdAt,
                          LocalDateTime updatedAt) {
    }
}
