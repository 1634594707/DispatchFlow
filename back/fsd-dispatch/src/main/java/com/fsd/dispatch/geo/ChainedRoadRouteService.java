package com.fsd.dispatch.geo;

import com.fsd.dispatch.config.GeoDispatchProperties;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.local.DbRoadGraphRouteService;
import com.fsd.dispatch.geo.spi.RouteProvider;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;

/**
 * 链式路线规划：按配置选择参与的 provider，依 {@code @Order} 顺序逐级尝试，链尾直线兜底。
 *
 * <p>provider 顺序由 Spring {@code @Order} 决定（外部路网 → 本地路网图 → 预留开源路由 → 直线）；
 * {@code fsd.geo.dispatch.route-provider=auto} 时全部参与，指定具体 provider 时只保留匹配项。
 * 本类不按 Bean 名称或 {@code @Qualifier} 取具体实现。
 */
@Service
@Primary
public class ChainedRoadRouteService implements RoadRouteService {

    private static final Logger log = LoggerFactory.getLogger(ChainedRoadRouteService.class);

    private final List<RouteProvider> providers;
    private final RoadRouteCollisionValidator collisionValidator;
    private final GeoDispatchProperties properties;
    /** W2-b：路线门禁。setter 注入 ⇒ 不接它时本类的行为逐字不变。 */
    private RoadRouteGate routeGate;
    private DbRoadGraphRouteService dbRoadGraph;

    public ChainedRoadRouteService(List<RouteProvider> providers,
                                   RoadRouteCollisionValidator collisionValidator,
                                   GeoDispatchProperties properties) {
        this.providers = providers == null ? List.of() : List.copyOf(providers);
        this.collisionValidator = collisionValidator;
        this.properties = properties;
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
     * 配置选中的 provider 列表：{@code auto}（或空）返回全部已注册 provider；
     * 指定名称时只保留匹配 provider；无匹配时返回空列表并记 WARN。
     */
    public List<RouteProvider> selectedProviders() {
        String selected = properties.getRouteProvider();
        if (selected == null || selected.isBlank() || "auto".equalsIgnoreCase(selected)) {
            return providers;
        }
        List<RouteProvider> matched = new ArrayList<>();
        for (RouteProvider provider : providers) {
            if (matchesRouteProvider(selected, provider.providerName())) {
                matched.add(provider);
            }
        }
        if (matched.isEmpty()) {
            log.warn("fsd.geo.dispatch.route-provider={} 未匹配到任何已注册路线 provider，路线链为空", selected);
        }
        return matched;
    }

    /**
     * 配置 token 与注册名归一匹配：大小写不敏感，忽略连字符、下划线与空白。
     * 例：{@code local-graph} 匹配 {@code localGraph}。
     */
    static boolean matchesRouteProvider(String token, String providerName) {
        if (token == null || providerName == null) {
            return false;
        }
        return normalize(token).equals(normalize(providerName));
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[-_\\s]", "");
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

    @Override
    public boolean isAvailable() {
        return selectedProviders().stream().anyMatch(RouteProvider::isAvailable);
    }

    @Override
    public RoadRouteResult planDrivingRoute(GeoPoint origin, GeoPoint destination) {
        if (origin == null || destination == null) {
            return straightLine(origin, destination);
        }
        for (RouteProvider provider : selectedProviders()) {
            if (!provider.isAvailable()) {
                continue;
            }
            RoadRouteResult raw;
            try {
                raw = provider.planDrivingRoute(origin, destination);
            } catch (Exception ex) {
                if (ex instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                log.warn("Route provider {} 调用失败，降级到下一跳: {}", provider.providerName(), ex.getMessage());
                continue;
            }
            if ("amap".equals(provider.providerName())) {
                // 外部路网返回真实道路路径，直接使用，不走本地道路图验证
                if (raw.fromAmap() && raw.polyline().size() >= 4) {
                    return gated(raw, "amap");
                }
                log.debug("External route returned {} vertices, falling back to local graph", raw.polyline().size());
                continue;
            }
            RoadRouteResult result = collisionValidator.applyValidation(raw);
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
