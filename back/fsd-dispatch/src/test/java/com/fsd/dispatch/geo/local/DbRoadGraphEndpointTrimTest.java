package com.fsd.dispatch.geo.local;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fsd.dispatch.geo.GeoPolygonUtils;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 起终点"开到最近节点再折回"的剪枝。 */
class DbRoadGraphEndpointTrimTest {

    private static GeoPoint g(String lng, String lat) {
        return new GeoPoint(new BigDecimal(lng), new BigDecimal(lat));
    }

    private static double length(List<GeoPoint> line) {
        double t = 0D;
        for (int i = 1; i < line.size(); i++) {
            t += GeoPolygonUtils.haversineMeters(line.get(i - 1), line.get(i));
        }
        return t;
    }

    @Test
    void cutsBacktrackWhenOriginSitsMidEdge() {
        // 车在东西向长边中间（121.0850），最近节点在西端 121.0800；A* 从西端出发再往东开
        List<GeoPoint> line = List.of(
                g("121.085000", "31.960050"),   // origin，路北 ~5 m
                g("121.080000", "31.960000"),   // 最近节点（回头方向）
                g("121.090000", "31.960000"),   // 边另一端
                g("121.090000", "31.965000"),
                g("121.090050", "31.966000"));  // destination
        List<GeoPoint> trimmed = DbRoadGraphRouteService.trimEndpointBacktrack(line);
        assertTrue(length(trimmed) < length(line) - 800D, "应剪掉约 1 km 的折返");
        assertEquals(line.getFirst(), trimmed.getFirst());
        assertEquals(line.getLast(), trimmed.getLast());
    }

    @Test
    void keepsRouteWhenNoBacktrack() {
        List<GeoPoint> line = List.of(
                g("121.080000", "31.960000"),
                g("121.083500", "31.962000"),
                g("121.087000", "31.964000"),
                g("121.090000", "31.965000"));
        assertEquals(line, DbRoadGraphRouteService.trimEndpointBacktrack(line));
    }

    @Test
    void doesNotSnapFarOffRoadOrigin() {
        List<GeoPoint> line = List.of(
                g("121.085000", "31.963000"),   // 离路 ~330 m，超过 150 m 不剪
                g("121.080000", "31.960000"),
                g("121.090000", "31.960000"),
                g("121.090000", "31.965000"));
        assertEquals(line, DbRoadGraphRouteService.trimEndpointBacktrack(line));
    }
}
