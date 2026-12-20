package com.fsd.dispatch.geo.amap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fsd.dispatch.config.AmapProperties;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.spi.CoordinateBasis;
import com.fsd.dispatch.geo.spi.DistanceMatrixResult;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * 高德距离矩阵适配器测试：只断言可用性与米距矩阵解析，评分混合逻辑见 DispatchGeoDistanceServiceBlendTest。
 */
class AmapDistanceProviderTest {

    @Test
    void shouldReportUnavailableWithoutKey() {
        AmapProperties properties = new AmapProperties();
        properties.getLogistics().setEnabled(true);
        AmapDistanceProvider provider = new AmapDistanceProvider(properties, new ObjectMapper());
        assertFalse(provider.isAvailable());
        assertEquals("amap", provider.providerName());
    }

    @Test
    void shouldReturnAlignedMetersMatrix() {
        AmapProperties properties = new AmapProperties();
        properties.setWebServiceKey("test-key");
        properties.getLogistics().setEnabled(true);
        AmapDistanceProvider provider = new AmapDistanceProvider(properties, new ObjectMapper()) {
            @Override
            Optional<List<Double>> fetchDrivingDistancesMeters(List<GeoPoint> origins, GeoPoint destination) {
                return Optional.of(List.of(2000D, Double.MAX_VALUE));
            }
        };
        GeoPoint a = new GeoPoint(new BigDecimal("121.06"), new BigDecimal("31.91"));
        GeoPoint b = new GeoPoint(new BigDecimal("121.07"), new BigDecimal("31.92"));

        Optional<DistanceMatrixResult> result = provider.batchDistance(List.of(a, b), b);

        assertThat(result).isPresent();
        assertThat(result.get().distanceMeters()).containsExactly(2000D, Double.MAX_VALUE);
        assertThat(result.get().providerName()).isEqualTo("amap");
        assertThat(result.get().basis()).isEqualTo(CoordinateBasis.GCJ02);
    }
}
