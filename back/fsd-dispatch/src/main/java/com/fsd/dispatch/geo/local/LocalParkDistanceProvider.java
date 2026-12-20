package com.fsd.dispatch.geo.local;

import com.fsd.dispatch.geo.GeoPolygonUtils;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.spi.CoordinateBasis;
import com.fsd.dispatch.geo.spi.DispatchDistanceProvider;
import com.fsd.dispatch.geo.spi.DistanceMatrixResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

/**
 * 本地距离兜底 provider：基于 haversine 球面距离（米），不依赖任何外部服务。
 *
 * <p>作为距离链的离线兜底，排在高德外部矩阵之后（{@code @Order(20)}）；
 * 全部 provider 失败时领域服务退回园区像素距离（parkDistancesPx）。
 */
@Service
@Order(20)
public class LocalParkDistanceProvider implements DispatchDistanceProvider {

    @Override
    public String providerName() {
        return "local-park";
    }

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public Optional<DistanceMatrixResult> batchDistance(List<GeoPoint> origins, GeoPoint destination) {
        if (origins == null || origins.isEmpty()
                || destination == null || destination.longitude() == null || destination.latitude() == null) {
            return Optional.empty();
        }
        List<Double> meters = new ArrayList<>(origins.size());
        for (GeoPoint origin : origins) {
            if (origin == null || origin.longitude() == null || origin.latitude() == null) {
                meters.add(Double.MAX_VALUE);
                continue;
            }
            meters.add(GeoPolygonUtils.haversineMeters(origin, destination));
        }
        return Optional.of(new DistanceMatrixResult(meters, providerName(), CoordinateBasis.GCJ02));
    }
}
