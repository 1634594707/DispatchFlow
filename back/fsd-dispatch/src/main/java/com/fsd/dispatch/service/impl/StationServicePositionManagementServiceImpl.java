package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.MapDataVersionEntity;
import com.fsd.dispatch.entity.StationEntity;
import com.fsd.dispatch.entity.StationServicePositionEntity;
import com.fsd.dispatch.mapper.MapDataVersionMapper;
import com.fsd.dispatch.mapper.StationMapper;
import com.fsd.dispatch.mapper.StationServicePositionMapper;
import com.fsd.dispatch.service.ParkManagementService;
import com.fsd.dispatch.service.StationServicePositionManagementService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StationServicePositionManagementServiceImpl implements StationServicePositionManagementService {

    private final StationServicePositionMapper positionMapper;
    private final StationMapper stationMapper;
    private final ParkManagementService parkManagementService;
    private final MapDataVersionMapper mapDataVersionMapper;

    public StationServicePositionManagementServiceImpl(StationServicePositionMapper positionMapper,
                                                         StationMapper stationMapper,
                                                         ParkManagementService parkManagementService,
                                                         MapDataVersionMapper mapDataVersionMapper) {
        this.positionMapper = positionMapper;
        this.stationMapper = stationMapper;
        this.parkManagementService = parkManagementService;
        this.mapDataVersionMapper = mapDataVersionMapper;
    }

    @Override
    public List<PositionView> listByStation(Long stationId) {
        return listPositions(stationId, false);
    }

    @Override
    @Transactional
    public PositionView create(UpsertPositionCommand command) {
        if (command.stationId() == null) {
            throw new BusinessException("STATION_REQUIRED", "站点ID不能为空");
        }
        StationEntity station = requireStation(command.stationId());
        if (command.positionCode() == null || command.positionCode().isBlank()) {
            throw new BusinessException("POSITION_CODE_REQUIRED", "服务位编码不能为空");
        }
        StationServicePositionEntity entity = new StationServicePositionEntity();
        applyFields(entity, command);
        entity.setStationId(station.getId());
        entity.setStatus(resolveStatus(command.status(), "ACTIVE"));
        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());
        entity.setDeleted(0);
        positionMapper.insert(entity);
        return toPositionView(entity, station);
    }

    @Override
    @Transactional
    public PositionView update(Long positionId, UpsertPositionCommand command) {
        StationServicePositionEntity entity = requirePosition(positionId);
        StationEntity station = requireStation(entity.getStationId());
        applyFields(entity, command);
        if (command.status() != null && !command.status().isBlank()) {
            entity.setStatus(resolveStatus(command.status(), "ACTIVE"));
        }
        entity.setUpdatedAt(LocalDateTime.now());
        positionMapper.updateById(entity);
        return toPositionView(entity, station);
    }

    @Override
    @Transactional
    public PositionView toggleStatus(Long positionId) {
        StationServicePositionEntity entity = requirePosition(positionId);
        StationEntity station = requireStation(entity.getStationId());
        String status = entity.getStatus();
        if ("ACTIVE".equalsIgnoreCase(status)) {
            entity.setStatus("OUT_OF_SERVICE");
        } else if ("OUT_OF_SERVICE".equalsIgnoreCase(status)
                || "MAINTENANCE".equalsIgnoreCase(status)
                || "RESERVED".equalsIgnoreCase(status)
                || "OCCUPIED".equalsIgnoreCase(status)) {
            entity.setStatus("ACTIVE");
            entity.setReservedVehicleId(null);
            entity.setReservedUntil(null);
        } else {
            entity.setStatus("ACTIVE");
        }
        entity.setUpdatedAt(LocalDateTime.now());
        positionMapper.updateById(entity);
        return toPositionView(entity, station);
    }

    @Override
    @Transactional
    public void delete(Long positionId) {
        StationServicePositionEntity entity = requirePosition(positionId);
        entity.setDeleted(1);
        entity.setUpdatedAt(LocalDateTime.now());
        positionMapper.updateById(entity);
    }

    @Override
    public List<PositionView> listAvailable(Long stationId) {
        return listPositions(stationId, true);
    }

    private List<PositionView> listPositions(Long stationId, boolean availableOnly) {
        if (stationId == null) {
            return List.of();
        }
        StationEntity station = requireStation(stationId);
        return positionMapper.selectList(new LambdaQueryWrapper<StationServicePositionEntity>()
                        .eq(StationServicePositionEntity::getStationId, stationId)
                        .eq(availableOnly, StationServicePositionEntity::getStatus, "ACTIVE")
                        .isNull(availableOnly, StationServicePositionEntity::getReservedVehicleId)
                        .eq(StationServicePositionEntity::getDeleted, 0)
                        .orderByAsc(StationServicePositionEntity::getPositionCode))
                .stream()
                .map(position -> toPositionView(position, station))
                .toList();
    }

    @Override
    public List<MapVersionView> listMapVersions(Long parkId) {
        LambdaQueryWrapper<MapDataVersionEntity> wrapper = new LambdaQueryWrapper<MapDataVersionEntity>()
                .eq(MapDataVersionEntity::getDeleted, 0)
                .orderByDesc(MapDataVersionEntity::getIsActive)
                .orderByDesc(MapDataVersionEntity::getPublishedAt);
        if (parkId != null) {
            wrapper.eq(MapDataVersionEntity::getParkId, parkId);
        }
        Map<Long, String> parkNames = parkManagementService.parkNames();
        return mapDataVersionMapper.selectList(wrapper).stream()
                .map(version -> toMapVersionView(version, parkNames.get(version.getParkId())))
                .toList();
    }

    @Override
    public MapVersionView getActiveMapVersion(Long parkId) {
        if (parkId == null) {
            return null;
        }
        Map<Long, String> parkNames = parkManagementService.parkNames();
        MapDataVersionEntity entity = mapDataVersionMapper.selectOne(new LambdaQueryWrapper<MapDataVersionEntity>()
                .eq(MapDataVersionEntity::getParkId, parkId)
                .eq(MapDataVersionEntity::getIsActive, 1)
                .eq(MapDataVersionEntity::getDeleted, 0)
                .last("LIMIT 1"));
        return entity == null ? null : toMapVersionView(entity, parkNames.get(entity.getParkId()));
    }

    @Override
    @Transactional
    public MapVersionView createMapVersion(UpsertMapVersionCommand command) {
        if (command.parkId() == null) {
            throw new BusinessException("PARK_REQUIRED", "园区ID不能为空");
        }
        if (command.versionCode() == null || command.versionCode().isBlank()) {
            throw new BusinessException("VERSION_CODE_REQUIRED", "版本编码不能为空");
        }
        String parkName = parkManagementService.requirePark(command.parkId()).parkName();
        MapDataVersionEntity entity = new MapDataVersionEntity();
        entity.setParkId(command.parkId());
        entity.setVersionCode(command.versionCode().trim());
        entity.setVersionLabel(command.versionLabel());
        entity.setRoadNodeCount(command.roadNodeCount());
        entity.setRoadSegmentCount(command.roadSegmentCount());
        entity.setStationCount(command.stationCount());
        entity.setBuildingBlockCount(command.buildingBlockCount());
        entity.setPublishedAt(LocalDateTime.now());
        entity.setPublishedBy(command.publishedBy());
        entity.setIsActive(command.isActive() != null && command.isActive() == 1 ? 1 : 0);
        entity.setChecksum(command.checksum());
        entity.setRemark(command.remark());
        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());
        entity.setDeleted(0);
        if (entity.getIsActive() == 1) {
            deactivateOtherVersions(entity.getParkId(), null);
        }
        mapDataVersionMapper.insert(entity);
        return toMapVersionView(entity, parkName);
    }

    @Override
    @Transactional
    public MapVersionView activateMapVersion(Long versionId) {
        MapDataVersionEntity entity = requireMapVersion(versionId);
        String parkName = parkManagementService.requirePark(entity.getParkId()).parkName();
        deactivateOtherVersions(entity.getParkId(), versionId);
        entity.setIsActive(1);
        entity.setUpdatedAt(LocalDateTime.now());
        mapDataVersionMapper.updateById(entity);
        return toMapVersionView(entity, parkName);
    }

    private void deactivateOtherVersions(Long parkId, Long exceptVersionId) {
        LambdaUpdateWrapper<MapDataVersionEntity> update = new LambdaUpdateWrapper<MapDataVersionEntity>()
                .eq(MapDataVersionEntity::getParkId, parkId)
                .eq(MapDataVersionEntity::getIsActive, 1)
                .eq(MapDataVersionEntity::getDeleted, 0)
                .set(MapDataVersionEntity::getIsActive, 0)
                .set(MapDataVersionEntity::getUpdatedAt, LocalDateTime.now());
        if (exceptVersionId != null) {
            update.ne(MapDataVersionEntity::getId, exceptVersionId);
        }
        mapDataVersionMapper.update(null, update);
    }

    private void applyFields(StationServicePositionEntity entity, UpsertPositionCommand command) {
        entity.setPositionCode(command.positionCode());
        entity.setPositionName(command.positionName());
        entity.setCoordLng(command.coordLng());
        entity.setCoordLat(command.coordLat());
        entity.setCoordX(command.coordX());
        entity.setCoordY(command.coordY());
        entity.setAccessNodeCode(command.accessNodeCode());
        entity.setServiceDirection(command.serviceDirection());
        entity.setAllowedVehicleTypes(command.allowedVehicleTypes());
        entity.setCapacityLimit(command.capacityLimit());
        entity.setRemark(command.remark());
    }

    private String resolveStatus(String status, String fallback) {
        if (status == null || status.isBlank()) {
            return fallback;
        }
        return status.trim().toUpperCase(Locale.ROOT);
    }

    private StationEntity requireStation(Long stationId) {
        StationEntity station = stationMapper.selectById(stationId);
        if (station == null || station.getDeleted() != null && station.getDeleted() != 0) {
            throw new BusinessException("STATION_NOT_FOUND", "站点不存在");
        }
        return station;
    }

    private StationServicePositionEntity requirePosition(Long positionId) {
        StationServicePositionEntity entity = positionMapper.selectById(positionId);
        if (entity == null || entity.getDeleted() != null && entity.getDeleted() != 0) {
            throw new BusinessException("SERVICE_POSITION_NOT_FOUND", "服务位不存在");
        }
        return entity;
    }

    private MapDataVersionEntity requireMapVersion(Long versionId) {
        MapDataVersionEntity entity = mapDataVersionMapper.selectById(versionId);
        if (entity == null || entity.getDeleted() != null && entity.getDeleted() != 0) {
            throw new BusinessException("MAP_VERSION_NOT_FOUND", "地图版本不存在");
        }
        return entity;
    }

    private PositionView toPositionView(StationServicePositionEntity position, StationEntity station) {
        return new PositionView(
                position.getId(),
                position.getStationId(),
                station.getStationCode(),
                station.getStationName(),
                position.getPositionCode(),
                position.getPositionName(),
                position.getCoordLng(),
                position.getCoordLat(),
                position.getCoordX(),
                position.getCoordY(),
                position.getAccessNodeCode(),
                position.getServiceDirection(),
                position.getAllowedVehicleTypes(),
                position.getCapacityLimit(),
                position.getStatus(),
                position.getReservedVehicleId(),
                position.getReservedUntil(),
                position.getRemark(),
                position.getCreatedAt(),
                position.getUpdatedAt());
    }

    private MapVersionView toMapVersionView(MapDataVersionEntity version, String parkName) {
        return new MapVersionView(
                version.getId(),
                version.getParkId(),
                parkName,
                version.getVersionCode(),
                version.getVersionLabel(),
                version.getRoadNodeCount(),
                version.getRoadSegmentCount(),
                version.getStationCount(),
                version.getBuildingBlockCount(),
                version.getPublishedAt(),
                version.getPublishedBy(),
                version.getIsActive(),
                version.getChecksum(),
                version.getRemark(),
                version.getCreatedAt(),
                version.getUpdatedAt());
    }
}
