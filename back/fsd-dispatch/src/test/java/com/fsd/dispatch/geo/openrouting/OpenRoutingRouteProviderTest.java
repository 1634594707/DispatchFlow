package com.fsd.dispatch.geo.openrouting;

import static org.assertj.core.api.Assertions.assertThat;

import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.RoadRouteResult;
import com.fsd.dispatch.geo.RoadRouteSource;
import com.fsd.dispatch.geo.spi.CoordinateBasis;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/**
 * 开源路由占位 provider 测试：不可用、空折线兜底、不持有任何网络客户端或 URL 字段。
 */
class OpenRoutingRouteProviderTest {

    @Test
    void placeholderIsUnavailableAndReturnsEmptyStraightLine() {
        OpenRoutingRouteProvider provider = new OpenRoutingRouteProvider();

        assertThat(provider.providerName()).isEqualTo("openrouting");
        assertThat(provider.isAvailable()).isFalse();
        assertThat(provider.status().available()).isFalse();
        assertThat(provider.status().basis()).isEqualTo(CoordinateBasis.WGS84);
        assertThat(provider.status().successCount()).isZero();
        assertThat(provider.status().fallbackCount()).isZero();

        GeoPoint point = new GeoPoint(new BigDecimal("121.06"), new BigDecimal("31.91"));
        RoadRouteResult result = provider.planDrivingRoute(point, point);
        assertThat(result.source()).isEqualTo(RoadRouteSource.STRAIGHT_LINE);
        assertThat(result.polyline()).isEmpty();
    }

    @Test
    void holdsNoNetworkClientOrUrlField() {
        for (Field field : OpenRoutingRouteProvider.class.getDeclaredFields()) {
            String typeName = field.getType().getName();
            assertThat(typeName).doesNotContain("HttpClient");
            assertThat(typeName).doesNotContain("URL");
        }
    }
}
