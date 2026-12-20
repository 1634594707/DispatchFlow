package com.fsd.dispatch.geo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fsd.dispatch.config.GeoDispatchProperties;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.spi.RouteProvider;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 路线链配置选择与降级测试：auto 顺序、指定 provider 过滤、异常兜底、未知 token 空链。
 */
class RouteProviderChainTest {

    private GeoPoint point(int index) {
        return new GeoPoint(new BigDecimal("121.0" + index), new BigDecimal("31.9" + index));
    }

    private RoadRouteResult amapResult() {
        return new RoadRouteResult(List.of(point(1), point(2), point(3), point(4)), 200D, RoadRouteSource.AMAP);
    }

    private RoadRouteResult localResult() {
        return new RoadRouteResult(List.of(point(1), point(2), point(3)), 120D, RoadRouteSource.LOCAL_GRAPH);
    }

    private RoadRouteCollisionValidator passthroughValidator() {
        RoadRouteCollisionValidator validator = mock(RoadRouteCollisionValidator.class);
        when(validator.applyValidation(any(RoadRouteResult.class))).thenAnswer(inv -> inv.getArgument(0));
        return validator;
    }

    private RouteProvider mockProvider(String name, boolean available, RoadRouteResult result) {
        RouteProvider provider = mock(RouteProvider.class);
        when(provider.providerName()).thenReturn(name);
        when(provider.isAvailable()).thenReturn(available);
        when(provider.planDrivingRoute(any(GeoPoint.class), any(GeoPoint.class))).thenReturn(result);
        return provider;
    }

    private ChainedRoadRouteService chain(List<RouteProvider> providers, String routeToken) {
        GeoDispatchProperties properties = new GeoDispatchProperties();
        properties.setRouteProvider(routeToken);
        return new ChainedRoadRouteService(providers, passthroughValidator(), properties);
    }

    @Test
    void autoUsesFirstAvailableProviderAndSkipsSecond() {
        RouteProvider amap = mockProvider("amap", true, amapResult());
        RouteProvider local = mockProvider("localGraph", true, localResult());

        ChainedRoadRouteService chain = chain(List.of(amap, local), "auto");
        RoadRouteResult out = chain.planDrivingRoute(point(1), point(2));

        assertThat(out.source()).isEqualTo(RoadRouteSource.AMAP);
        verify(local, never()).planDrivingRoute(any(GeoPoint.class), any(GeoPoint.class));
    }

    @Test
    void configuredAmapOnlySkipsLocalGraph() {
        RouteProvider amap = mockProvider("amap", true, amapResult());
        RouteProvider local = mockProvider("localGraph", true, localResult());

        ChainedRoadRouteService chain = chain(List.of(amap, local), "amap");
        RoadRouteResult out = chain.planDrivingRoute(point(1), point(2));

        assertThat(out.source()).isEqualTo(RoadRouteSource.AMAP);
        verify(local, never()).planDrivingRoute(any(GeoPoint.class), any(GeoPoint.class));
        assertThat(chain.selectedProviders()).hasSize(1);
    }

    @Test
    void configuredLocalGraphOnlySkipsAmap() {
        RouteProvider amap = mockProvider("amap", true, amapResult());
        RouteProvider local = mockProvider("localGraph", true, localResult());

        ChainedRoadRouteService chain = chain(List.of(amap, local), "local-graph");
        RoadRouteResult out = chain.planDrivingRoute(point(1), point(2));

        assertThat(out.source()).isEqualTo(RoadRouteSource.LOCAL_GRAPH);
        verify(amap, never()).planDrivingRoute(any(GeoPoint.class), any(GeoPoint.class));
        assertThat(chain.selectedProviders()).hasSize(1);
    }

    @Test
    void fallsBackToNextProviderWhenOneThrows() {
        RouteProvider amap = mock(RouteProvider.class);
        when(amap.providerName()).thenReturn("amap");
        when(amap.isAvailable()).thenReturn(true);
        when(amap.planDrivingRoute(any(GeoPoint.class), any(GeoPoint.class)))
                .thenThrow(new RuntimeException("boom"));
        RouteProvider local = mockProvider("localGraph", true, localResult());

        ChainedRoadRouteService chain = chain(List.of(amap, local), "auto");
        RoadRouteResult out = chain.planDrivingRoute(point(1), point(2));

        assertThat(out.source()).isEqualTo(RoadRouteSource.LOCAL_GRAPH);
        verify(local).planDrivingRoute(any(GeoPoint.class), any(GeoPoint.class));
    }

    @Test
    void unknownTokenLeavesChainEmptyAndReturnsStraightLine() {
        RouteProvider amap = mockProvider("amap", true, amapResult());

        ChainedRoadRouteService chain = chain(List.of(amap), "no-such-provider");

        assertThat(chain.selectedProviders()).isEmpty();
        assertThat(chain.isAvailable()).isFalse();
        RoadRouteResult out = chain.planDrivingRoute(point(1), point(2));
        assertThat(out.source()).isEqualTo(RoadRouteSource.STRAIGHT_LINE);
        assertThat(out.polyline()).isEmpty();
        verify(amap, never()).planDrivingRoute(any(GeoPoint.class), any(GeoPoint.class));
    }

    @Test
    void normalizesHyphenAndCamelCaseNames() {
        assertThat(ChainedRoadRouteService.matchesRouteProvider("local-graph", "localGraph")).isTrue();
        assertThat(ChainedRoadRouteService.matchesRouteProvider("amap", "amap")).isTrue();
        assertThat(ChainedRoadRouteService.matchesRouteProvider("openrouting", "openrouting")).isTrue();
        assertThat(ChainedRoadRouteService.matchesRouteProvider("local-park", "localGraph")).isFalse();
    }
}
