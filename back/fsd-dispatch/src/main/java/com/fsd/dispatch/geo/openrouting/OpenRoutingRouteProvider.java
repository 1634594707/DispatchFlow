package com.fsd.dispatch.geo.openrouting;

import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.RoadRouteResult;
import com.fsd.dispatch.geo.RoadRouteSource;
import com.fsd.dispatch.geo.spi.CoordinateBasis;
import com.fsd.dispatch.geo.spi.ProviderStatus;
import com.fsd.dispatch.geo.spi.RouteProvider;
import java.util.List;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

/**
 * 开源路由 provider 占位槽位（未来 OSRM / Valhalla 适配器的挂载点）。
 *
 * <p>当前实现<b>不可用、不发起任何网络请求</b>：不持有 HttpClient，不出现外部 URL 常量；
 * {@link #planDrivingRoute} 仅返回空折线直线兜底结果。接入真实开源路由客户端时，
 * 坐标换算（WGS-84 ↔ GCJ-02）必须封在本适配器边界内部。
 */
@Service
@Order(30)
public class OpenRoutingRouteProvider implements RouteProvider {

    private static final ProviderStatus STATUS = new ProviderStatus(
            "openrouting", ProviderStatus.CAPABILITY_ROUTING, false, 0L, 0L,
            "placeholder not configured", CoordinateBasis.WGS84);

    @Override
    public String providerName() {
        return "openrouting";
    }

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public ProviderStatus status() {
        return STATUS;
    }

    @Override
    public RoadRouteResult planDrivingRoute(GeoPoint origin, GeoPoint destination) {
        // 占位实现：空折线，交由链式服务继续下一跳或直线兜底；不做任何外部调用。
        return new RoadRouteResult(List.of(), 0D, RoadRouteSource.STRAIGHT_LINE);
    }
}
