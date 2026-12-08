package com.fsd.dispatch.geo;

import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 沿道路 polyline 按弧长插值移动（GCJ-02）。
 *
 * <p>优化点：
 * <ul>
 *   <li>按固定间距（{@link #SPACING_METERS}）加密，长直路段不再只有两三个点；总点数有上限；</li>
 *   <li>位置/朝向用二分查找定位所在小段，O(log n)；</li>
 *   <li>朝向取「车后 {@link #LOOK_BEHIND_METERS} → 车前 {@link #LOOK_AHEAD_METERS}」的弦方向，
 *       过路口平滑转向，不再因下一个加密点突然跳变；并按纬度做经度缩放，角度为真实方位角。</li>
 * </ul>
 */
public final class RoadRouteFollower {

    static final double SPACING_METERS = 10D;
    static final int MAX_POINTS = 5_000;
    static final double LOOK_AHEAD_METERS = 15D;
    static final double LOOK_BEHIND_METERS = 3D;

    private final List<GeoPoint> points;
    private final double[] cumulativeMeters;
    private final double totalMeters;
    private double traveledMeters;
    private double lastHeading;

    private RoadRouteFollower(List<GeoPoint> points, double[] cumulativeMeters, double totalMeters) {
        this.points = points;
        this.cumulativeMeters = cumulativeMeters;
        this.totalMeters = totalMeters;
    }

    public static RoadRouteFollower fromPolyline(List<GeoPoint> polyline) {
        if (polyline == null || polyline.size() < 2) {
            return new RoadRouteFollower(List.of(), new double[] {0D}, 0D);
        }
        List<GeoPoint> cleaned = dedupe(polyline);
        if (cleaned.size() < 2) {
            return new RoadRouteFollower(List.of(), new double[] {0D}, 0D);
        }
        List<GeoPoint> dense = densify(cleaned);
        double[] cumulative = new double[dense.size()];
        for (int i = 1; i < dense.size(); i++) {
            cumulative[i] = cumulative[i - 1] + haversineMeters(dense.get(i - 1), dense.get(i));
        }
        RoadRouteFollower f = new RoadRouteFollower(List.copyOf(dense), cumulative, cumulative[cumulative.length - 1]);
        f.lastHeading = f.computeHeading(0D);
        return f;
    }

    public boolean isEmpty() {
        return points.size() < 2 || totalMeters <= 0D;
    }

    public List<GeoPoint> polyline() {
        return points;
    }

    public double totalMeters() {
        return totalMeters;
    }

    public double traveledMeters() {
        return traveledMeters;
    }

    public double remainingMeters() {
        return Math.max(0D, totalMeters - traveledMeters);
    }

    public double progressRatio() {
        if (totalMeters <= 0D) {
            return 1D;
        }
        return Math.min(1D, traveledMeters / totalMeters);
    }

    public GeoPoint currentPosition() {
        if (points.isEmpty()) {
            return null;
        }
        return positionAt(traveledMeters);
    }

    /** @return heading degrees (0=north, clockwise) for map marker rotation */
    public double headingDegrees() {
        if (points.size() < 2) {
            return 0D;
        }
        double h = computeHeading(traveledMeters);
        if (Double.isNaN(h)) {
            return lastHeading;
        }
        lastHeading = h;
        return h;
    }

    public void advanceMeters(double deltaMeters) {
        if (!(deltaMeters > 0) || totalMeters <= 0D) {
            return;
        }
        traveledMeters = Math.min(totalMeters, traveledMeters + deltaMeters);
    }

    public boolean isComplete() {
        return totalMeters <= 0D || traveledMeters >= totalMeters - 0.5D;
    }

    public void reset() {
        traveledMeters = 0D;
        lastHeading = points.size() < 2 ? 0D : computeHeading(0D);
    }

    private GeoPoint positionAt(double meters) {
        if (points.size() == 1 || meters <= 0D) {
            return points.getFirst();
        }
        if (meters >= totalMeters) {
            return points.getLast();
        }
        int i = segmentIndex(meters);
        double segStart = cumulativeMeters[i];
        double segLen = cumulativeMeters[i + 1] - segStart;
        double ratio = segLen <= 0D ? 1D : (meters - segStart) / segLen;
        return interpolate(points.get(i), points.get(i + 1), ratio);
    }

    /** 返回 i，使 cumulative[i] <= meters <= cumulative[i+1]。 */
    private int segmentIndex(double meters) {
        int idx = Arrays.binarySearch(cumulativeMeters, meters);
        if (idx < 0) {
            idx = -idx - 2;
        }
        return Math.max(0, Math.min(idx, cumulativeMeters.length - 2));
    }

    private double computeHeading(double meters) {
        double back = Math.max(0D, meters - LOOK_BEHIND_METERS);
        double ahead = Math.min(totalMeters, meters + LOOK_AHEAD_METERS);
        if (ahead - back < 0.5D) {
            back = Math.max(0D, totalMeters - LOOK_AHEAD_METERS);
            ahead = totalMeters;
        }
        GeoPoint from = positionAt(back);
        GeoPoint to = positionAt(ahead);
        double lat = Math.toRadians((from.latitude().doubleValue() + to.latitude().doubleValue()) / 2D);
        double dx = (to.longitude().doubleValue() - from.longitude().doubleValue()) * Math.cos(lat);
        double dy = to.latitude().doubleValue() - from.latitude().doubleValue();
        if (Math.hypot(dx, dy) < 1e-10) {
            return Double.NaN;
        }
        return (Math.toDegrees(Math.atan2(dx, dy)) + 360D) % 360D;
    }

    private static List<GeoPoint> dedupe(List<GeoPoint> source) {
        List<GeoPoint> out = new ArrayList<>(source.size());
        for (GeoPoint p : source) {
            if (p == null || p.longitude() == null || p.latitude() == null) {
                continue;
            }
            if (!out.isEmpty() && haversineMeters(out.getLast(), p) < 0.05D) {
                continue;
            }
            out.add(p);
        }
        return out;
    }

    private static List<GeoPoint> densify(List<GeoPoint> source) {
        double total = 0D;
        for (int i = 1; i < source.size(); i++) {
            total += haversineMeters(source.get(i - 1), source.get(i));
        }
        double spacing = Math.max(SPACING_METERS, total / MAX_POINTS);
        List<GeoPoint> result = new ArrayList<>();
        for (int i = 0; i < source.size() - 1; i++) {
            GeoPoint a = source.get(i);
            GeoPoint b = source.get(i + 1);
            result.add(a);
            int steps = (int) Math.ceil(haversineMeters(a, b) / spacing);
            for (int s = 1; s < steps; s++) {
                result.add(interpolate(a, b, s / (double) steps));
            }
        }
        result.add(source.getLast());
        return result;
    }

    private static GeoPoint interpolate(GeoPoint a, GeoPoint b, double ratio) {
        double t = Math.max(0D, Math.min(1D, ratio));
        double lng = a.longitude().doubleValue() + (b.longitude().doubleValue() - a.longitude().doubleValue()) * t;
        double lat = a.latitude().doubleValue() + (b.latitude().doubleValue() - a.latitude().doubleValue()) * t;
        return new GeoPoint(scale(lng), scale(lat));
    }

    private static double haversineMeters(GeoPoint a, GeoPoint b) {
        double lat1 = Math.toRadians(a.latitude().doubleValue());
        double lat2 = Math.toRadians(b.latitude().doubleValue());
        double dLat = lat2 - lat1;
        double dLng = Math.toRadians(b.longitude().doubleValue() - a.longitude().doubleValue());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * 6_371_000D * Math.asin(Math.sqrt(Math.min(1D, h)));
    }

    private static BigDecimal scale(double value) {
        return BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP);
    }
}
