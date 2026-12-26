package com.fsd.admin.service;

import com.fsd.dispatch.service.VehicleRouteContextService;
import com.fsd.vehicle.vo.VehicleAdminDetailResponse;
import org.springframework.stereotype.Service;

/**
 * 车辆详情路线上下文 enrichment（路线图 5.2）。
 *
 * <p>为车辆详情补充：最近一次路线执行的 routeId / 地图版本 / 偏航距离 / 执行时间，
 * 以及基于当前位置的最近道路节点（50m 内视为在道路上）。</p>
 */
@Service
public class VehicleDetailEnrichmentService {

    private final VehicleRouteContextService vehicleRouteContextService;

    public VehicleDetailEnrichmentService(VehicleRouteContextService vehicleRouteContextService) {
        this.vehicleRouteContextService = vehicleRouteContextService;
    }

    /** 就地填充路线执行上下文字段；任何缺失数据保持 null，不影响原详情。 */
    public void enrich(Long vehicleId, VehicleAdminDetailResponse detail) {
        if (detail == null) {
            return;
        }
        VehicleRouteContextService.RouteContext context = vehicleRouteContextService.latest(
                vehicleId,
                detail.getParkId(),
                detail.getLinkMode(),
                detail.getCurrentLongitude(),
                detail.getCurrentLatitude());
        detail.setRouteAuditRouteId(context.routeAuditRouteId());
        detail.setRouteMapVersion(context.routeMapVersion());
        detail.setRouteDeviationMeters(context.routeDeviationMeters());
        detail.setRouteExecutedAt(context.routeExecutedAt());
        detail.setCurrentRoadNodeCode(context.currentRoadNodeCode());
    }
}
