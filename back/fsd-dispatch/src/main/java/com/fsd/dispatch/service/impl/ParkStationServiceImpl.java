package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.common.enums.ParkStatus;
import com.fsd.common.enums.StationStatus;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.config.ParkPilotProperties;
import com.fsd.dispatch.entity.ParkEntity;
import com.fsd.dispatch.entity.StationEntity;
import com.fsd.dispatch.geo.GeoPolygonUtils;
import com.fsd.dispatch.geo.ParkGeoTransformService;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.entity.ParkGeofenceEntity;
import com.fsd.dispatch.mapper.ParkGeofenceMapper;
import com.fsd.dispatch.mapper.ParkMapper;
import com.fsd.dispatch.mapper.StationMapper;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.vo.ParkMetadataResponse;
import com.fsd.dispatch.vo.ParkResponse;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fsd.vehicle.service.VehicleParkLookup;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class ParkStationServiceImpl implements ParkStationService, VehicleParkLookup {

    private static final String OUT_OF_ZONE_MESSAGE =
            "该取送货点不在园区试点送货区内，区域20km外暂未开通";

    private final ParkMapper parkMapper;
    private final StationMapper stationMapper;
    private final ParkGeofenceMapper geofenceMapper;
    private final ParkPilotProperties parkPilotProperties;
    private final ParkGeoTransformService parkGeoTransformService;
    private final ObjectMapper objectMapper;

    public ParkStationServiceImpl(ParkMapper parkMapper,
                                  StationMapper stationMapper,
                                  ParkGeofenceMapper geofenceMapper,
                                  ParkPilotProperties parkPilotProperties,
                                  ParkGeoTransformService parkGeoTransformService,
                                  ObjectMapper objectMapper) {
        this.parkMapper = parkMapper;
        this.stationMapper = stationMapper;
        this.geofenceMapper = geofenceMapper;
        this.parkPilotProperties = parkPilotProperties;
        this.parkGeoTransformService = parkGeoTransformService;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean exists(Long parkId) {
        ParkEntity park = parkId == null ? null : parkMapper.selectById(parkId);
        return park != null && (park.getDeleted() == null || park.getDeleted() == 0);
    }

    @Override
    public Optional<ParkMetadataResponse> findParkMetadata(Long parkId) {
        ParkEntity park;
        if (parkId != null) {
            park = parkMapper.selectById(parkId);
        } else {
            // 元数据只认显式默认标记，不能回退到其他在用园区的坐标锚点。
            List<ParkEntity> records = parkMapper.selectPage(new Page<>(1, 1, false),
                    new LambdaQueryWrapper<ParkEntity>()
                            .eq(ParkEntity::getDefaultFlag, 1)
                            .eq(ParkEntity::getDeleted, 0)).getRecords();
            park = records.isEmpty() ? null : records.getFirst();
        }
        if (park == null) {
            return Optional.empty();
        }
        return Optional.of(ParkMetadataResponse.builder()
                .parkId(park.getId())
                .parkCode(park.getParkCode())
                .parkName(park.getParkName())
                .scenarioCode(park.getScenarioCode())
                .anchorLng(park.getAnchorLng())
                .anchorLat(park.getAnchorLat())
                .centerLng(park.getCenterLng())
                .centerLat(park.getCenterLat())
                .parkWidthPx(park.getMapWidth())
                .parkHeightPx(park.getMapHeight())
                .parkWidthMeters(park.getParkWidthMeters())
                .parkHeightMeters(park.getParkHeightMeters())
                .mapProvider(park.getMapProvider())
                .build());
    }

    @Override
    public ParkEntity requireDefaultPark() {
        Page<ParkEntity> defaultFlagPage = parkMapper.selectPage(new Page<>(1, 1, false), new LambdaQueryWrapper<ParkEntity>()
                .eq(ParkEntity::getDefaultFlag, 1)
                .eq(ParkEntity::getStatus, ParkStatus.ACTIVE.name())
                .eq(ParkEntity::getDeleted, 0));
        List<ParkEntity> defaultFlagRecords = defaultFlagPage.getRecords();
        ParkEntity park = defaultFlagRecords.isEmpty() ? null : defaultFlagRecords.get(0);
        if (park != null) {
            return park;
        }
        String defaultCode = parkPilotProperties.getDefaultParkCode();
        if (defaultCode != null && !defaultCode.isBlank()) {
            Page<ParkEntity> codePage = parkMapper.selectPage(new Page<>(1, 1, false), new LambdaQueryWrapper<ParkEntity>()
                    .eq(ParkEntity::getParkCode, defaultCode)
                    .eq(ParkEntity::getStatus, ParkStatus.ACTIVE.name())
                    .eq(ParkEntity::getDeleted, 0));
            List<ParkEntity> codeRecords = codePage.getRecords();
            park = codeRecords.isEmpty() ? null : codeRecords.get(0);
            if (park != null) {
                return park;
            }
        }
        Page<ParkEntity> anyActivePage = parkMapper.selectPage(new Page<>(1, 1, false), new LambdaQueryWrapper<ParkEntity>()
                .eq(ParkEntity::getStatus, ParkStatus.ACTIVE.name())
                .eq(ParkEntity::getDeleted, 0)
                .orderByDesc(ParkEntity::getDefaultFlag)
                .orderByAsc(ParkEntity::getId));
        List<ParkEntity> anyActiveRecords = anyActivePage.getRecords();
        park = anyActiveRecords.isEmpty() ? null : anyActiveRecords.get(0);
        if (park != null) {
            return park;
        }
        throw new BusinessException("PARK_NOT_FOUND", "Default park not configured");
    }

    @Override
    public ParkEntity requirePark(Long parkId) {
        ParkEntity park = parkMapper.selectOne(new LambdaQueryWrapper<ParkEntity>()
                .eq(ParkEntity::getId, parkId)
                .eq(ParkEntity::getDeleted, 0));
        if (park == null || !ParkStatus.ACTIVE.name().equals(park.getStatus())) {
            throw new BusinessException("PARK_NOT_FOUND", "Park not found or inactive");
        }
        return park;
    }

    @Override
    public ParkEntity requireParkByCode(String parkCode) {
        ParkEntity park = parkMapper.selectOne(new LambdaQueryWrapper<ParkEntity>()
                .eq(ParkEntity::getParkCode, parkCode)
                .eq(ParkEntity::getDeleted, 0));
        if (park == null || !ParkStatus.ACTIVE.name().equals(park.getStatus())) {
            throw new BusinessException("PARK_NOT_FOUND", "Park not found or inactive");
        }
        return park;
    }

    @Override
    public List<ParkResponse> listActiveParks() {
        return parkMapper.selectList(new LambdaQueryWrapper<ParkEntity>()
                        .eq(ParkEntity::getStatus, ParkStatus.ACTIVE.name())
                        .eq(ParkEntity::getDeleted, 0)
                        .orderByDesc(ParkEntity::getDefaultFlag)
                        .orderByAsc(ParkEntity::getId))
                .stream()
                .map(this::toParkResponse)
                .toList();
    }

    @Override
    public List<ParkStationResponse> listStations(Long parkId) {
        ParkEntity park = requirePark(parkId);
        return listActiveStations(park).stream()
                .map(station -> toStationResponse(park, station))
                .toList();
    }

    @Override
    public ParkStationResponse requireStation(Long stationId) {
        StationEntity station = stationMapper.selectOne(new LambdaQueryWrapper<StationEntity>()
                .eq(StationEntity::getId, stationId)
                .eq(StationEntity::getDeleted, 0));
        if (station == null || !StationStatus.ACTIVE.name().equals(station.getStatus())) {
            throw new BusinessException("PARK_STATION_NOT_FOUND", "Park station not found");
        }
        ParkEntity park = requirePark(station.getParkId());
        return toStationResponse(park, station);
    }

    @Override
    public void assertStationsBelongToSamePark(Long pickupStationId, Long dropoffStationId) {
        StationEntity pickup = requireStationEntity(pickupStationId);
        StationEntity dropoff = requireStationEntity(dropoffStationId);
        if (!Objects.equals(pickup.getParkId(), dropoff.getParkId())) {
            throw new BusinessException("PARK_STATION_CROSS_PARK", "Pickup and dropoff must be in the same park");
        }
    }

    @Override
    public void assertStationInPark(Long stationId, Long parkId) {
        StationEntity station = requireStationEntity(stationId);
        if (!Objects.equals(station.getParkId(), parkId)) {
            throw new BusinessException("PARK_STATION_MISMATCH", "Station does not belong to the selected park");
        }
    }

    /**
     * 站点必须落在 ACTIVE 的 {@code PARK-ZONE-*} 围栏并集内。
     *
     * <p>原名 {@code assertStationWithinDeliveryZone} 是误导：它从来没读过 {@code delivery_zone}
     * 那一列（该列已随 V65 删除），判的是几何围栏包含。
     */
    @Override
    public void assertStationWithinServiceArea(Long stationId, Long parkId) {
        StationEntity stationEntity = requireStationEntity(stationId);
        if (!isGeoDeliveryStation(stationEntity)) {
            return;
        }
        assertStationInPark(stationId, parkId);
        ParkStationResponse station = toStationResponse(requirePark(stationEntity.getParkId()), stationEntity);
        GeoPoint geo = resolveStationGeo(station);
        if (geo == null) {
            return;
        }
        List<ParkGeofenceEntity> boundaries = geofenceMapper.selectList(
                new LambdaQueryWrapper<ParkGeofenceEntity>()
                        .eq(ParkGeofenceEntity::getParkId, parkId)
                        .eq(ParkGeofenceEntity::getStatus, "ACTIVE")
                        .eq(ParkGeofenceEntity::getFenceType, "BOUNDARY")
                        .likeRight(ParkGeofenceEntity::getFenceCode, "PARK-ZONE-")
                        .eq(ParkGeofenceEntity::getDeleted, 0));
        if (boundaries.isEmpty()) {
            return;
        }
        boolean inside = boundaries.stream()
                .anyMatch(fence -> GeoPolygonUtils.contains(
                        parseFenceVertices(fence.getPolygonJson()), geo.longitude(), geo.latitude()));
        if (!inside) {
            throw new BusinessException("STATION_OUT_OF_SERVICE_AREA", OUT_OF_ZONE_MESSAGE);
        }
    }

    @Override
    public boolean isStationRoadAccessible(Long stationId) {
        StationEntity station = requireStationEntity(stationId);
        if (station.getCoordLng() == null || station.getCoordLat() == null) {
            return true;
        }
        List<ParkGeofenceEntity> boundaries = geofenceMapper.selectList(
                new LambdaQueryWrapper<ParkGeofenceEntity>()
                        .eq(ParkGeofenceEntity::getParkId, station.getParkId())
                        .eq(ParkGeofenceEntity::getStatus, "ACTIVE")
                        .eq(ParkGeofenceEntity::getFenceType, "BOUNDARY")
                        .eq(ParkGeofenceEntity::getDeleted, 0));
        if (boundaries.isEmpty()) {
            return true;
        }
        return boundaries.stream()
                .anyMatch(fence -> GeoPolygonUtils.contains(
                        parseFenceVertices(fence.getPolygonJson()),
                        station.getCoordLng(),
                        station.getCoordLat()));
    }

    private List<double[]> parseFenceVertices(String polygonJson) {
        if (polygonJson == null || polygonJson.isBlank()) {
            return List.of();
        }
        try {
            List<List<Number>> raw = objectMapper.readValue(polygonJson, new TypeReference<>() {
            });
            return raw.stream()
                    .filter(point -> point != null && point.size() >= 2)
                    .map(point -> new double[] {point.get(0).doubleValue(), point.get(1).doubleValue()})
                    .toList();
        } catch (java.io.IOException ex) {
            return List.of();
        }
    }

    private GeoPoint resolveStationGeo(ParkStationResponse station) {
        if (station.getCoordLng() != null && station.getCoordLat() != null) {
            return new GeoPoint(station.getCoordLng(), station.getCoordLat());
        }
        return parkGeoTransformService.toGcj02(station.getX(), station.getY()).orElse(null);
    }

    @Override
    public ParkStationResponse toStationResponse(ParkEntity park, StationEntity station) {
        return ParkStationResponse.builder()
                .parkId(park.getId())
                .parkCode(park.getParkCode())
                .stationId(station.getId())
                .stationCode(station.getStationCode())
                .stationName(station.getStationName())
                .stationType(station.getStationType())
                .x(station.getCoordX())
                .y(station.getCoordY())
                .coordLng(station.getCoordLng())
                .coordLat(station.getCoordLat())
                .area(station.getArea())
                .serviceHours(station.getServiceHours())
                .avgServiceSeconds(station.getAvgServiceSeconds())
                .capacityLimit(station.getCapacityLimit())
                .status(station.getStatus())
                .build();
    }

    private boolean isGeoDeliveryStation(StationEntity station) {
        if ("PARK".equals(station.getArea())) {
            return true;
        }
        String code = station.getStationCode();
        return code != null && code.startsWith("PARK-");
    }

    private StationEntity requireStationEntity(Long stationId) {
        StationEntity station = stationMapper.selectOne(new LambdaQueryWrapper<StationEntity>()
                .eq(StationEntity::getId, stationId)
                .eq(StationEntity::getDeleted, 0));
        if (station == null || !StationStatus.ACTIVE.name().equals(station.getStatus())) {
            throw new BusinessException("PARK_STATION_NOT_FOUND", "Park station not found");
        }
        return station;
    }

    private List<StationEntity> listActiveStations(ParkEntity park) {
        return stationMapper.selectList(new LambdaQueryWrapper<StationEntity>()
                        .eq(StationEntity::getParkId, park.getId())
                        .eq(StationEntity::getStatus, StationStatus.ACTIVE.name())
                        .eq(StationEntity::getDeleted, 0)
                        .orderByAsc(StationEntity::getSortOrder)
                        .orderByAsc(StationEntity::getId))
                .stream()
                .sorted(Comparator.comparing(StationEntity::getSortOrder, Comparator.nullsLast(Integer::compareTo))
                        .thenComparing(StationEntity::getId))
                .toList();
    }

    private ParkResponse toParkResponse(ParkEntity park) {
        return ParkResponse.builder()
                .parkId(park.getId())
                .parkCode(park.getParkCode())
                .parkName(park.getParkName())
                .mapWidth(park.getMapWidth())
                .mapHeight(park.getMapHeight())
                .defaultPark(park.getDefaultFlag() != null && park.getDefaultFlag() == 1)
                .build();
    }
}
