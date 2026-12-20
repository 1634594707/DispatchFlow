package com.fsd.dispatch.geo.spi;

import com.fsd.dispatch.geo.RoadRouteService;

/**
 * 路线规划 provider 标记接口：具体外部/本地路网适配器实现本接口；
 * 链式编排与健康端点注入 {@code List<RouteProvider>}，避免把链式门面自身纳入 provider 列表造成循环依赖。
 */
public interface RouteProvider extends RoadRouteService {
}
