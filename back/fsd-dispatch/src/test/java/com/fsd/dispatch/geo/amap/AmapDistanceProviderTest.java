package com.fsd.dispatch.geo.amap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fsd.dispatch.config.AmapProperties;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.spi.CoordinateBasis;
import com.fsd.dispatch.geo.spi.DistanceMatrixResult;
import com.sun.net.httpserver.HttpServer;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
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

    @Test
    void parsesMatrixFromLocalLoopbackHttpServer() throws Exception {
        String body = "{\"status\":\"1\",\"results\":[{\"distance\":\"1200\"},{\"distance\":\"1800\"}]}";
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/matrix", exchange -> {
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            AmapProperties properties = new AmapProperties();
            properties.setWebServiceKey("test-key");
            properties.getLogistics().setEnabled(true);
            properties.getLogistics().setBaseUrl("http://127.0.0.1:" + port + "/matrix");
            AmapDistanceProvider provider = new AmapDistanceProvider(properties, new ObjectMapper());

            GeoPoint a = new GeoPoint(new BigDecimal("121.06"), new BigDecimal("31.91"));
            GeoPoint b = new GeoPoint(new BigDecimal("121.07"), new BigDecimal("31.92"));
            Optional<DistanceMatrixResult> result = provider.batchDistance(List.of(a, b), b);

            assertThat(result).isPresent();
            assertThat(result.get().distanceMeters()).containsExactly(1200D, 1800D);
            assertThat(result.get().providerName()).isEqualTo("amap");

            Optional<DistanceMatrixResult> sparseResult = provider.batchDistance(Arrays.asList(null, a, null, b), b);
            assertThat(sparseResult).isPresent();
            assertThat(sparseResult.get().distanceMeters())
                    .containsExactly(Double.MAX_VALUE, 1200D, Double.MAX_VALUE, 1800D);

            Optional<DistanceMatrixResult> missingResult = provider.batchDistance(Arrays.asList(null, null), b);
            assertThat(missingResult).isPresent();
            assertThat(missingResult.get().distanceMeters()).containsExactly(Double.MAX_VALUE, Double.MAX_VALUE);
        } finally {
            server.stop(0);
        }
    }
}
