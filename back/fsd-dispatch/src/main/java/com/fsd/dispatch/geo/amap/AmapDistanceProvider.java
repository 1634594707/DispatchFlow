package com.fsd.dispatch.geo.amap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fsd.dispatch.config.AmapProperties;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.spi.CoordinateBasis;
import com.fsd.dispatch.geo.spi.DispatchDistanceProvider;
import com.fsd.dispatch.geo.spi.DistanceMatrixResult;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

/**
 * 高德物流距离矩阵适配器（SPI {@link DispatchDistanceProvider} 的外部实现）。
 *
 * <p>职责仅限：HTTP 请求、响应 JSON 解析、返回米制距离。
 * 评分权重混合与米→园区像素换算属于领域逻辑，不在本类内实现。
 *
 * <p>距离链中排在本地 haversine 之前（{@code @Order(10)}）；是否参与由
 * {@code fsd.geo.dispatch.distance-provider} 配置决定，不再使用 {@code @Primary} 单选。
 */
@Service
@Order(10)
public class AmapDistanceProvider implements DispatchDistanceProvider {

    private static final Logger log = LoggerFactory.getLogger(AmapDistanceProvider.class);

    private final AmapProperties amapProperties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public AmapDistanceProvider(AmapProperties amapProperties, ObjectMapper objectMapper) {
        this.amapProperties = amapProperties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(Math.max(500, amapProperties.getLogistics().getTimeoutMs())))
                .build();
    }

    @Override
    public String providerName() {
        return "amap";
    }

    @Override
    public boolean isAvailable() {
        AmapProperties.LogisticsConfig cfg = amapProperties.getLogistics();
        return cfg.isEnabled()
                && amapProperties.getWebServiceKey() != null
                && !amapProperties.getWebServiceKey().isBlank();
    }

    @Override
    public Optional<DistanceMatrixResult> batchDistance(List<GeoPoint> origins, GeoPoint destination) {
        Optional<List<Double>> meters = fetchDrivingDistancesMeters(origins, destination);
        return meters.map(values -> new DistanceMatrixResult(values, providerName(), CoordinateBasis.GCJ02));
    }

    /**
     * @param origins     车辆 GCJ-02 坐标（与结果索引对齐）
     * @param destination 取货点 GCJ-02
     * @return 各起点到终点的驾车距离（米）；API 失败时返回 empty
     */
    Optional<List<Double>> fetchDrivingDistancesMeters(List<GeoPoint> origins, GeoPoint destination) {
        if (!isAvailable() || origins == null || origins.isEmpty() || destination == null) {
            return Optional.empty();
        }
        List<GeoPoint> validOrigins = new ArrayList<>();
        List<Integer> validIndexes = new ArrayList<>();
        for (int i = 0; i < origins.size(); i++) {
            GeoPoint origin = origins.get(i);
            if (origin != null && origin.longitude() != null && origin.latitude() != null) {
                validOrigins.add(origin);
                validIndexes.add(i);
            }
        }
        if (validOrigins.isEmpty()) {
            return Optional.of(origins.stream().map(origin -> Double.MAX_VALUE).toList());
        }
        Optional<List<Double>> validDistances = fetchValidDrivingDistancesMeters(validOrigins, destination);
        if (validDistances.isEmpty() || validOrigins.size() == origins.size()) {
            return validDistances;
        }
        List<Double> distances = new ArrayList<>(origins.size());
        for (int i = 0; i < origins.size(); i++) {
            distances.add(Double.MAX_VALUE);
        }
        List<Double> values = validDistances.get();
        for (int i = 0; i < validIndexes.size() && i < values.size(); i++) {
            distances.set(validIndexes.get(i), values.get(i));
        }
        return Optional.of(distances);
    }

    private Optional<List<Double>> fetchValidDrivingDistancesMeters(List<GeoPoint> origins, GeoPoint destination) {
        try {
            String originsParam = joinOrigins(origins);
            String destParam = formatCoord(destination);
            String url = amapProperties.getLogistics().getBaseUrl()
                    + "?key=" + urlEncode(amapProperties.getWebServiceKey())
                    + "&origins=" + urlEncode(originsParam)
                    + "&destination=" + urlEncode(destParam)
                    + "&type=1";
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofMillis(amapProperties.getLogistics().getTimeoutMs()))
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                log.warn("Amap distance matrix HTTP {}: {}", response.statusCode(), truncate(response.body()));
                return Optional.empty();
            }
            return parseDistances(response.body(), origins.size());
        } catch (IOException | InterruptedException ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("Amap distance matrix call failed: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private Optional<List<Double>> parseDistances(String body, int expectedSize) throws IOException {
        JsonNode root = objectMapper.readTree(body);
        if (!"1".equals(root.path("status").asText())) {
            log.warn("Amap distance matrix status={} info={}", root.path("status").asText(), root.path("info").asText());
            return Optional.empty();
        }
        JsonNode results = root.path("results");
        if (!results.isArray()) {
            return Optional.empty();
        }
        List<Double> distances = new ArrayList<>(expectedSize);
        for (JsonNode item : results) {
            String distanceText = item.path("distance").asText("-1");
            try {
                distances.add(Double.parseDouble(distanceText));
            } catch (NumberFormatException ex) {
                distances.add(Double.MAX_VALUE);
            }
        }
        while (distances.size() < expectedSize) {
            distances.add(Double.MAX_VALUE);
        }
        return Optional.of(distances);
    }

    private static String joinOrigins(List<GeoPoint> origins) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < origins.size(); i++) {
            if (i > 0) {
                sb.append('|');
            }
            sb.append(formatCoord(origins.get(i)));
        }
        return sb.toString();
    }

    private static String formatCoord(GeoPoint point) {
        return point.longitude().toPlainString() + ',' + point.latitude().toPlainString();
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String truncate(String value) {
        if (value == null) {
            return "";
        }
        return value.length() > 200 ? value.substring(0, 200) + "..." : value;
    }
}
