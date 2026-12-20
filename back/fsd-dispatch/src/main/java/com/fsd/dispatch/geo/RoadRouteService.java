package com.fsd.dispatch.geo;

import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.spi.CoordinateBasis;
import com.fsd.dispatch.geo.spi.ProviderStatus;

/**
 * 路线规划 SPI（收敛自原有接口，保持厂商中立）。
 *
 * <p>返回模型 {@link RoadRouteResult} 不携带任何服务商专有字段；provider 标识与运行状态
 * 通过 {@link #providerName()} / {@link #status()} 暴露给健康端点与链式编排。
 */
public interface RoadRouteService {

    boolean isAvailable();

    RoadRouteResult planDrivingRoute(GeoPoint origin, GeoPoint destination);

    /** provider 标识；默认取实现类简单名，适配器可覆盖为稳定名称（amap / local-graph 等）。 */
    default String providerName() {
        return getClass().getSimpleName();
    }

    /** 运行状态；默认未知状态，适配器可覆盖以暴露成功/降级计数。 */
    default ProviderStatus status() {
        return new ProviderStatus(providerName(), ProviderStatus.CAPABILITY_ROUTING, isAvailable(),
                0L, 0L, null, CoordinateBasis.GCJ02);
    }

    /** 本地路网图片段数；非图类 provider 默认 0，供健康端点中性上报。 */
    default int segmentCount() {
        return 0;
    }
}
