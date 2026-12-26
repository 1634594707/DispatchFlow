package com.fsd.dispatch.geo.local;

import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.config.ParkPilotProperties;
import com.fsd.dispatch.geo.ParkGeoTransformService;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.RoadRouteResult;
import com.fsd.dispatch.geo.RoadRouteSource;
import com.fsd.dispatch.road.ParkRoadGraph;
import com.fsd.dispatch.service.ParkRoutePlannerService;
import com.fsd.dispatch.vo.ParkPointResponse;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * W2-e：把"画线/仿真用的路线"接到**现役 DB 路网**上。
 *
 * <p>为什么需要这一层（§13.89）：{@link LocalPilotRoadGraphService} 通过本服务接入现役路网，
 * 但它读的是 {@code data/pilot_osm_geo.json} 那 30 条折线 —— 实测 bbox 只有 3.195 km²，
 * 而服务范围是它的好几倍。结果就是范围外绝大多数位置拿到的是**空折线的 STRAIGHT_LINE**，
 * 地图上看是"没有线"，画出来是"穿楼直线"。而 446 节点那张真图（边折线已由 §13.90 带进
 * {@link com.fsd.dispatch.road.ParkRoadGraph}）从来没有被这条路径用过。
 *
 * <p>刻意只做"翻译"，不复制判据：可达性与寻路全部交给 {@link ParkRoutePlannerService}，
 * 与派单/受理用的是**同一个 A*、同一张图** ⇒ 不会出现"画出来能走、派单说不可达"这种两套尺子对不上。
 *
 * <p>拿不到结果时一律返回 {@code null}（而不是给一条直线）：调用方要能区分
 * "这条路我算不出来" 与 "这条路是直线"。§7 明令不许静默兜底成穿墙直线。
 */
@Service
public class DbRoadGraphRouteService {

    private static final Logger log = LoggerFactory.getLogger(DbRoadGraphRouteService.class);

    private final ParkRoutePlannerService routePlannerService;
    private final ParkGeoTransformService transformService;
    private final ParkPilotProperties properties;

    public DbRoadGraphRouteService(ParkRoutePlannerService routePlannerService,
                                   ParkGeoTransformService transformService,
                                   ParkPilotProperties properties) {
        this.routePlannerService = routePlannerService;
        this.transformService = transformService;
        this.properties = properties;
    }

    /**
     * @return 沿真实道路几何的路线；图不可用 / 两端落不进示意坐标 / 图上不连通时返回 {@code null}
     */
    public RoadRouteResult plan(GeoPoint origin, GeoPoint destination) {
        return plan(origin, destination, null);
    }

    public RoadRouteResult plan(GeoPoint origin, GeoPoint destination, Predicate<List<GeoPoint>> blockedEdge) {
        if (origin == null || destination == null
                || origin.longitude() == null || origin.latitude() == null
                || destination.longitude() == null || destination.latitude() == null) {
            return miss("ENDPOINT_NO_GPS", origin, destination);
        }
        Long parkId = properties.getGeo().getRoutePlanParkId();
        if (parkId == null) {
            return miss("PARK_ID_UNSET", origin, destination);
        }
        Optional<ParkGeoTransformService.ParkPoint> start =
                transformService.fromGcj02(origin.longitude(), origin.latitude());
        Optional<ParkGeoTransformService.ParkPoint> end =
                transformService.fromGcj02(destination.longitude(), destination.latitude());
        if (start.isEmpty() || end.isEmpty()) {
            return miss("GCJ_TO_SCHEMATIC_EMPTY", origin, destination);
        }
        List<ParkPointResponse> route;
        try {
            route = buildRoute(parkId, start.get(), end.get(), blockedEdge);
        } catch (BusinessException ex) {
            if ("PARK_ROUTE_NOT_FOUND".equals(ex.getCode()) || "PARK_ROAD_NETWORK_EMPTY".equals(ex.getCode())) {
                return miss("NOT_REACHABLE", origin, destination);
            }
            throw ex;
        }
        List<GeoPoint> line = new ArrayList<>();
        line.add(origin);
        int intermediate = 0;
        for (ParkPointResponse point : route) {
            if (point == null || point.getLongitude() == null || point.getLatitude() == null) {
                continue;   // START/END 不带 GPS，由上面/下面的 origin/destination 顶上
            }
            if ("START".equals(point.getCode()) || "END".equals(point.getCode())) {
                continue;
            }
            GeoPoint next = new GeoPoint(point.getLongitude(), point.getLatitude());
            if (isSameAsLast(line, next)) {
                continue;   // 相邻重复点会让折线长度与跟随器白算一帧
            }
            line.add(next);
            intermediate++;
        }
        if (!isSameAsLast(line, destination)) {
            line.add(destination);
        }
        if (intermediate == 0) {
            // 只剩两端 = 一条直线。这正是 §7 禁止的那种"静默兜底"，宁可交回调用方。
            return miss("NO_INTERMEDIATE_VERTEX", origin, destination);
        }
        List<GeoPoint> trimmed = trimEndpointBacktrack(line);
        return new RoadRouteResult(trimmed, pathMeters(trimmed), RoadRouteSource.LOCAL_GRAPH);
    }

    /** 起终点投影离路的最大距离（米）；超过就不剪，保持原折线。 */
    static final double MAX_PROJECTION_METERS = 150D;

    /**
     * 剪掉起终点的"先开到最近节点再折回"：A* 从最近<b>节点</b>出发，车若停在长边中间，
     * 折线会是 origin→远端节点→沿同一条边开回来。把 origin 投影到前半段折线上，
     * 若某段的投影比原接驳线更近，就从投影点接入、丢掉之前的顶点；终点对称处理。
     * 只改画线/仿真用的几何，不改可达性判据（仍由 isReachable 判，与派单同尺）。
     */
    static List<GeoPoint> trimEndpointBacktrack(List<GeoPoint> line) {
        if (line == null || line.size() < 4) {
            return line;
        }
        List<GeoPoint> head = trimHead(line);
        List<GeoPoint> reversed = new ArrayList<>(head);
        java.util.Collections.reverse(reversed);
        List<GeoPoint> tail = trimHead(reversed);
        java.util.Collections.reverse(tail);
        return tail.size() >= 3 ? tail : line;
    }

    private static List<GeoPoint> trimHead(List<GeoPoint> line) {
        if (line.size() < 4) {
            return line;
        }
        GeoPoint origin = line.get(0);
        double bestDist = com.fsd.dispatch.geo.GeoPolygonUtils.haversineMeters(origin, line.get(1));
        int limit = Math.max(2, line.size() / 2);
        int bestSeg = -1;
        GeoPoint bestPoint = null;
        for (int i = 1; i < limit && i + 1 < line.size(); i++) {
            GeoPoint p = project(origin, line.get(i), line.get(i + 1));
            double d = com.fsd.dispatch.geo.GeoPolygonUtils.haversineMeters(origin, p);
            if (d + 0.5D < bestDist && d <= MAX_PROJECTION_METERS) {
                bestDist = d;
                bestSeg = i;
                bestPoint = p;
            }
        }
        if (bestSeg < 0) {
            return line;
        }
        List<GeoPoint> out = new ArrayList<>();
        out.add(origin);
        if (!isSameAsLast(out, bestPoint)) {
            out.add(bestPoint);
        }
        for (GeoPoint p : line.subList(bestSeg + 1, line.size())) {
            if (!isSameAsLast(out, p)) {
                out.add(p);
            }
        }
        return out;
    }

    /** 局部等距投影（按纬度缩放经度），把 p 投到线段 ab 上并夹在端点之间。 */
    static GeoPoint project(GeoPoint p, GeoPoint a, GeoPoint b) {
        double k = Math.cos(Math.toRadians(a.latitude().doubleValue()));
        double ax = a.longitude().doubleValue() * k;
        double ay = a.latitude().doubleValue();
        double bx = b.longitude().doubleValue() * k;
        double by = b.latitude().doubleValue();
        double px = p.longitude().doubleValue() * k;
        double py = p.latitude().doubleValue();
        double dx = bx - ax;
        double dy = by - ay;
        double len2 = dx * dx + dy * dy;
        double t = len2 < 1e-18 ? 0D : Math.max(0D, Math.min(1D, ((px - ax) * dx + (py - ay) * dy) / len2));
        return new GeoPoint(
                BigDecimal.valueOf((ax + t * dx) / k).setScale(6, java.math.RoundingMode.HALF_UP),
                BigDecimal.valueOf(ay + t * dy).setScale(6, java.math.RoundingMode.HALF_UP));
    }

    private List<ParkPointResponse> buildRoute(Long parkId, ParkGeoTransformService.ParkPoint start,
                                                ParkGeoTransformService.ParkPoint end,
                                                Predicate<List<GeoPoint>> blockedEdge) {
        if (blockedEdge == null) {
            if (!routePlannerService.isReachable(parkId, start.x(), start.y(), end.x(), end.y())) {
                throw new BusinessException("PARK_ROUTE_NOT_FOUND", "Park route not found");
            }
            return routePlannerService.buildRoute(parkId, start.x(), start.y(), end.x(), end.y());
        }
        ParkRoadGraph graph = routePlannerService.loadGraph(parkId);
        if (graph == null || graph.isEmpty()) {
            return List.of();
        }
        Map<String, Double> penalties = new HashMap<>();
        graph.adjacency().forEach((from, destinations) -> destinations.forEach(to -> {
            List<GeoPoint> line = roadGeometry(graph, from, to);
            if (line.isEmpty() || blockedEdge.test(line)) {
                penalties.put(ParkRoadGraph.edgeKey(from, to), Double.POSITIVE_INFINITY);
            }
        }));
        List<String> nodes = routePlannerService.shortestNodePathWithPenalties(graph,
                start.x(), start.y(), end.x(), end.y(), penalties);
        return routePlannerService.buildRouteFromNodePath(graph, start.x(), start.y(), end.x(), end.y(), nodes);
    }

    /**
     * 交回调用方前先点名是哪一道闸拦的。
     *
     * <p>这里原来是**五条 null 出口全静音**，于是"live 上拿不到实路折线"这件事在日志里不存在，
     * 只能靠读代码列四个候选猜（§13.98 就是那么卡的）。INFO 而不是 DEBUG：默认日志级别下要看得见。
     */
    private RoadRouteResult miss(String reason, GeoPoint origin, GeoPoint destination) {
        log.info("DB road graph declined route: reason={} {} -> {}", reason, origin, destination);
        return null;
    }

    private static boolean isSameAsLast(List<GeoPoint> line, GeoPoint next) {
        GeoPoint last = line.get(line.size() - 1);
        return last.longitude().compareTo(next.longitude()) == 0
                && last.latitude().compareTo(next.latitude()) == 0;
    }

    private static double pathMeters(List<GeoPoint> line) {
        double total = 0D;
        for (int i = 1; i < line.size(); i++) {
            total += com.fsd.dispatch.geo.GeoPolygonUtils.haversineMeters(line.get(i - 1), line.get(i));
        }
        return total;
    }

    /** 给测试与自检用：这条路径开没开。 */
    public boolean isEnabled() {
        return properties.getGeo().isRouteSourceFromGraph();
    }

    /**
     * 现役 DB 路网的边折线（GCJ-02），供碰撞校验的"离路距离"使用。
     *
     * <p>以前离路阈值拿 {@code pilot_osm_geo.json} 的 33 条局部折线当参照，
     * 而路线来自 802 节点的 DB 图；服务范围外一段正常路线会被算成离路几公里，
     * 误判 {@code offRoad} 后整条线被撤掉。这里把真正用来寻路的同一张图交出去。
     */
    public List<List<GeoPoint>> roadSegments() {
        return roadSegments(properties.getGeo().getRoutePlanParkId());
    }

    public List<List<GeoPoint>> roadSegments(Long parkId) {
        ParkRoadGraph graph = routePlannerService.loadGraph(parkId);
        if (graph == null || graph.isEmpty()) {
            return List.of();
        }
        List<List<GeoPoint>> segments = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Map.Entry<String, List<String>> entry : graph.adjacency().entrySet()) {
            String from = entry.getKey();
            for (String to : entry.getValue()) {
                String edgeKey = from.compareTo(to) < 0 ? from + ">" + to : to + ">" + from;
                if (!seen.add(edgeKey)) {
                    continue;
                }
                List<GeoPoint> line = roadGeometry(graph, from, to);
                if (line.size() >= 2) {
                    segments.add(line);
                }
            }
        }
        return segments;
    }
    private static List<GeoPoint> roadGeometry(ParkRoadGraph graph, String from, String to) {
        List<double[]> geometry = graph.edgeGeometry(from, to);
        if (geometry.size() >= 2) {
            return geometry.stream()
                    .map(point -> new GeoPoint(BigDecimal.valueOf(point[0]), BigDecimal.valueOf(point[1])))
                    .toList();
        }
        ParkRoadGraph.NodeView start = graph.node(from);
        ParkRoadGraph.NodeView end = graph.node(to);
        if (start == null || end == null || start.coordLng() == null || start.coordLat() == null
                || end.coordLng() == null || end.coordLat() == null) {
            return List.of();
        }
        return List.of(new GeoPoint(start.coordLng(), start.coordLat()), new GeoPoint(end.coordLng(), end.coordLat()));
    }

}
