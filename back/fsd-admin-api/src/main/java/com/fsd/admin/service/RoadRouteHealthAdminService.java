package com.fsd.admin.service;

import com.fsd.admin.vo.RoadRouteHealthResponse;
import com.fsd.admin.vo.RouteProviderHealthVO;
import com.fsd.dispatch.config.GeoDispatchProperties;
import com.fsd.dispatch.geo.spi.ProviderStatus;
import com.fsd.dispatch.geo.spi.RouteProvider;
import java.util.List;
import org.springframework.stereotype.Service;

/** Reports the active local road graph and registered route provider health. */
@Service
public class RoadRouteHealthAdminService {

    private static final String LOCAL_GRAPH_PROVIDER = "localGraph";

    private final List<RouteProvider> providers;
    private final GeoDispatchProperties properties;

    public RoadRouteHealthAdminService(List<RouteProvider> providers, GeoDispatchProperties properties) {
        this.providers = providers == null ? List.of() : List.copyOf(providers);
        this.properties = properties;
    }

    public RoadRouteHealthResponse getHealth() {
        String selected = properties.getRouteProvider();
        boolean auto = selected == null || selected.isBlank() || "auto".equalsIgnoreCase(selected);
        boolean localGraphSelected = auto || matches(selected, LOCAL_GRAPH_PROVIDER);

        RouteProvider localGraph = providers.stream()
                .filter(provider -> LOCAL_GRAPH_PROVIDER.equals(provider.providerName()))
                .findFirst()
                .orElse(null);
        boolean localGraphAvailable = localGraphSelected && localGraph != null && localGraph.isAvailable();
        int localGraphSegments = localGraph != null ? localGraph.segmentCount() : 0;

        List<RouteProviderHealthVO> providerVos = providers.stream()
                .map(RoadRouteHealthAdminService::toHealthVo)
                .toList();

        String detail = localGraphAvailable
                ? "LOCAL_GRAPH_MODE: 使用本地道路图进行取送货路线规划。"
                : "NO_ROUTE_AVAILABLE: 请检查已启用的本地路网数据。";
        long fallbackCount = localGraph != null ? localGraph.status().fallbackCount() : 0L;

        return RoadRouteHealthResponse.builder()
                .localGraph(localGraphAvailable)
                .fallbackCount(fallbackCount)
                .localGraphSegments(localGraphSegments)
                .detail(detail)
                .providers(providerVos)
                .build();
    }

    private static boolean matches(String configured, String providerName) {
        if (configured == null || providerName == null) {
            return false;
        }
        String normalized = configured.toLowerCase(java.util.Locale.ROOT).replaceAll("[-_\\s]", "");
        String expected = providerName.toLowerCase(java.util.Locale.ROOT).replaceAll("[-_\\s]", "");
        return normalized.equals(expected);
    }

    private static RouteProviderHealthVO toHealthVo(RouteProvider provider) {
        ProviderStatus status = provider.status();
        return RouteProviderHealthVO.builder()
                .providerName(status.providerName())
                .capability(status.capability())
                .available(status.available())
                .successCount(status.successCount())
                .fallbackCount(status.fallbackCount())
                .lastError(status.lastError())
                .basis(status.basis() == null ? null : status.basis().name())
                .build();
    }
}
