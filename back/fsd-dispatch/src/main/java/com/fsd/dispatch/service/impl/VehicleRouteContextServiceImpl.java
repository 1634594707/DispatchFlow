package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.dispatch.entity.RoadNodeEntity;
import com.fsd.dispatch.entity.RouteAuditEntity;
import com.fsd.dispatch.geo.GeoPolygonUtils;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.VehiclePositionResolver;
import com.fsd.dispatch.mapper.RoadNodeMapper;
import com.fsd.dispatch.mapper.RouteAuditMapper;
import com.fsd.dispatch.service.VehicleRouteContextService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class VehicleRouteContextServiceImpl implements VehicleRouteContextService {

    private static final double ROAD_MATCH_THRESHOLD_METERS = 50D;

    private final RouteAuditMapper routeAuditMapper;
    private final RoadNodeMapper roadNodeMapper;
    private final VehiclePositionResolver vehiclePositionResolver;

    public VehicleRouteContextServiceImpl(RouteAuditMapper routeAuditMapper,
                                          RoadNodeMapper roadNodeMapper,
                                          VehiclePositionResolver vehiclePositionResolver) {
        this.routeAuditMapper = routeAuditMapper;
        this.roadNodeMapper = roadNodeMapper;
        this.vehiclePositionResolver = vehiclePositionResolver;
    }

    @Override
    public RouteContext latest(Long vehicleId, Long parkId, String linkMode,
                               BigDecimal longitude, BigDecimal latitude) {
        RouteContext audit = latestAudit(vehicleId);
        String currentRoadNodeCode = currentRoadNode(parkId, linkMode, longitude, latitude);
        return new RouteContext(
                audit == null ? null : audit.routeAuditRouteId(),
                audit == null ? null : audit.routeMapVersion(),
                audit == null ? null : audit.routeDeviationMeters(),
                audit == null ? null : audit.routeExecutedAt(),
                currentRoadNodeCode);
    }

    private RouteContext latestAudit(Long vehicleId) {
        RouteAuditEntity latest = routeAuditMapper.selectOne(new LambdaQueryWrapper<RouteAuditEntity>()
                .eq(RouteAuditEntity::getVehicleId, vehicleId)
                .eq(RouteAuditEntity::getDeleted, 0)
                .orderByDesc(RouteAuditEntity::getExecutedAt)
                .last("LIMIT 1"));
        if (latest == null) {
            return null;
        }
        LocalDateTime executedAt = latest.getExecutedAt() != null
                ? latest.getExecutedAt()
                : latest.getCreatedAt();
        return new RouteContext(
                latest.getRouteId(),
                latest.getMapVersionCode(),
                latest.getDeviationMeters(),
                executedAt,
                null);
    }

    private String currentRoadNode(Long parkId, String linkMode,
                                   BigDecimal longitude, BigDecimal latitude) {
        if (parkId == null) {
            return null;
        }
        Optional<GeoPoint> positionOpt = vehiclePositionResolver.toGeo(linkMode, longitude, latitude);
        if (positionOpt.isEmpty()) {
            return null;
        }
        List<RoadNodeEntity> nodes = roadNodeMapper.selectList(new LambdaQueryWrapper<RoadNodeEntity>()
                .eq(RoadNodeEntity::getParkId, parkId)
                .eq(RoadNodeEntity::getStatus, "ACTIVE")
                .isNotNull(RoadNodeEntity::getCoordLng)
                .isNotNull(RoadNodeEntity::getCoordLat));
        GeoPoint position = positionOpt.get();
        RoadNodeEntity nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (RoadNodeEntity node : nodes) {
            GeoPoint nodePoint = new GeoPoint(node.getCoordLng(), node.getCoordLat());
            double distance = GeoPolygonUtils.haversineMeters(position, nodePoint);
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = node;
            }
        }
        return nearest != null && nearestDistance <= ROAD_MATCH_THRESHOLD_METERS
                ? nearest.getNodeCode()
                : null;
    }
}
