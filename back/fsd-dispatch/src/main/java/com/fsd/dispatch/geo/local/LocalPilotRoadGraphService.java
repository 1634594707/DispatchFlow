package com.fsd.dispatch.geo.local;

import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.RoadRouteFollower;
import com.fsd.dispatch.geo.RoadRouteResult;
import com.fsd.dispatch.geo.RoadRouteSource;
import com.fsd.dispatch.geo.spi.RouteProvider;
import java.math.BigDecimal;
import java.math.RoundingMode;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.core.annotation.Order;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Service;

@Service
@Order(20)
@ConditionalOnExpression("${fsd.park.geo.enabled:true}")
public class LocalPilotRoadGraphService implements RouteProvider {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(LocalPilotRoadGraphService.class);

    private final Map<String, GeoPoint> stationAnchors = new LinkedHashMap<>();
    private final OsmPilotGeoRepository osmPilotGeoRepository;
    /** Active DB road graph. Standalone offline tests may use the OSM repository. */
    private DbRoadGraphRouteService dbRoadGraphRouteService;

    public LocalPilotRoadGraphService(OsmPilotGeoRepository osmPilotGeoRepository) {
        this.osmPilotGeoRepository = osmPilotGeoRepository;
        initAnchors();
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setDbRoadGraphRouteService(DbRoadGraphRouteService dbRoadGraphRouteService) {
        this.dbRoadGraphRouteService = dbRoadGraphRouteService;
    }

    /**
     * Plans against the active DB graph when enabled. Unreachable endpoints remain unavailable.
     */
    private RoadRouteResult viaDbRoadGraph(GeoPoint origin, GeoPoint destination) {
        if (dbRoadGraphRouteService == null) {
            // 这条若出现 ⇒ setter 注入没生效，W2-e 整条链路根本没接上（§13.98 候选①）
            log.warn("DB road graph route service NOT injected, W2-e path inactive");
            return null;
        }
        if (!dbRoadGraphRouteService.isEnabled()) {
            log.info("DB road graph route source disabled by fsd.park.geo.route-source-from-graph");
            return null;
        }
        RoadRouteResult viaGraph = dbRoadGraphRouteService.plan(origin, destination);
        if (viaGraph == null) {
            return null;   // 原因已由 DbRoadGraphRouteService.miss() 点名
        }
        if (viaGraph.polyline().size() < 2 || viaGraph.isForbiddenFallback()) {
            // Empty or fallback geometry cannot be used for road delivery.
            log.info("DB road graph result rejected: vertices={} forbiddenFallback={}",
                    viaGraph.polyline().size(), viaGraph.isForbiddenFallback());
            return null;
        }
        return viaGraph;
    }

    private void initAnchors() {
        stationAnchors.put("PICK01", g(121.074453, 31.960396));
        stationAnchors.put("PICK02", g(121.072610, 31.960726));
        stationAnchors.put("DROP01", g(121.079762, 31.963627));
        stationAnchors.put("DROP02", g(121.087005, 31.961780));
        stationAnchors.put("EXPRESS01", g(121.073200, 31.963800));
        stationAnchors.put("IDLE01", g(121.080681, 31.960337));
        stationAnchors.put("DROP03", g(121.074367, 31.963548));
        stationAnchors.put("DROP04", g(121.083893, 31.962833));
        stationAnchors.put("CHG04", g(121.074442, 31.960671));
        stationAnchors.put("CHG05", g(121.084334, 31.962890));
        stationAnchors.put("JUNCTION_SW", g(121.072682, 31.960646));
        stationAnchors.put("JUNCTION_SE", g(121.075160, 31.960646));
        stationAnchors.put("JUNCTION_NW", g(121.072682, 31.963523));
        stationAnchors.put("JUNCTION_NE", g(121.079152, 31.963523));
    }

    @Override
    public String providerName() {
        return "localGraph";
    }

    @Override
    public boolean isAvailable() {
        if (dbRoadGraphRouteService != null && dbRoadGraphRouteService.isEnabled()) {
            return !dbRoadGraphRouteService.roadSegments().isEmpty();
        }
        return osmPilotGeoRepository.isLoaded();
    }

    @Override
    public RoadRouteResult planDrivingRoute(GeoPoint origin, GeoPoint destination) {
        if (origin == null || destination == null) {
            return new RoadRouteResult(List.of(), 0D, RoadRouteSource.STRAIGHT_LINE);
        }
        // W2-e：现役 DB 路网优先 —— 它才是那张覆盖服务范围的图，且边折线已带几何
        RoadRouteResult viaGraph = viaDbRoadGraph(origin, destination);
        if (viaGraph != null) {
            return viaGraph;
        }
        if (dbRoadGraphRouteService != null && dbRoadGraphRouteService.isEnabled()) {
            // An unreachable active graph must not fall back to a disconnected legacy corridor.
            return new RoadRouteResult(List.of(), 0D, RoadRouteSource.STRAIGHT_LINE);
        }
        if (osmPilotGeoRepository.isLoaded()) {
            List<GeoPoint> osmPath = osmPilotGeoRepository.shortestRoadPath(origin, destination);
            if (osmPath.size() >= 2) {
                osmPath = RoadRouteFollower.fromPolyline(osmPath).polyline();
            }
            if (osmPath.size() >= 4) {
                return new RoadRouteResult(osmPath, haversinePath(osmPath), RoadRouteSource.LOCAL_GRAPH);
            }
        }
        return new RoadRouteResult(List.of(), 0D, RoadRouteSource.STRAIGHT_LINE);
    }

    public Optional<GeoPoint> snapToRoad(GeoPoint point) {
        if (point == null) return Optional.empty();
        if (dbRoadGraphRouteService != null && dbRoadGraphRouteService.isEnabled()) {
            GeoPoint nearest = null;
            double nearestMeters = 120D;
            for (List<GeoPoint> segment : dbRoadGraphRouteService.roadSegments()) {
                for (int index = 1; index < segment.size(); index++) {
                    GeoPoint projected = DbRoadGraphRouteService.project(point, segment.get(index - 1), segment.get(index));
                    double meters = haversineMeters(point, projected);
                    if (meters <= nearestMeters) {
                        nearest = projected;
                        nearestMeters = meters;
                    }
                }
            }
            return Optional.ofNullable(nearest);
        }
        if (osmPilotGeoRepository.isLoaded()) {
            OsmPilotGeoRepository.OptionalSnap snap = osmPilotGeoRepository.snapToRoad(point);
            if (!snap.isEmpty()) {
                return Optional.of(snap.point());
            }
            return Optional.empty();
        }
        return Optional.empty();
    }

    public List<GeoPoint> allRoadVertices() {
        return allRoadSegments().stream().flatMap(List::stream).distinct().toList();
    }

    public List<List<GeoPoint>> allRoadSegments() {
        if (dbRoadGraphRouteService != null && dbRoadGraphRouteService.isEnabled()) {
            return dbRoadGraphRouteService.roadSegments();
        }
        return osmPilotGeoRepository.roadSegments();
    }

    @Override
    public int segmentCount() {
        return allRoadSegments().size();
    }

    public Map<String, GeoPoint> getStationAnchors() {
        return java.util.Collections.unmodifiableMap(stationAnchors);
    }

    static double haversinePath(List<GeoPoint> points) {
        double total = 0;
        for (int i = 1; i < points.size(); i++) {
            total += haversineMeters(points.get(i - 1), points.get(i));
        }
        return total;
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

    static GeoPoint g(double lng, double lat) {
        return new GeoPoint(BigDecimal.valueOf(lng).setScale(6, RoundingMode.HALF_UP),
                BigDecimal.valueOf(lat).setScale(6, RoundingMode.HALF_UP));
    }
}
