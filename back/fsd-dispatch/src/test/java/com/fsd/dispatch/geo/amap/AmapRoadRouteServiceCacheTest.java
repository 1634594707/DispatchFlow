package com.fsd.dispatch.geo.amap;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fsd.dispatch.config.AmapProperties;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/**
 * 路线缓存有界化测试：provider 无 Web Key 时走直线兜底，全程不发起 HTTP；
 * 仅验证条目数超上限后被 LRU 淘汰，TTL 与 key 结构保持既有语义。
 */
class AmapRoadRouteServiceCacheTest {

    private GeoPoint point(int index) {
        return new GeoPoint(new BigDecimal("121.0" + index), new BigDecimal("31.9" + index));
    }

    private AmapRoadRouteService service(int maxEntries) {
        AmapProperties properties = new AmapProperties();
        properties.setWebServiceKey(""); // 不可用 ⇒ 直线兜底，不触发外部请求
        properties.getDriving().setCacheMaxEntries(maxEntries);
        return new AmapRoadRouteService(properties, new ObjectMapper());
    }

    @Test
    void evictsLeastRecentlyUsedWhenOverCapacity() {
        AmapRoadRouteService service = service(3);
        for (int i = 0; i < 6; i++) {
            service.planDrivingRoute(point(i), point(i + 1));
        }
        assertThat(service.cacheSize()).isEqualTo(3);
    }

    @Test
    void freshServiceHasEmptyCache() {
        assertThat(service(512).cacheSize()).isZero();
    }
}
