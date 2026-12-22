package com.fsd.dispatch.geo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fsd.dispatch.config.GeoDispatchProperties;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.spi.CoordinateBasis;
import com.fsd.dispatch.geo.spi.DispatchDistanceProvider;
import com.fsd.dispatch.geo.spi.DistanceMatrixResult;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.vehicle.entity.VehicleEntity;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * 领域距离混合测试：provider 只返回米距，权重混合与米→px 换算在领域服务内完成。
 */
class DispatchGeoDistanceServiceBlendTest {

    private GeoPoint dest() {
        return new GeoPoint(new BigDecimal("121.07"), new BigDecimal("31.92"));
    }

    private DispatchGeoDistanceService serviceWith(DispatchDistanceProvider provider, double blendWeight) {
        GeoDispatchProperties properties = new GeoDispatchProperties();
        properties.setBlendWeight(blendWeight);
        DistanceProviderChain chain = new DistanceProviderChain(List.of(provider), properties);
        return new DispatchGeoDistanceService(null, null, chain, properties, null, null, null) {
            @Override
            public Optional<GeoPoint> resolveStationGeo(ParkStationResponse station) {
                return Optional.of(dest());
            }

            @Override
            public Optional<GeoPoint> resolveVehicleGeo(VehicleEntity vehicle) {
                return Optional.of(dest());
            }
        };
    }

    @Test
    void shouldBlendParkPxWithGeoMeters() {
        DispatchDistanceProvider provider = mock(DispatchDistanceProvider.class);
        when(provider.providerName()).thenReturn("local-park");
        when(provider.isAvailable()).thenReturn(true);
        when(provider.batchDistance(anyList(), any(GeoPoint.class))).thenReturn(Optional.of(
                new DistanceMatrixResult(List.of(2000D), "local-park", CoordinateBasis.GCJ02)));

        DispatchGeoDistanceService service = serviceWith(provider, 0.5);
        List<Double> blended = service.applyGeoBlend(
                List.of(new VehicleEntity()), mock(ParkStationResponse.class), List.of(100D));

        // geoPx = 2000m / 2.0 = 1000px；blended = 100*0.5 + 1000*0.5 = 550
        assertThat(blended.get(0)).isEqualTo(550D, org.assertj.core.data.Offset.offset(0.01));
    }

    @Test
    void shouldKeepParkPxWhenProviderUnavailable() {
        DispatchDistanceProvider provider = mock(DispatchDistanceProvider.class);
        when(provider.providerName()).thenReturn("local-park");
        when(provider.isAvailable()).thenReturn(false);

        DispatchGeoDistanceService service = serviceWith(provider, 0.5);
        List<Double> blended = service.applyGeoBlend(
                List.of(new VehicleEntity()), mock(ParkStationResponse.class), List.of(100D));

        assertThat(blended.get(0)).isEqualTo(100D);
    }

    @Test
    void shouldKeepZeroMeterDistanceAsZero() {
        DispatchDistanceProvider provider = mock(DispatchDistanceProvider.class);
        when(provider.providerName()).thenReturn("local-park");
        when(provider.isAvailable()).thenReturn(true);
        when(provider.batchDistance(anyList(), any(GeoPoint.class))).thenReturn(Optional.of(
                new DistanceMatrixResult(List.of(0D), "local-park", CoordinateBasis.GCJ02)));

        DispatchGeoDistanceService service = serviceWith(provider, 1D);
        List<Double> blended = service.applyGeoBlend(
                List.of(new VehicleEntity()), mock(ParkStationResponse.class), List.of(100D));

        assertThat(blended.get(0)).isZero();
    }
}
