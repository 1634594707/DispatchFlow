package com.fsd.admin.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fsd.admin.vo.RoadRouteHealthResponse;
import com.fsd.admin.vo.RouteProviderHealthVO;
import com.fsd.dispatch.config.GeoDispatchProperties;
import com.fsd.dispatch.geo.spi.CoordinateBasis;
import com.fsd.dispatch.geo.spi.ProviderStatus;
import com.fsd.dispatch.geo.spi.RouteProvider;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 本地路网健康与通用 provider 状态契约测试。
 */
class RoadRouteHealthAdminServiceTest {

    private RouteProvider provider(String name, boolean available, long success, long fallback,
                                   String lastError, CoordinateBasis basis) {
        RouteProvider provider = mock(RouteProvider.class);
        when(provider.providerName()).thenReturn(name);
        when(provider.isAvailable()).thenReturn(available);
        when(provider.status()).thenReturn(new ProviderStatus(name, ProviderStatus.CAPABILITY_ROUTING,
                available, success, fallback, lastError, basis));
        return provider;
    }

    @Test
    void localHealthAndProvidersMirrorStatus() {
        RouteProvider local = provider("localGraph", true, 5L, 1L, null, CoordinateBasis.GCJ02);
        when(local.segmentCount()).thenReturn(18);
        RouteProvider openrouting = provider("openrouting", false, 0L, 0L,
                "placeholder not configured", CoordinateBasis.WGS84);

        RoadRouteHealthAdminService service = new RoadRouteHealthAdminService(
                List.of(local, openrouting), new GeoDispatchProperties());
        RoadRouteHealthResponse response = service.getHealth();

        assertTrue(response.isLocalGraph());
        assertEquals(1L, response.getFallbackCount());
        assertEquals(18, response.getLocalGraphSegments());
        assertTrue(response.getDetail().startsWith("LOCAL_GRAPH_MODE"));

        // ② providers 数组条数等于注入 provider 数，字段与 status() 一一对应
        List<RouteProviderHealthVO> providers = response.getProviders();
        assertEquals(2, providers.size());

        RouteProviderHealthVO localVo = providers.get(0);
        assertEquals("localGraph", localVo.getProviderName());
        assertTrue(localVo.isAvailable());
        assertEquals("ROUTING", localVo.getCapability());
        assertEquals(5L, localVo.getSuccessCount());
        assertEquals(1L, localVo.getFallbackCount());
        assertEquals("GCJ02", localVo.getBasis());

        // ③ 不可用 provider 在数组中 available=false
        RouteProviderHealthVO open = providers.stream()
                .filter(vo -> "openrouting".equals(vo.getProviderName()))
                .findFirst()
                .orElseThrow();
        assertFalse(open.isAvailable());
        assertEquals("ROUTING", open.getCapability());
        assertEquals(0L, open.getSuccessCount());
        assertEquals(0L, open.getFallbackCount());
        assertEquals("placeholder not configured", open.getLastError());
        assertEquals("WGS84", open.getBasis());
    }

    @Test
    void explicitSelectionControlsActiveLocalHealth() {
        RouteProvider local = provider("localGraph", true, 5L, 1L, null, CoordinateBasis.GCJ02);
        GeoDispatchProperties properties = new GeoDispatchProperties();
        properties.setRouteProvider("local-graph");
        RoadRouteHealthAdminService service = new RoadRouteHealthAdminService(List.of(local), properties);

        RoadRouteHealthResponse response = service.getHealth();

        assertTrue(response.isLocalGraph());
        assertTrue(response.getDetail().startsWith("LOCAL_GRAPH_MODE"));
        assertTrue(response.getProviders().get(0).isAvailable());

        properties.setRouteProvider("unknown");
        response = service.getHealth();
        assertFalse(response.isLocalGraph());
        assertTrue(response.getDetail().startsWith("NO_ROUTE_AVAILABLE"));
    }

    @Test
    void emptyProviderListKeepsOldContractDefaults() {
        RoadRouteHealthAdminService service = new RoadRouteHealthAdminService(
                List.of(), new GeoDispatchProperties());
        RoadRouteHealthResponse response = service.getHealth();

        assertFalse(response.isLocalGraph());
        assertEquals(0L, response.getFallbackCount());
        assertEquals(0, response.getLocalGraphSegments());
        assertTrue(response.getProviders().isEmpty());
    }
}
