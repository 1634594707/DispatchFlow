package com.fsd.dispatch.geo.local;

import static org.assertj.core.api.Assertions.assertThat;

import com.fsd.dispatch.geo.GeoPolygonUtils;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.spi.DistanceMatrixResult;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class LocalParkDistanceProviderTest {

    private GeoPoint point(String lng, String lat) {
        return new GeoPoint(new BigDecimal(lng), new BigDecimal(lat));
    }

    @Test
    void shouldReportAlwaysAvailable() {
        LocalParkDistanceProvider provider = new LocalParkDistanceProvider();
        assertThat(provider.isAvailable()).isTrue();
        assertThat(provider.providerName()).isEqualTo("local-park");
    }

    @Test
    void shouldAlignHaversineMetersAndMarkNullOriginUnreachable() {
        LocalParkDistanceProvider provider = new LocalParkDistanceProvider();
        GeoPoint a = point("121.06", "31.91");
        GeoPoint b = point("121.07", "31.92");

        List<GeoPoint> origins = new ArrayList<>(List.of(a));
        origins.add(null);
        Optional<DistanceMatrixResult> result = provider.batchDistance(origins, b);

        assertThat(result).isPresent();
        List<Double> meters = result.get().distanceMeters();
        assertThat(meters).hasSize(2);
        assertThat(meters.get(0)).isEqualTo(GeoPolygonUtils.haversineMeters(a, b), org.assertj.core.data.Offset.offset(0.01));
        assertThat(meters.get(1)).isEqualTo(Double.MAX_VALUE);
        assertThat(result.get().providerName()).isEqualTo("local-park");
    }

    @Test
    void shouldReturnEmptyWithoutDestination() {
        LocalParkDistanceProvider provider = new LocalParkDistanceProvider();
        Optional<DistanceMatrixResult> result = provider.batchDistance(List.of(point("121.06", "31.91")), null);
        assertThat(result).isEmpty();
    }
}
