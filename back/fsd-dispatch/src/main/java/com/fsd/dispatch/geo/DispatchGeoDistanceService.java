package com.fsd.dispatch.geo;

import com.fsd.dispatch.config.GeoDispatchProperties;
import com.fsd.dispatch.entity.ParkEntity;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.ParkGeoTransformService.ParkPoint;
import com.fsd.dispatch.geo.spi.DistanceMatrixResult;
import com.fsd.dispatch.mapper.ParkMapper;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.vehicle.entity.VehicleEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * 派单距离估算：园区路网为主，可选叠加外部道路距离矩阵（经 {@link DistanceProviderChain} 逐级降级）。
 * 公开道路距离不参与 {@code isReachable}，仅影响评分排序。
 *
 * <p>本类只依赖中性距离链；混合权重合成与米→园区像素换算属于领域评分逻辑，保留在本类内。
 */
@Service
public class DispatchGeoDistanceService {

    private final FleetGeoResolver fleetGeoResolver;
    private final FleetRuntimeService fleetRuntimeService;
    private final DistanceProviderChain distanceChain;
    private final GeoDispatchProperties geoDispatchProperties;
    private final ParkMapper parkMapper;
    private final ParkGeoTransformService parkGeoTransformService;
    private final VehiclePositionResolver vehiclePositionResolver;

    public DispatchGeoDistanceService(FleetGeoResolver fleetGeoResolver,
                                      FleetRuntimeService fleetRuntimeService,
                                      DistanceProviderChain distanceChain,
                                      GeoDispatchProperties geoDispatchProperties,
                                      ParkMapper parkMapper,
                                      ParkGeoTransformService parkGeoTransformService,
                                      VehiclePositionResolver vehiclePositionResolver) {
        this.fleetGeoResolver = fleetGeoResolver;
        this.fleetRuntimeService = fleetRuntimeService;
        this.distanceChain = distanceChain;
        this.geoDispatchProperties = geoDispatchProperties;
        this.parkMapper = parkMapper;
        this.parkGeoTransformService = parkGeoTransformService;
        this.vehiclePositionResolver = vehiclePositionResolver;
    }

    public boolean isGeoBlendEnabled() {
        return distanceChain.anyAvailable();
    }

    /**
     * 车辆位姿只从 {@link VehiclePositionResolver} 取（列的空间语义按 linkMode 而变，见 §7.2）：
     * 像素经仿射变换推 GPS；真车列里已是 GCJ-02，直取即可。
     */
    public Optional<GeoPoint> resolveVehicleGeo(VehicleEntity vehicle) {
        Optional<ParkPoint> park = vehiclePositionResolver.toPark(vehicle);
        return fleetRuntimeService.get(vehicle.getId())
                .flatMap(runtime -> fleetGeoResolver.resolve(
                        runtime.getX() != null ? runtime.getX() : park.map(ParkPoint::x).orElse(null),
                        runtime.getY() != null ? runtime.getY() : park.map(ParkPoint::y).orElse(null),
                        runtime.getLongitude(),
                        runtime.getLatitude()))
                .or(() -> vehiclePositionResolver.toGeo(vehicle));
    }

    public Optional<GeoPoint> resolveStationGeo(ParkStationResponse station) {
        if (station.getCoordLng() != null && station.getCoordLat() != null) {
            return Optional.of(new GeoPoint(station.getCoordLng(), station.getCoordLat()));
        }
        return parkGeoTransformService.toGcj02(station.getX(), station.getY());
    }

    /**
     * 对候选车辆批量应用 N-1 距离混合（索引与 candidates 对齐）。
     */
    public List<Double> applyGeoBlend(List<VehicleEntity> candidates,
                                      ParkStationResponse pickup,
                                      List<Double> parkDistancesPx) {
        if (!isGeoBlendEnabled() || candidates.isEmpty()) {
            return parkDistancesPx;
        }
        Optional<GeoPoint> dest = resolveStationGeo(pickup);
        if (dest.isEmpty()) {
            return parkDistancesPx;
        }
        List<GeoPoint> origins = new ArrayList<>(candidates.size());
        for (VehicleEntity vehicle : candidates) {
            origins.add(resolveVehicleGeo(vehicle).orElse(null));
        }
        if (origins.stream().allMatch(point -> point == null)) {
            return parkDistancesPx;
        }
        List<GeoPoint> safeOrigins = new ArrayList<>(origins.size());
        for (GeoPoint point : origins) {
            safeOrigins.add(point != null ? point : dest.get());
        }
        Optional<DistanceMatrixResult> matrix = distanceChain.firstAvailable(safeOrigins, dest.get());
        double blendWeight = Math.max(0D, Math.min(1D, geoDispatchProperties.getBlendWeight()));
        List<Double> result = new ArrayList<>(candidates.size());
        for (int i = 0; i < candidates.size(); i++) {
            double parkPx = parkDistancesPx.get(i) == null ? Double.MAX_VALUE : parkDistancesPx.get(i);
            if (blendWeight <= 0D || matrix.isEmpty()) {
                result.add(parkPx);
                continue;
            }
            List<Double> meters = matrix.get().distanceMeters();
            double geoPx = i < meters.size() ? metersToParkPx(meters.get(i), parkPx) : parkPx;
            result.add(parkPx * (1D - blendWeight) + geoPx * blendWeight);
        }
        return result;
    }

    /** 米 → 园区 px（与 ParkGeoTransform 比例一致，用于评分量级对齐）。 */
    private double metersToParkPx(double meters, double parkPx) {
        if (meters < 0 || Double.isInfinite(meters) || Double.isNaN(meters)) {
            return parkPx;
        }
        // 默认 2400m 宽 / 1200px → 2m/px
        return meters / 2.0;
    }

    /**
     * 计算跨园区配送距离
     * @param fromParkId 起始园区ID
     * @param toParkId 目标园区ID
     * @return 距离（米），如果不可达返回 Double.MAX_VALUE
     */
    public double calculateCrossParkDistance(Long fromParkId, Long toParkId) {
        if (fromParkId == null || toParkId == null) {
            return Double.MAX_VALUE;
        }
        ParkEntity fromPark = parkMapper.selectById(fromParkId);
        ParkEntity toPark = parkMapper.selectById(toParkId);
        if (fromPark == null || toPark == null
                || fromPark.getCenterLng() == null || fromPark.getCenterLat() == null
                || toPark.getCenterLng() == null || toPark.getCenterLat() == null) {
            return Double.MAX_VALUE;
        }
        GeoPoint from = new GeoPoint(fromPark.getCenterLng(), fromPark.getCenterLat());
        GeoPoint to = new GeoPoint(toPark.getCenterLng(), toPark.getCenterLat());
        return GeoPolygonUtils.haversineMeters(from, to);
    }
}
