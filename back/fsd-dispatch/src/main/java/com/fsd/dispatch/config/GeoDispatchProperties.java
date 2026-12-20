package com.fsd.dispatch.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 派单地理评分的中性配置（与具体服务商解耦）。
 *
 * <p>承载距离混合权重与距离 provider 选择；旧配置键 {@code fsd.amap.logistics.blend-weight}
 * 为历史兼容项，运行时以本配置为准，默认值保持 0.3 与原行为一致。
 */
@Data
@Component
@ConfigurationProperties(prefix = "fsd.geo.dispatch")
public class GeoDispatchProperties {

    /**
     * 公开道路距离参与评分的权重：0=仅园区路网；1=完全采用外部矩阵距离。
     */
    private double blendWeight = 0.3;

    /**
     * 距离 provider 选择：
     * <ul>
     *   <li>{@code auto}（默认）：按 {@code @Order} 逐级尝试，外部矩阵失败自动降级到本地 haversine；</li>
     *   <li>{@code amap}：仅使用高德外部矩阵，不可用即退回园区像素距离；</li>
     *   <li>{@code local-park}：仅使用本地 haversine 兜底，不发起外部请求。</li>
     * </ul>
     * 未匹配到任何已注册 provider 时距离链为空，领域服务退回园区像素距离。
     */
    private String distanceProvider = "auto";

    /**
     * 路线 provider 选择：
     * <ul>
     *   <li>{@code auto}（默认）：全部已注册路线 provider 按 {@code @Order} 逐级降级；</li>
     *   <li>{@code amap}：仅使用高德外部路网；</li>
     *   <li>{@code local-graph}：仅使用本地路网图（注册名 {@code localGraph}，连字符/驼峰归一匹配）；</li>
     *   <li>{@code openrouting}：预留开源路由 provider（当前为不可用占位槽位）。</li>
     * </ul>
     * 未匹配到任何已注册 provider 时路线链为空，链式服务退回直线兜底。
     */
    private String routeProvider = "auto";
}
