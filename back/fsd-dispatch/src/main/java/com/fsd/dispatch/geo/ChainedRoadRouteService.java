package com.fsd.dispatch.geo;

import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.local.DbRoadGraphRouteService;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

@Service
@Primary
public class ChainedRoadRouteService implements RoadRouteService {

    private static final Logger log = LoggerFactory.getLogger(ChainedRoadRouteService.class);

    private final RoadRouteService amapService;
    private final RoadRouteService localGraphService;
    private final RoadRouteCollisionValidator collisionValidator;
    /** W2-b：路线门禁。setter 注入 ⇒ 不接它时本类的行为逐字不变。 */
    private RoadRouteGate routeGate;
    private DbRoadGraphRouteService dbRoadGraph;

    public ChainedRoadRouteService(@Qualifier("amap") RoadRouteService amapService,
                                   @Qualifier("localGraph") RoadRouteService localGraphService,
                                   RoadRouteCollisionValidator collisionValidator) {
        this.amapService = amapService;
        this.localGraphService = localGraphService;
        this.collisionValidator = collisionValidator;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRouteGate(RoadRouteGate routeGate) {
        this.routeGate = routeGate;
    }

    @Autowired
    public void setDbRoadGraph(DbRoadGraphRouteService dbRoadGraph) {
        this.dbRoadGraph = dbRoadGraph;
    }

    /**
     * 出口统一过门禁（§13.88：{@code isForbiddenFallback()} 此前全仓零调用，是个死守卫）。
     *
     * <p>{@code routeGate} 没接、或两个开关没全拧开时原样返回 ⇒ 今天的行为不变。
     */
    private RoadRouteResult gated(RoadRouteResult result, String context) {
        if (routeGate == null || result == null) {
            return result;
        }
        RoadRouteGate.Verdict verdict = routeGate.evaluate(result, context);
        if (!verdict.rejected()) {
            return result;
        }
        // 撤掉这条线：空折线 ⇒ 下游 routeInvalid ⇒ 地图上画不出来。宁缺不假。
        return new RoadRouteResult(List.of(), 0D, RoadRouteSource.STRAIGHT_LINE);
    }

    public RoadRouteService getAmapService() {
        return amapService;
    }

    public RoadRouteService getLocalGraphService() {
        return localGraphService;
    }

    @Override
    public boolean isAvailable() {
        return amapService.isAvailable() || localGraphService.isAvailable();
    }

    @Override
    public RoadRouteResult planDrivingRoute(GeoPoint origin, GeoPoint destination) {
        if (origin == null || destination == null) {
            return straightLine(origin, destination);
        }
        // 高德API返回的是真实道路路径，直接使用，不用本地道路图验证
        if (amapService.isAvailable()) {
            RoadRouteResult result = amapService.planDrivingRoute(origin, destination);
            if (result.fromAmap() && result.polyline().size() >= 4) {
                return gated(result, "amap");
            }
            log.debug("Amap route returned {} vertices, falling back to local graph", result.polyline().size());
        }
        if (localGraphService.isAvailable()) {
            RoadRouteResult result = collisionValidator.applyValidation(
                    localGraphService.planDrivingRoute(origin, destination));
            if (result.fromLocalGraph() && result.polyline().size() >= 3 && !result.invalid()) {
                return gated(result, "localGraph");
            }
            if ((result.crossesBuilding() || result.crossesRiver()) && dbRoadGraph != null && dbRoadGraph.isEnabled()) {
                RoadRouteResult detour = collisionValidator.applyValidation(
                        dbRoadGraph.plan(origin, destination, collisionValidator.blockedRoadEdge()));
                if (detour != null && detour.polyline().size() >= 3 && !detour.invalid()) {
                    return gated(detour, "localGraphDetour");
                }
            }
            log.debug("Local graph returned {} vertices (invalid={}), no straight-line fallback",
                    result.polyline().size(), result.invalid());
        }
        return gated(collisionValidator.applyValidation(
                new RoadRouteResult(List.of(), 0D, RoadRouteSource.STRAIGHT_LINE)), "noRouteFound");
    }

    private static RoadRouteResult straightLine(GeoPoint origin, GeoPoint destination) {
        if (origin == null || destination == null) {
            return new RoadRouteResult(List.of(), 0D, RoadRouteSource.STRAIGHT_LINE);
        }
        List<GeoPoint> line = List.of(origin, destination);
        double meters = RoadRouteFollower.fromPolyline(line).totalMeters();
        return new RoadRouteResult(line, meters, RoadRouteSource.STRAIGHT_LINE);
    }
}