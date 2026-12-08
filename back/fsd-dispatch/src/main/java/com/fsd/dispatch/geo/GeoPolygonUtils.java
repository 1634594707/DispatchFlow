package com.fsd.dispatch.geo;

import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import java.math.BigDecimal;
import java.util.List;

public final class GeoPolygonUtils {

    private GeoPolygonUtils() {
    }

    /**
     * Ray-casting algorithm for GCJ-02 polygon containment.
     *
     * @param polygon vertices as [lng, lat]
     */
    public static boolean contains(List<double[]> polygon, BigDecimal longitude, BigDecimal latitude) {
        if (polygon == null || polygon.size() < 3 || longitude == null || latitude == null) {
            return false;
        }
        double x = longitude.doubleValue();
        double y = latitude.doubleValue();
        boolean inside = false;
        for (int i = 0, j = polygon.size() - 1; i < polygon.size(); j = i++) {
            double xi = polygon.get(i)[0];
            double yi = polygon.get(i)[1];
            double xj = polygon.get(j)[0];
            double yj = polygon.get(j)[1];
            boolean intersect = ((yi > y) != (yj > y))
                    && (x < (xj - xi) * (y - yi) / (yj - yi + 0.0d) + xi);
            if (intersect) {
                inside = !inside;
            }
        }
        return inside;
    }

    /**
     * 点到多边形边界（闭合环）的最短距离（米），局部等距投影，按纬度缩放经度。
     *
     * @param polygon vertices as [lng, lat]
     * @return 多边形无效时返回 {@link Double#MAX_VALUE}
     */
    public static double distanceToBoundaryMeters(List<double[]> polygon, BigDecimal longitude, BigDecimal latitude) {
        if (polygon == null || polygon.size() < 2 || longitude == null || latitude == null) {
            return Double.MAX_VALUE;
        }
        double px = longitude.doubleValue();
        double py = latitude.doubleValue();
        double k = Math.cos(Math.toRadians(py));
        double best = Double.MAX_VALUE;
        for (int i = 0, j = polygon.size() - 1; i < polygon.size(); j = i++) {
            double ax = polygon.get(j)[0];
            double ay = polygon.get(j)[1];
            double bx = polygon.get(i)[0];
            double by = polygon.get(i)[1];
            double dx = (bx - ax) * k;
            double dy = by - ay;
            double len2 = dx * dx + dy * dy;
            double t = len2 < 1e-18 ? 0D
                    : Math.max(0D, Math.min(1D, (((px - ax) * k) * dx + (py - ay) * dy) / len2));
            double ex = ((px - ax) * k - t * dx);
            double ey = (py - ay) - t * dy;
            double meters = Math.hypot(ex, ey) * 111_320D;
            if (meters < best) {
                best = meters;
            }
        }
        return best;
    }

    public static boolean segmentIntersectsPolygon(GeoPoint a, GeoPoint b, List<GeoPoint> polygon) {
        if (polygon == null || polygon.size() < 3 || a == null || b == null) {
            return false;
        }
        if (pointInPolygon(a, polygon) || pointInPolygon(b, polygon)) {
            return true;
        }
        for (int i = 0; i < polygon.size(); i++) {
            GeoPoint c = polygon.get(i);
            GeoPoint d = polygon.get((i + 1) % polygon.size());
            if (segmentsIntersect(a, b, c, d)) {
                return true;
            }
        }
        return false;
    }

    public static boolean pointInPolygon(GeoPoint point, List<GeoPoint> polygon) {
        if (point == null || polygon == null || polygon.size() < 3) {
            return false;
        }
        double x = point.longitude().doubleValue();
        double y = point.latitude().doubleValue();
        boolean inside = false;
        for (int i = 0, j = polygon.size() - 1; i < polygon.size(); j = i++) {
            double xi = polygon.get(i).longitude().doubleValue();
            double yi = polygon.get(i).latitude().doubleValue();
            double xj = polygon.get(j).longitude().doubleValue();
            double yj = polygon.get(j).latitude().doubleValue();
            boolean intersect = ((yi > y) != (yj > y))
                    && (x < (xj - xi) * (y - yi) / (yj - yi + 0D) + xi);
            if (intersect) {
                inside = !inside;
            }
        }
        return inside;
    }

    public static boolean segmentsIntersect(GeoPoint a, GeoPoint b, GeoPoint c, GeoPoint d) {
        double ax = a.longitude().doubleValue();
        double ay = a.latitude().doubleValue();
        double bx = b.longitude().doubleValue();
        double by = b.latitude().doubleValue();
        double cx = c.longitude().doubleValue();
        double cy = c.latitude().doubleValue();
        double dx = d.longitude().doubleValue();
        double dy = d.latitude().doubleValue();
        double o1 = orientation(ax, ay, bx, by, cx, cy);
        double o2 = orientation(ax, ay, bx, by, dx, dy);
        double o3 = orientation(cx, cy, dx, dy, ax, ay);
        double o4 = orientation(cx, cy, dx, dy, bx, by);
        if (!sameOrientation(o1, o2) && !sameOrientation(o3, o4)) {
            return true;
        }
        if (isCollinear(o1) && onSegment(ax, ay, bx, by, cx, cy)) {
            return true;
        }
        if (isCollinear(o2) && onSegment(ax, ay, bx, by, dx, dy)) {
            return true;
        }
        if (isCollinear(o3) && onSegment(cx, cy, dx, dy, ax, ay)) {
            return true;
        }
        return isCollinear(o4) && onSegment(cx, cy, dx, dy, bx, by);
    }

    private static boolean sameOrientation(double left, double right) {
        return Math.abs(left - right) < 1e-12;
    }

    private static boolean isCollinear(double value) {
        return Math.abs(value) < 1e-12;
    }

    public static double distancePointToSegmentMeters(GeoPoint point, GeoPoint segStart, GeoPoint segEnd) {
        if (point == null || segStart == null || segEnd == null) {
            return Double.MAX_VALUE;
        }
        double px = point.longitude().doubleValue();
        double py = point.latitude().doubleValue();
        double ax = segStart.longitude().doubleValue();
        double ay = segStart.latitude().doubleValue();
        double bx = segEnd.longitude().doubleValue();
        double by = segEnd.latitude().doubleValue();
        double dx = bx - ax;
        double dy = by - ay;
        if (dx == 0D && dy == 0D) {
            return haversineMeters(point, segStart);
        }
        double t = ((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy);
        t = Math.max(0D, Math.min(1D, t));
        GeoPoint projection = new GeoPoint(
                BigDecimal.valueOf(ax + t * dx),
                BigDecimal.valueOf(ay + t * dy));
        return haversineMeters(point, projection);
    }

    public static double haversineMeters(GeoPoint a, GeoPoint b) {
        double lat1 = Math.toRadians(a.latitude().doubleValue());
        double lat2 = Math.toRadians(b.latitude().doubleValue());
        double dLat = lat2 - lat1;
        double dLng = Math.toRadians(b.longitude().doubleValue() - a.longitude().doubleValue());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * 6_371_000D * Math.asin(Math.sqrt(h));
    }

    private static double orientation(double ax, double ay, double bx, double by, double cx, double cy) {
        double value = (by - ay) * (cx - bx) - (bx - ax) * (cy - by);
        if (Math.abs(value) < 1e-12) {
            return 0;
        }
        return value > 0 ? 1 : 2;
    }

    /**
     * V43 / P0-4.2：将 Polygon 向外膨胀指定距离（米）。
     *
     * <p>采用「质心外推」算法：先计算多边形质心，再将每个顶点沿「质心→顶点」方向
     * 移动 expansionMeters 距离。米转换为经纬度增量时使用近似公式：
     * <ul>
     *   <li>纬度增量 = expansionMeters / 111320</li>
     *   <li>经度增量 = expansionMeters / (111320 * cos(质心纬度))</li>
     * </ul>
     * 该算法对凸多边形效果好；对凹多边形可能产生自相交，但用于碰撞检查时偏保守（宁可误判也不漏判）。
     *
     * @param polygon 原始多边形顶点（GCJ-02）
     * @param expansionMeters 膨胀距离（米），必须 &gt;= 0
     * @return 膨胀后的多边形顶点；若原始多边形顶点数 &lt; 3 或膨胀距离 &lt;= 0，返回原多边形副本
     */
    public static List<GeoPoint> expandPolygon(List<GeoPoint> polygon, double expansionMeters) {
        if (polygon == null || polygon.size() < 3 || expansionMeters <= 0D) {
            return polygon == null ? List.of() : new java.util.ArrayList<>(polygon);
        }
        // 计算质心
        double centroidLng = 0D;
        double centroidLat = 0D;
        for (GeoPoint point : polygon) {
            centroidLng += point.longitude().doubleValue();
            centroidLat += point.latitude().doubleValue();
        }
        centroidLng /= polygon.size();
        centroidLat /= polygon.size();

        // 米转经纬度增量
        double latDelta = expansionMeters / 111_320D;
        double cosLat = Math.cos(Math.toRadians(centroidLat));
        double lngDelta = cosLat > 1e-6 ? expansionMeters / (111_320D * cosLat) : latDelta;

        // 质心外推
        java.util.List<GeoPoint> expanded = new java.util.ArrayList<>(polygon.size());
        for (GeoPoint point : polygon) {
            double dx = point.longitude().doubleValue() - centroidLng;
            double dy = point.latitude().doubleValue() - centroidLat;
            double len = Math.hypot(dx, dy);
            if (len < 1e-9) {
                // 顶点与质心重合，沿正北方向膨胀
                expanded.add(new GeoPoint(
                        java.math.BigDecimal.valueOf(centroidLng).setScale(6, java.math.RoundingMode.HALF_UP),
                        java.math.BigDecimal.valueOf(centroidLat + latDelta).setScale(6, java.math.RoundingMode.HALF_UP)));
                continue;
            }
            // 沿「质心→顶点」方向移动 expansionMeters
            double ratioLng = (dx / len) * lngDelta;
            double ratioLat = (dy / len) * latDelta;
            expanded.add(new GeoPoint(
                    java.math.BigDecimal.valueOf(point.longitude().doubleValue() + ratioLng).setScale(6, java.math.RoundingMode.HALF_UP),
                    java.math.BigDecimal.valueOf(point.latitude().doubleValue() + ratioLat).setScale(6, java.math.RoundingMode.HALF_UP)));
        }
        return expanded;
    }

    private static boolean onSegment(double ax, double ay, double bx, double by, double cx, double cy) {
        return cx <= Math.max(ax, bx) + 1e-12
                && cx + 1e-12 >= Math.min(ax, bx)
                && cy <= Math.max(ay, by) + 1e-12
                && cy + 1e-12 >= Math.min(ay, by);
    }
}
