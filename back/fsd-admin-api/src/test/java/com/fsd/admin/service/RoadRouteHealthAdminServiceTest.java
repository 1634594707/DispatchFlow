package com.fsd.admin.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fsd.admin.vo.RoadRouteHealthResponse;
import com.fsd.admin.vo.RouteProviderHealthVO;
import com.fsd.dispatch.geo.local.LocalPilotRoadGraphService;
import com.fsd.dispatch.geo.spi.CoordinateBasis;
import com.fsd.dispatch.geo.spi.ProviderStatus;
import com.fsd.dispatch.geo.spi.RouteProvider;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 健康响应契约测试：旧布尔/计数字段映射保持不变，新增 providers 数组与各 provider 的 status() 一一对应。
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
    void oldFieldsUnchangedAndProvidersMirrorStatus() {
        RouteProvider amap = provider("amap", true, 12L, 3L, null, CoordinateBasis.GCJ02);
        RouteProvider local = provider("localGraph", true, 5L, 1L, null, CoordinateBasis.GCJ02);
        RouteProvider openrouting = provider("openrouting", false, 0L, 0L,
                "placeholder not configured", CoordinateBasis.WGS84);

        LocalPilotRoadGraphService localService = mock(LocalPilotRoadGraphService.class);
        when(localService.isAvailable()).thenReturn(true);
        when(localService.segmentCount()).thenReturn(18);

        RoadRouteHealthAdminService service =
                new RoadRouteHealthAdminService(List.of(amap, local, openrouting), localService);
        RoadRouteHealthResponse response = service.getHealth();

        // ① 旧布尔与计数值与改造前一致
        assertTrue(response.isAmapDriving());
        assertTrue(response.isLocalGraph());
        assertEquals(12L, response.getAmapSuccessCount());
        assertEquals(3L, response.getFallbackCount());
        assertEquals(18, response.getLocalGraphSegments());
        assertEquals("AMAP_OK", response.getDetail());

        // ② providers 数组条数等于注入 provider 数，字段与 status() 一一对应
        List<RouteProviderHealthVO> providers = response.getProviders();
        assertEquals(3, providers.size());

        RouteProviderHealthVO amapVo = providers.get(0);
        assertEquals("amap", amapVo.getProviderName());
        assertTrue(amapVo.isAvailable());
        assertEquals("ROUTING", amapVo.getCapability());
        assertEquals(12L, amapVo.getSuccessCount());
        assertEquals(3L, amapVo.getFallbackCount());
        assertEquals("GCJ02", amapVo.getBasis());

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
    void emptyProviderListKeepsOldContractDefaults() {
        LocalPilotRoadGraphService localService = mock(LocalPilotRoadGraphService.class);
        when(localService.isAvailable()).thenReturn(false);
        when(localService.segmentCount()).thenReturn(0);

        RoadRouteHealthAdminService service =
                new RoadRouteHealthAdminService(List.of(), localService);
        RoadRouteHealthResponse response = service.getHealth();

        assertFalse(response.isAmapDriving());
        assertFalse(response.isLocalGraph());
        assertEquals(0L, response.getAmapSuccessCount());
        assertEquals(0L, response.getFallbackCount());
        assertEquals(0, response.getLocalGraphSegments());
        assertTrue(response.getProviders().isEmpty());
    }
}
