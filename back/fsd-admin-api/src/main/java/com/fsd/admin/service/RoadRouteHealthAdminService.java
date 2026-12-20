package com.fsd.admin.service;

import com.fsd.admin.vo.RoadRouteHealthResponse;
import com.fsd.admin.vo.RouteProviderHealthVO;
import com.fsd.dispatch.config.GeoDispatchProperties;
import com.fsd.dispatch.geo.spi.ProviderStatus;
import com.fsd.dispatch.geo.spi.RouteProvider;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * 路线健康状态汇总。只依赖中性 {@link RouteProvider} SPI 列表；
 * 旧契约字段（amapDriving / amapSuccessCount / fallbackCount / localGraphSegments）
 * 由 provider 状态映射得到，不直接引用本地图或高德实现类。
 */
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
        RouteProvider amap = providers.stream()
                .filter(provider -> "amap".equals(provider.providerName()))
                .findFirst()
                .orElse(null);
        String selected = properties.getRouteProvider();
        boolean auto = selected == null || selected.isBlank() || "auto".equalsIgnoreCase(selected);
        boolean amapSelected = auto || matches(selected, "amap");
        boolean localGraphSelected = auto || matches(selected, LOCAL_GRAPH_PROVIDER);
        boolean amapDriving = amapSelected && amap != null && amap.isAvailable();
        long amapSuccessCount = amap != null ? amap.status().successCount() : 0L;
        long fallbackCount = amap != null ? amap.status().fallbackCount() : 0L;

        RouteProvider localGraph = providers.stream()
                .filter(provider -> LOCAL_GRAPH_PROVIDER.equals(provider.providerName()))
                .findFirst()
                .orElse(null);
        boolean localGraphAvailable = localGraphSelected && localGraph != null && localGraph.isAvailable();
        int localGraphSegments = localGraph != null ? localGraph.segmentCount() : 0;

        List<RouteProviderHealthVO> providerVos = providers.stream()
                .map(RoadRouteHealthAdminService::toHealthVo)
                .toList();

        StringBuilder detail = new StringBuilder();
        if (!amapDriving && !localGraphAvailable) {
            detail.append("NO_ROUTE_AVAILABLE: 请配置 FSD_AMAP_WEB_SERVICE_KEY。");
        } else if (amapDriving) {
            detail.append("AMAP_OK");
        } else if (localGraphAvailable) {
            detail.append("LOCAL_GRAPH_MODE: 使用试点本地路网兜底（无高德 Web Key）。");
        }

        return RoadRouteHealthResponse.builder()
                .amapDriving(amapDriving)
                .localGraph(localGraphAvailable)
                .amapSuccessCount(amapSuccessCount)
                .fallbackCount(fallbackCount)
                .localGraphSegments(localGraphSegments)
                .detail(detail.toString())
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
