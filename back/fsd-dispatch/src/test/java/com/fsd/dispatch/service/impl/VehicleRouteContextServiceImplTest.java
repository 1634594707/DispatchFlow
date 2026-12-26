package com.fsd.dispatch.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fsd.common.enums.VehicleLinkMode;
import com.fsd.dispatch.config.ParkPilotProperties;
import com.fsd.dispatch.entity.RoadNodeEntity;
import com.fsd.dispatch.entity.RouteAuditEntity;
import com.fsd.dispatch.geo.ParkGeoTransformService;
import com.fsd.dispatch.geo.VehiclePositionResolver;
import com.fsd.dispatch.mapper.RoadNodeMapper;
import com.fsd.dispatch.mapper.RouteAuditMapper;
import com.fsd.dispatch.service.VehicleRouteContextService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class VehicleRouteContextServiceImplTest {

    private RouteAuditMapper routeAuditMapper;
    private RoadNodeMapper roadNodeMapper;
    private VehicleRouteContextService service;

    @BeforeEach
    void setUp() {
        routeAuditMapper = mock(RouteAuditMapper.class);
        roadNodeMapper = mock(RoadNodeMapper.class);
        service = new VehicleRouteContextServiceImpl(routeAuditMapper, roadNodeMapper,
                new VehiclePositionResolver(new ParkGeoTransformService(new ParkPilotProperties())));
    }

    private RouteAuditEntity audit(String routeId, String mapVersion, double deviation) {
        RouteAuditEntity entity = new RouteAuditEntity();
        entity.setVehicleId(7L);
        entity.setRouteId(routeId);
        entity.setMapVersionCode(mapVersion);
        entity.setDeviationMeters(BigDecimal.valueOf(deviation));
        entity.setExecutedAt(LocalDateTime.of(2026, 8, 24, 9, 0));
        entity.setDeleted(0);
        return entity;
    }

    @Test
    void shouldFillLatestRouteAuditContext() {
        when(routeAuditMapper.selectOne(any())).thenReturn(audit("ROUTE-AB12", "V43", 12.5));
        when(roadNodeMapper.selectList(any())).thenReturn(List.of());

        VehicleRouteContextService.RouteContext context = service.latest(
                7L, 1L, VehicleLinkMode.REAL.name(),
                new BigDecimal("121.100000"), new BigDecimal("31.920000"));

        assertEquals("ROUTE-AB12", context.routeAuditRouteId());
        assertEquals("V43", context.routeMapVersion());
        assertEquals(0, context.routeDeviationMeters().compareTo(BigDecimal.valueOf(12.5)));
        assertEquals(LocalDateTime.of(2026, 8, 24, 9, 0), context.routeExecutedAt());
        assertNull(context.currentRoadNodeCode(), "无道路节点数据时不匹配");
    }

    @Test
    void nearestActiveNodeWithinThresholdShouldBeReportedAsCurrentRoad() {
        when(routeAuditMapper.selectOne(any())).thenReturn(null);

        RoadNodeEntity near = new RoadNodeEntity();
        near.setNodeCode("N-001");
        near.setParkId(1L);
        near.setStatus("ACTIVE");
        near.setCoordLng(new BigDecimal("121.100010"));
        near.setCoordLat(new BigDecimal("31.920008"));
        RoadNodeEntity far = new RoadNodeEntity();
        far.setNodeCode("N-002");
        far.setParkId(1L);
        far.setStatus("ACTIVE");
        far.setCoordLng(new BigDecimal("121.500000"));
        far.setCoordLat(new BigDecimal("32.200000"));
        when(roadNodeMapper.selectList(any())).thenReturn(List.of(near, far));

        VehicleRouteContextService.RouteContext context = service.latest(
                7L, 1L, VehicleLinkMode.REAL.name(),
                new BigDecimal("121.100000"), new BigDecimal("31.920000"));

        assertEquals("N-001", context.currentRoadNodeCode());
        assertNull(context.routeAuditRouteId(), "无审计记录保持为空");
    }

    @Test
    void missingPositionOrParkShouldSkipRoadMatching() {
        when(roadNodeMapper.selectList(any())).thenReturn(List.of());

        VehicleRouteContextService.RouteContext context =
                service.latest(7L, 1L, null, null, null);

        assertNull(context.currentRoadNodeCode());
    }

    @Test
    void simulatedRowPixelPositionShouldBeTransformedBeforeRoadMatching() {
        when(routeAuditMapper.selectOne(any())).thenReturn(null);
        RoadNodeEntity node = new RoadNodeEntity();
        node.setNodeCode("N-SIM");
        node.setParkId(1L);
        node.setStatus("ACTIVE");
        node.setCoordLng(new BigDecimal("121.080354"));
        node.setCoordLat(new BigDecimal("31.961977"));
        when(roadNodeMapper.selectList(any())).thenReturn(List.of(node));

        VehicleRouteContextService.RouteContext context = service.latest(
                7L, 1L, VehicleLinkMode.SIM.name(),
                new BigDecimal("600"), new BigDecimal("400"));

        assertEquals("N-SIM", context.currentRoadNodeCode(),
                "像素转正后才能与节点 GPS 同空间比较");
    }
}
