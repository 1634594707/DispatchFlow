package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.BatterySwapCabinetEntity;
import com.fsd.dispatch.entity.BuildingBlockEntity;
import com.fsd.dispatch.entity.ChargingPileEntity;
import com.fsd.dispatch.entity.MapDataVersionEntity;
import com.fsd.dispatch.entity.ParkEntity;
import com.fsd.dispatch.entity.ParkGeofenceEntity;
import com.fsd.dispatch.entity.RoadNodeEntity;
import com.fsd.dispatch.entity.RoadSegmentEntity;
import com.fsd.dispatch.entity.StationEntity;
import com.fsd.dispatch.map.MapContentDigest;
import com.fsd.dispatch.mapper.BatterySwapCabinetMapper;
import com.fsd.dispatch.mapper.BuildingBlockMapper;
import com.fsd.dispatch.mapper.ChargingPileMapper;
import com.fsd.dispatch.mapper.MapDataVersionMapper;
import com.fsd.dispatch.mapper.ParkGeofenceMapper;
import com.fsd.dispatch.mapper.ParkMapper;
import com.fsd.dispatch.mapper.RoadNodeMapper;
import com.fsd.dispatch.mapper.RoadSegmentMapper;
import com.fsd.dispatch.mapper.StationMapper;
import com.fsd.dispatch.service.MapReleaseService;
import com.fsd.dispatch.service.ParkRoutePlannerService;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
public class MapReleaseServiceImpl implements MapReleaseService {

    private static final DateTimeFormatter CODE_TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final RoadNodeMapper roadNodeMapper;
    private final RoadSegmentMapper roadSegmentMapper;
    private final ParkGeofenceMapper geofenceMapper;
    private final StationMapper stationMapper;
    private final BuildingBlockMapper buildingBlockMapper;
    private final ChargingPileMapper chargingPileMapper;
    private final BatterySwapCabinetMapper swapCabinetMapper;
    private final MapDataVersionMapper versionMapper;
    private final ParkMapper parkMapper;
    private final ParkRoutePlannerService routePlannerService;

    public MapReleaseServiceImpl(RoadNodeMapper roadNodeMapper,
                                 RoadSegmentMapper roadSegmentMapper,
                                 ParkGeofenceMapper geofenceMapper,
                                 StationMapper stationMapper,
                                 BuildingBlockMapper buildingBlockMapper,
                                 ChargingPileMapper chargingPileMapper,
                                 BatterySwapCabinetMapper swapCabinetMapper,
                                 MapDataVersionMapper versionMapper,
                                 ParkMapper parkMapper,
                                 ParkRoutePlannerService routePlannerService) {
        this.roadNodeMapper = roadNodeMapper;
        this.roadSegmentMapper = roadSegmentMapper;
        this.geofenceMapper = geofenceMapper;
        this.stationMapper = stationMapper;
        this.buildingBlockMapper = buildingBlockMapper;
        this.chargingPileMapper = chargingPileMapper;
        this.swapCabinetMapper = swapCabinetMapper;
        this.versionMapper = versionMapper;
        this.parkMapper = parkMapper;
        this.routePlannerService = routePlannerService;
    }

    @Override
    public MapContentDigest.Result preview(Long parkId) {
        requirePark(parkId);
        return digestOf(parkId);
    }

    @Override
    @Transactional
    public MapReleaseSnapshot publish(Long parkId, String operator, String label, String remark) {
        requirePark(parkId);
        MapContentDigest.Result digest = digestOf(parkId);

        MapDataVersionEntity active = activeEntity(parkId);
        if (active != null && Objects.equals(active.getChecksum(), digest.sha256())) {
            // 幂等：内容没变就不发新版本。否则"回滚到上一版"会滚到一份一模一样的图。
            log.info("地图发布幂等命中：park={} version={} digest={}",
                    parkId, active.getVersionCode(), digest.shortDigest());
            return toSnapshot(active, false);
        }

        MapDataVersionEntity entity = new MapDataVersionEntity();
        entity.setParkId(parkId);
        entity.setVersionCode(nextVersionCode(parkId));
        entity.setVersionLabel(label == null || label.isBlank()
                ? "发布 " + LocalDateTime.now().format(CODE_TS) : label.trim());
        entity.setRoadNodeCount(digest.nodeCount());
        entity.setRoadSegmentCount(digest.segmentCount());
        entity.setGeofenceCount(digest.geofenceCount());
        entity.setStationCount(digest.stationCount());
        entity.setBuildingBlockCount(digest.buildingCount());
        entity.setChargingPileCount(digest.chargingPileCount());
        entity.setSwapCabinetCount(digest.swapCabinetCount());
        entity.setChecksum(digest.sha256());
        entity.setDigestScope(MapContentDigest.SCOPE);
        entity.setPublishedAt(LocalDateTime.now());
        entity.setPublishedBy(operator);
        entity.setIsActive(1);
        entity.setRemark(remark);
        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());
        entity.setDeleted(0);

        deactivateOthers(parkId, null);
        versionMapper.insert(entity);
        // 发布后必须让图缓存失效：缓存 TTL 是 60 s，不失效的话工作台已经显示新版本号，
        // 而派车还在用旧图算路线 —— 这正是"版本对不上"最难查的一类。
        routePlannerService.invalidateGraphCache();
        log.info("地图发布：park={} version={} digest={} nodes={} segments={} fences={} stations={} "
                        + "buildings={} piles={} cabinets={}",
                parkId, entity.getVersionCode(), digest.shortDigest(), digest.nodeCount(),
                digest.segmentCount(), digest.geofenceCount(), digest.stationCount(),
                digest.buildingCount(), digest.chargingPileCount(), digest.swapCabinetCount());
        return toSnapshot(entity, true);
    }

    @Override
    @Transactional
    public MapReleaseSnapshot rollback(Long parkId, String operator) {
        requirePark(parkId);
        MapDataVersionEntity active = activeEntity(parkId);
        if (active == null) {
            throw new BusinessException("MAP_RELEASE_MISSING",
                    "该园区没有生效的地图发布版本，无法回滚；请先发布一版");
        }
        MapDataVersionEntity previous = versionMapper.selectOne(new LambdaQueryWrapper<MapDataVersionEntity>()
                .eq(MapDataVersionEntity::getParkId, parkId)
                .eq(MapDataVersionEntity::getDeleted, 0)
                .eq(MapDataVersionEntity::getIsActive, 0)
                .lt(MapDataVersionEntity::getPublishedAt, active.getPublishedAt())
                .orderByDesc(MapDataVersionEntity::getPublishedAt)
                .last("LIMIT 1"));
        if (previous == null) {
            throw new BusinessException("MAP_RELEASE_NO_PREVIOUS",
                    "没有可回滚的上一版（当前版本 " + active.getVersionCode() + " 是最早的一版）");
        }
        deactivateOthers(parkId, previous.getId());
        previous.setIsActive(1);
        previous.setUpdatedAt(LocalDateTime.now());
        versionMapper.updateById(previous);
        routePlannerService.invalidateGraphCache();
        log.warn("地图回滚：park={} {} -> {}（操作人 {}）",
                parkId, active.getVersionCode(), previous.getVersionCode(), operator);
        return toSnapshot(previous, false);
    }

    @Override
    public Optional<MapReleaseVersion> activeRelease(Long parkId) {
        if (parkId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(activeEntity(parkId)).map(this::toVersion);
    }

    @Override
    public MapReleaseState state(Long parkId) {
        if (parkId == null) {
            return MapReleaseState.missing("PARK_REQUIRED", "缺少园区标识");
        }
        MapDataVersionEntity active = activeEntity(parkId);
        if (active == null) {
            return MapReleaseState.missing("MAP_RELEASE_MISSING",
                    "该园区尚未发布地图版本：受理与派车会用到未固化内容的路网");
        }
        return new MapReleaseState(true, active.getId(), active.getVersionCode(),
                active.getChecksum(), active.getPublishedAt(), null, null);
    }

    @Override
    public String versionString(Long parkId) {
        MapDataVersionEntity active = parkId == null ? null : activeEntity(parkId);
        if (active == null) {
            return null;
        }
        String digest = active.getChecksum() == null ? "" : active.getChecksum().substring(0, 12);
        return "release=" + active.getVersionCode() + ",digest=" + digest;
    }

    @Override
    public List<MapReleaseVersion> history(Long parkId) {
        if (parkId == null) {
            return List.of();
        }
        return versionMapper.selectList(new LambdaQueryWrapper<MapDataVersionEntity>()
                .eq(MapDataVersionEntity::getParkId, parkId)
                .eq(MapDataVersionEntity::getDeleted, 0)
                .orderByDesc(MapDataVersionEntity::getPublishedAt))
                .stream().map(this::toVersion).toList();
    }

    @Override
    public String activeVersionCode(Long parkId) {
        return activeRelease(parkId).map(MapReleaseVersion::versionCode).orElse(null);
    }

    private MapReleaseVersion toVersion(MapDataVersionEntity version) {
        return MapReleaseVersion.builder()
                .id(version.getId())
                .parkId(version.getParkId())
                .versionCode(version.getVersionCode())
                .versionLabel(version.getVersionLabel())
                .roadNodeCount(version.getRoadNodeCount())
                .roadSegmentCount(version.getRoadSegmentCount())
                .stationCount(version.getStationCount())
                .buildingBlockCount(version.getBuildingBlockCount())
                .geofenceCount(version.getGeofenceCount())
                .chargingPileCount(version.getChargingPileCount())
                .swapCabinetCount(version.getSwapCabinetCount())
                .publishedAt(version.getPublishedAt())
                .publishedBy(version.getPublishedBy())
                .isActive(version.getIsActive())
                .checksum(version.getChecksum())
                .digestScope(version.getDigestScope())
                .remark(version.getRemark())
                .createdAt(version.getCreatedAt())
                .updatedAt(version.getUpdatedAt())
                .deleted(version.getDeleted())
                .build();
    }

    private static MapReleaseSnapshot toSnapshot(MapDataVersionEntity e, boolean created) {
        return new MapReleaseSnapshot(e.getId(), e.getParkId(), e.getVersionCode(),
                e.getVersionLabel(), e.getChecksum(), e.getDigestScope(),
                nz(e.getRoadNodeCount()), nz(e.getRoadSegmentCount()), nz(e.getGeofenceCount()),
                nz(e.getStationCount()), nz(e.getBuildingBlockCount()),
                nz(e.getChargingPileCount()), nz(e.getSwapCabinetCount()),
                e.getPublishedAt(), e.getPublishedBy(), created);
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

    // ---------------------------------------------------------------- 内部

    private MapContentDigest.Result digestOf(Long parkId) {
        List<RoadNodeEntity> nodes = roadNodeMapper.selectList(new LambdaQueryWrapper<RoadNodeEntity>()
                .eq(RoadNodeEntity::getParkId, parkId)
                .eq(RoadNodeEntity::getStatus, "ACTIVE")
                .eq(RoadNodeEntity::getDeleted, 0));
        List<RoadSegmentEntity> segments = roadSegmentMapper.selectList(new LambdaQueryWrapper<RoadSegmentEntity>()
                .eq(RoadSegmentEntity::getParkId, parkId)
                .eq(RoadSegmentEntity::getStatus, "ACTIVE")
                .eq(RoadSegmentEntity::getDeleted, 0));
        List<ParkGeofenceEntity> geofences = geofenceMapper.selectList(new LambdaQueryWrapper<ParkGeofenceEntity>()
                .eq(ParkGeofenceEntity::getParkId, parkId)
                .eq(ParkGeofenceEntity::getStatus, "ACTIVE")
                .eq(ParkGeofenceEntity::getDeleted, 0));
        List<StationEntity> stations = stationMapper.selectList(new LambdaQueryWrapper<StationEntity>()
                .eq(StationEntity::getParkId, parkId)
                .eq(StationEntity::getDeleted, 0));
        List<BuildingBlockEntity> buildings = buildingBlockMapper.selectList(
                new LambdaQueryWrapper<BuildingBlockEntity>()
                        .eq(BuildingBlockEntity::getParkId, parkId)
                        .eq(BuildingBlockEntity::getDeleted, 0));
        List<ChargingPileEntity> piles = chargingPileMapper.selectList(new LambdaQueryWrapper<ChargingPileEntity>()
                .eq(ChargingPileEntity::getParkId, parkId)
                .eq(ChargingPileEntity::getDeleted, 0));
        List<BatterySwapCabinetEntity> cabinets = swapCabinetMapper.selectList(
                new LambdaQueryWrapper<BatterySwapCabinetEntity>()
                        .eq(BatterySwapCabinetEntity::getParkId, parkId)
                        .eq(BatterySwapCabinetEntity::getDeleted, 0));
        return MapContentDigest.of(nodes, segments, geofences, stations, buildings, piles, cabinets);
    }

    private MapDataVersionEntity activeEntity(Long parkId) {
        return versionMapper.selectOne(new LambdaQueryWrapper<MapDataVersionEntity>()
                .eq(MapDataVersionEntity::getParkId, parkId)
                .eq(MapDataVersionEntity::getIsActive, 1)
                .eq(MapDataVersionEntity::getDeleted, 0)
                .orderByDesc(MapDataVersionEntity::getPublishedAt)
                .last("LIMIT 1"));
    }

    private void deactivateOthers(Long parkId, Long exceptId) {
        LambdaUpdateWrapper<MapDataVersionEntity> update = new LambdaUpdateWrapper<MapDataVersionEntity>()
                .eq(MapDataVersionEntity::getParkId, parkId)
                .eq(MapDataVersionEntity::getIsActive, 1)
                .eq(MapDataVersionEntity::getDeleted, 0)
                .set(MapDataVersionEntity::getIsActive, 0)
                .set(MapDataVersionEntity::getUpdatedAt, LocalDateTime.now());
        if (exceptId != null) {
            update.ne(MapDataVersionEntity::getId, exceptId);
        }
        versionMapper.update(null, update);
    }

    /**
     * 版本号形如 {@code MR-20261207123045}。同一秒内重复发布（脚本重跑）时加 {@code -2/-3} 后缀，
     * 不去改时间戳 —— 版本号是给人看的，跳秒比撞号更难解释。
     */
    private String nextVersionCode(Long parkId) {
        String base = "MR-" + LocalDateTime.now().format(CODE_TS);
        String candidate = base;
        for (int i = 2; i < 100; i++) {
            Long exists = versionMapper.selectCount(new LambdaQueryWrapper<MapDataVersionEntity>()
                    .eq(MapDataVersionEntity::getParkId, parkId)
                    .eq(MapDataVersionEntity::getVersionCode, candidate)
                    .eq(MapDataVersionEntity::getDeleted, 0));
            if (exists == null || exists == 0) {
                return candidate;
            }
            candidate = base + "-" + i;
        }
        throw new BusinessException("MAP_RELEASE_CODE_EXHAUSTED", "同一秒内发布次数过多，请稍后重试");
    }

    private void requirePark(Long parkId) {
        if (parkId == null) {
            throw new BusinessException("PARK_REQUIRED", "园区ID不能为空");
        }
        ParkEntity park = parkMapper.selectById(parkId);
        if (park == null || (park.getDeleted() != null && park.getDeleted() != 0)) {
            throw new BusinessException("PARK_NOT_FOUND", "园区不存在：" + parkId);
        }
    }
}
