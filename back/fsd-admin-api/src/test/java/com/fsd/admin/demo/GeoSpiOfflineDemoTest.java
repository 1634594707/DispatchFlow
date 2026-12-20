package com.fsd.admin.demo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fsd.admin.service.RoadRouteHealthAdminService;
import com.fsd.admin.vo.RoadRouteHealthResponse;
import com.fsd.dispatch.config.AmapProperties;
import com.fsd.dispatch.config.GeoDispatchProperties;
import com.fsd.dispatch.geo.ChainedRoadRouteService;
import com.fsd.dispatch.geo.DistanceProviderChain;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.RoadRouteCollisionValidator;
import com.fsd.dispatch.geo.RoadRouteResult;
import com.fsd.dispatch.geo.RoadRouteSource;
import com.fsd.dispatch.geo.local.LocalParkDistanceProvider;
import com.fsd.dispatch.geo.local.LocalPilotRoadGraphService;
import com.fsd.dispatch.geo.spi.CoordinateBasis;
import com.fsd.dispatch.geo.spi.DispatchDistanceProvider;
import com.fsd.dispatch.geo.spi.ProviderStatus;
import com.fsd.dispatch.geo.spi.RouteProvider;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * 离线无头演示快照：纯测试上下文装配路由链 / 距离链 / 健康映射 / 缓存上限配置，
 * 不启动 Spring Boot，不访问 MySQL / Redis / MQTT，不发起任何外部 HTTP 请求。
 *
 * <p>快照 JSON 写入 {@code scratch/build-logs/geo-spi-demo-snapshot.json}；完整服务启动、
 * 后端控制器鉴权与前端 GUI 页面不属于本测试演示范围。
 */
class GeoSpiOfflineDemoTest {

    private static final Path SNAPSHOT = Paths.get(
            "/home/user/Doubao/chats/38456630089071362/scratch/build-logs/geo-spi-demo-snapshot.json");

    private GeoPoint point(int index) {
        return new GeoPoint(new BigDecimal("121.0" + index), new BigDecimal("31.9" + index));
    }

    private RoadRouteResult routeResult(RoadRouteSource source, int vertices) {
        List<GeoPoint> polyline = new java.util.ArrayList<>();
        for (int i = 0; i < vertices; i++) {
            polyline.add(point(i));
        }
        return new RoadRouteResult(polyline, 120D, source);
    }

    private RouteProvider routeProvider(String name, boolean available, long success, long fallback,
                                        String lastError, CoordinateBasis basis, RoadRouteResult result) {
        RouteProvider provider = mock(RouteProvider.class);
        when(provider.providerName()).thenReturn(name);
        when(provider.isAvailable()).thenReturn(available);
        when(provider.status()).thenReturn(new ProviderStatus(name, ProviderStatus.CAPABILITY_ROUTING,
                available, success, fallback, lastError, basis));
        when(provider.planDrivingRoute(any(GeoPoint.class), any(GeoPoint.class))).thenReturn(result);
        return provider;
    }

    private RoadRouteCollisionValidator passthroughValidator() {
        RoadRouteCollisionValidator validator = mock(RoadRouteCollisionValidator.class);
        when(validator.applyValidation(any(RoadRouteResult.class))).thenAnswer(inv -> inv.getArgument(0));
        return validator;
    }

    private Map<String, Object> statusMap(RouteProvider provider) {
        ProviderStatus status = provider.status();
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("providerName", status.providerName());
        map.put("capability", status.capability());
        map.put("available", status.available());
        map.put("successCount", status.successCount());
        map.put("fallbackCount", status.fallbackCount());
        map.put("lastError", status.lastError());
        map.put("basis", status.basis() == null ? null : status.basis().name());
        return map;
    }

    private Map<String, Object> distanceMap(DispatchDistanceProvider provider) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("providerName", provider.providerName());
        map.put("capability", ProviderStatus.CAPABILITY_DISTANCE);
        map.put("available", provider.isAvailable());
        map.put("successCount", 0L);
        map.put("fallbackCount", 0L);
        map.put("lastError", null);
        map.put("basis", CoordinateBasis.GCJ02.name());
        return map;
    }

    private Map<String, Object> routeScenario(String token, ChainedRoadRouteService chain) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("routeConfigToken", token);
        map.put("chainSize", chain.selectedProviders().size());
        map.put("available", chain.isAvailable());
        map.put("providerNames", chain.selectedProviders().stream()
                .map(RouteProvider::providerName).toList());
        return map;
    }

    private Map<String, Object> distanceScenario(String token, DistanceProviderChain chain) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("distanceConfigToken", token);
        map.put("chainSize", chain.selectedProviders().size());
        map.put("available", chain.anyAvailable());
        map.put("providerNames", chain.selectedProviders().stream()
                .map(DispatchDistanceProvider::providerName).toList());
        return map;
    }

    @Test
    void snapshotAssemblesOfflineSpi() throws Exception {
        // —— 路由 provider：amap 可用、本地图可用、openrouting 不可用占位 ——
        RouteProvider amap = routeProvider("amap", true, 12L, 3L, null,
                CoordinateBasis.GCJ02, routeResult(RoadRouteSource.AMAP, 4));
        RouteProvider localGraph = routeProvider("localGraph", true, 5L, 1L, null,
                CoordinateBasis.GCJ02, routeResult(RoadRouteSource.LOCAL_GRAPH, 3));
        RouteProvider openrouting = routeProvider("openrouting", false, 0L, 0L,
                "placeholder not configured", CoordinateBasis.WGS84,
                routeResult(RoadRouteSource.STRAIGHT_LINE, 0));
        List<RouteProvider> routeProviders = List.of(amap, localGraph, openrouting);

        // —— 距离 provider：不可用高德桩 + 真实本地 haversine（无外部请求） ——
        DispatchDistanceProvider amapDistance = mock(DispatchDistanceProvider.class);
        when(amapDistance.providerName()).thenReturn("amap");
        when(amapDistance.isAvailable()).thenReturn(false);
        when(amapDistance.batchDistance(anyList(), any(GeoPoint.class))).thenReturn(Optional.empty());
        LocalParkDistanceProvider localDistance = new LocalParkDistanceProvider();
        List<DispatchDistanceProvider> distanceProviders = List.of(amapDistance, localDistance);

        // —— auto 场景装配 ——
        GeoDispatchProperties autoProperties = new GeoDispatchProperties();
        RoadRouteCollisionValidator validator = passthroughValidator();
        ChainedRoadRouteService autoRouteChain =
                new ChainedRoadRouteService(routeProviders, validator, autoProperties);
        DistanceProviderChain autoDistanceChain = new DistanceProviderChain(distanceProviders, autoProperties);

        // —— 指定 token 场景：local-graph / local-park；未知 token 空链 ——
        GeoDispatchProperties localOnlyProperties = new GeoDispatchProperties();
        localOnlyProperties.setRouteProvider("local-graph");
        ChainedRoadRouteService localRouteChain =
                new ChainedRoadRouteService(routeProviders, validator, localOnlyProperties);

        GeoDispatchProperties unknownProperties = new GeoDispatchProperties();
        unknownProperties.setRouteProvider("no-such-provider");
        ChainedRoadRouteService emptyRouteChain =
                new ChainedRoadRouteService(routeProviders, validator, unknownProperties);

        GeoDispatchProperties localDistanceProperties = new GeoDispatchProperties();
        localDistanceProperties.setDistanceProvider("local-park");
        DistanceProviderChain localDistanceChain =
                new DistanceProviderChain(distanceProviders, localDistanceProperties);

        // —— 健康服务（真实 admin 服务，桩 provider 列表 + 桩本地图服务） ——
        LocalPilotRoadGraphService localGraphService = mock(LocalPilotRoadGraphService.class);
        when(localGraphService.isAvailable()).thenReturn(true);
        when(localGraphService.segmentCount()).thenReturn(18);
        RoadRouteHealthAdminService healthService =
                new RoadRouteHealthAdminService(routeProviders, localGraphService);
        RoadRouteHealthResponse health = healthService.getHealth();

        // —— 行为断言（与既有单测口径一致） ——
        assertEquals(List.of("amap", "localGraph", "openrouting"),
                autoRouteChain.selectedProviders().stream().map(RouteProvider::providerName).toList());
        assertTrue(autoRouteChain.isAvailable());
        RoadRouteResult planned = autoRouteChain.planDrivingRoute(point(1), point(2));
        assertEquals(RoadRouteSource.AMAP, planned.source());

        assertEquals(1, localRouteChain.selectedProviders().size());
        assertEquals("localGraph", localRouteChain.selectedProviders().get(0).providerName());

        assertTrue(emptyRouteChain.selectedProviders().isEmpty());
        assertFalse(emptyRouteChain.isAvailable());

        assertTrue(autoDistanceChain.anyAvailable());
        assertEquals(1, localDistanceChain.selectedProviders().size());
        assertEquals("local-park", localDistanceChain.selectedProviders().get(0).providerName());

        assertEquals(3, health.getProviders().size());
        assertEquals(12L, health.getAmapSuccessCount());
        assertEquals(3L, health.getFallbackCount());
        assertEquals(18, health.getLocalGraphSegments());
        assertTrue(health.isAmapDriving());
        assertTrue(health.isLocalGraph());
        health.getProviders().stream()
                .filter(vo -> "openrouting".equals(vo.getProviderName()))
                .findFirst()
                .ifPresent(vo -> assertFalse(vo.isAvailable()));

        // —— 快照组装 ——
        ObjectMapper objectMapper = new ObjectMapper();
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("generatedAt", Instant.now().toString());
        snapshot.put("routeConfigToken", "auto");
        snapshot.put("routeChain", autoRouteChain.selectedProviders().stream().map(this::statusMap).toList());
        snapshot.put("distanceProviders", distanceProviders.stream().map(this::distanceMap).toList());
        snapshot.put("healthSnapshot", objectMapper.convertValue(health, Map.class));
        snapshot.put("cacheBound", cacheBoundSnapshot());
        snapshot.put("routeScenarios", List.of(
                routeScenario("auto", autoRouteChain),
                routeScenario("local-graph", localRouteChain),
                routeScenario("no-such-provider", emptyRouteChain)));
        snapshot.put("distanceScenarios", List.of(
                distanceScenario("auto", autoDistanceChain),
                distanceScenario("local-park", localDistanceChain)));

        Files.createDirectories(SNAPSHOT.getParent());
        objectMapper.writerWithDefaultPrettyPrinter().writeValue(SNAPSHOT.toFile(), snapshot);

        System.out.println("=== Geo SPI offline demo snapshot ===");
        System.out.println("route chain(auto): " + autoRouteChain.selectedProviders().stream()
                .map(RouteProvider::providerName).toList() + " available=" + autoRouteChain.isAvailable());
        System.out.println("distance chain(auto): " + autoDistanceChain.selectedProviders().stream()
                .map(DispatchDistanceProvider::providerName).toList() + " available=" + autoDistanceChain.anyAvailable());
        System.out.println("health: amapDriving=" + health.isAmapDriving()
                + " localGraph=" + health.isLocalGraph() + " providers=" + health.getProviders().size());
        System.out.println("cache maxEntries=" + new AmapProperties().getDriving().getCacheMaxEntries());
        System.out.println("snapshot written: " + SNAPSHOT);
    }

    private Map<String, Object> cacheBoundSnapshot() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("maxEntries", new AmapProperties().getDriving().getCacheMaxEntries());
        // currentEntries 为 AmapRoadRouteService 包私有可见，跨模块测试不读取；
        // 超容淘汰行为由 AmapRoadRouteServiceCacheTest 在 dispatch 模块内断言。
        map.put("currentEntries", null);
        map.put("note", "currentEntries 仅在 fsd-dispatch 包内经 cacheSize() 读取；本快照只记录配置上限。");
        return map;
    }
}
