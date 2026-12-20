package com.fsd.dispatch.geo;

import com.fsd.dispatch.config.GeoDispatchProperties;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.spi.DispatchDistanceProvider;
import com.fsd.dispatch.geo.spi.DistanceMatrixResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 距离 provider 链式编排：按配置选择参与的 provider，逐级尝试，首个成功矩阵生效。
 *
 * <p>顺序由 Spring {@code @Order} 决定（外部矩阵 → 本地 haversine）；
 * {@code fsd.geo.dispatch.distance-provider=auto} 时全部参与，指定具体 provider 时只保留该 provider。
 * 每一跳失败只记录 WARN 并推进下一跳，不把异常抛进派单热路径；全部失败返回 empty，
 * 由领域服务退回园区像素距离。
 */
@Component
public class DistanceProviderChain {

    private static final Logger log = LoggerFactory.getLogger(DistanceProviderChain.class);

    private final List<DispatchDistanceProvider> providers;
    private final GeoDispatchProperties properties;

    public DistanceProviderChain(List<DispatchDistanceProvider> providers,
                                 GeoDispatchProperties properties) {
        this.providers = providers == null ? List.of() : List.copyOf(providers);
        this.properties = properties;
    }

    /**
     * 配置选中的 provider 列表：{@code auto}（或空）返回全部已注册 provider；
     * 指定名称时只保留同名 provider；无匹配时返回空列表。
     */
    public List<DispatchDistanceProvider> selectedProviders() {
        String selected = properties.getDistanceProvider();
        if (selected == null || selected.isBlank() || "auto".equalsIgnoreCase(selected)) {
            return providers;
        }
        List<DispatchDistanceProvider> matched = new ArrayList<>();
        for (DispatchDistanceProvider provider : providers) {
            if (matchesDistanceProvider(selected, provider.providerName())) {
                matched.add(provider);
            }
        }
        if (matched.isEmpty()) {
            log.warn("fsd.geo.dispatch.distance-provider={} 未匹配到任何已注册距离 provider，距离链为空", selected);
        }
        return matched;
    }

    /**
     * 配置 token 与注册名归一匹配：大小写不敏感，忽略连字符、下划线与空白。
     * 例：{@code local-park} 匹配 {@code localPark}，与路由链归一规则保持一致。
     */
    static boolean matchesDistanceProvider(String token, String providerName) {
        if (token == null || providerName == null) {
            return false;
        }
        return normalize(token).equals(normalize(providerName));
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[-_\\s]", "");
    }

    /** 选中的 provider 中是否存在可用者。 */
    public boolean anyAvailable() {
        return selectedProviders().stream().anyMatch(DispatchDistanceProvider::isAvailable);
    }

    /**
     * 逐级尝试：跳过不可用 provider；首个返回非空矩阵的 provider 生效；全部失败返回 {@link Optional#empty()}。
     */
    public Optional<DistanceMatrixResult> firstAvailable(List<GeoPoint> origins, GeoPoint destination) {
        for (DispatchDistanceProvider provider : selectedProviders()) {
            if (!provider.isAvailable()) {
                continue;
            }
            try {
                Optional<DistanceMatrixResult> matrix = provider.batchDistance(origins, destination);
                if (matrix.isPresent()) {
                    return matrix;
                }
                log.warn("Distance provider {} 未返回矩阵，降级到下一跳", provider.providerName());
            } catch (RuntimeException ex) {
                log.warn("Distance provider {} 调用失败，降级到下一跳: {}",
                        provider.providerName(), ex.getMessage());
            }
        }
        return Optional.empty();
    }
}
