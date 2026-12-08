package com.fsd.dispatch.geo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fsd.dispatch.entity.RoadNodeEntity;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.mapper.RoadNodeMapper;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 节点表短 TTL 缓存：连续吸附只查一次库，invalidate 后重查。 */
class RouteEndpointSnapperCacheTest {

    private static RoadNodeEntity node(String code, String lng, String lat) {
        RoadNodeEntity n = new RoadNodeEntity();
        n.setNodeCode(code);
        n.setCoordLng(new BigDecimal(lng));
        n.setCoordLat(new BigDecimal(lat));
        return n;
    }

    @Test
    void cachesNodesAndInvalidates() {
        RoadNodeMapper mapper = mock(RoadNodeMapper.class);
        when(mapper.selectList(any())).thenReturn(List.of(
                node("N1", "121.080000", "31.960000"),
                node("N2", "121.090000", "31.960000")));
        RouteEndpointSnapper snapper = new RouteEndpointSnapper(mapper);
        GeoPoint p = new GeoPoint(new BigDecimal("121.080100"), new BigDecimal("31.960000"));

        RouteEndpointSnapper.SnapResult r1 = snapper.snapToRoadNode(p, 1L, null, 50D);
        RouteEndpointSnapper.SnapResult r2 = snapper.snapToRoadNode(p, 1L, null, 50D);
        assertEquals("N1", r1.nodeCode());
        assertEquals("N1", r2.nodeCode());
        assertTrue(r1.withinThreshold());
        verify(mapper, times(1)).selectList(any());

        snapper.invalidate(1L);
        snapper.snapToRoadNode(p, 1L, null, 50D);
        verify(mapper, times(2)).selectList(any());
    }
}
