package com.fsd.admin.service.impl;

import com.fsd.admin.dto.AdminAutomationRuleUpsertRequest;
import com.fsd.admin.dto.AdminDispatchRouteUpsertRequest;
import com.fsd.admin.dto.AdminPeakModeUpsertRequest;
import com.fsd.admin.service.VerticalAdminService;
import com.fsd.admin.vo.AdminAutomationRuleAuditResponse;
import com.fsd.admin.vo.AdminAutomationRuleResponse;
import com.fsd.admin.vo.AdminDispatchRouteResponse;
import com.fsd.admin.vo.AdminHubOverviewResponse;
import com.fsd.admin.vo.AdminHubQueuedTaskResponse;
import com.fsd.admin.vo.AdminHubStationStatusResponse;
import com.fsd.admin.vo.AdminPeakModeResponse;
import com.fsd.admin.vo.AdminRouteStationResponse;
import com.fsd.dispatch.service.AutomationRuleManagementService;
import com.fsd.dispatch.service.AutomationRuleManagementService.RuleCommand;
import com.fsd.dispatch.service.DispatchRouteManagementService;
import com.fsd.dispatch.service.DispatchRouteManagementService.RouteCommand;
import com.fsd.dispatch.service.HubOverviewService;
import com.fsd.dispatch.service.PeakModeService;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class VerticalAdminServiceImpl implements VerticalAdminService {

    private final DispatchRouteManagementService routeService;
    private final PeakModeService peakModeService;
    private final HubOverviewService hubOverviewService;
    private final AutomationRuleManagementService ruleService;

    public VerticalAdminServiceImpl(DispatchRouteManagementService routeService,
                                    PeakModeService peakModeService,
                                    HubOverviewService hubOverviewService,
                                    AutomationRuleManagementService ruleService) {
        this.routeService = routeService;
        this.peakModeService = peakModeService;
        this.hubOverviewService = hubOverviewService;
        this.ruleService = ruleService;
    }

    @Override
    public List<AdminDispatchRouteResponse> listRoutes(Long parkId) {
        return routeService.listRouteDetails(parkId).stream().map(this::toRouteResponse).toList();
    }

    @Override
    public AdminDispatchRouteResponse createRoute(AdminDispatchRouteUpsertRequest request) {
        return toRouteResponse(routeService.createRoute(toRouteCommand(request)));
    }

    @Override
    public AdminDispatchRouteResponse updateRoute(Long routeId, AdminDispatchRouteUpsertRequest request) {
        return toRouteResponse(routeService.updateRoute(routeId, toRouteCommand(request)));
    }

    @Override
    public AdminDispatchRouteResponse toggleRouteStatus(Long routeId) {
        return toRouteResponse(routeService.toggleRouteStatus(routeId));
    }

    @Override
    public AdminPeakModeResponse getPeakMode(Long parkId) {
        PeakModeService.PeakModeStateView state = peakModeService.getState(parkId);
        return toPeakModeResponse(state);
    }

    @Override
    public AdminPeakModeResponse updatePeakMode(AdminPeakModeUpsertRequest request) {
        PeakModeService.PeakModeStateView state = peakModeService.setMode(
                request.getParkId(),
                request.getMode(),
                request.getTemplateCode(),
                request.getScheduleCron(),
                request.getScheduleEndCron());
        return toPeakModeResponse(state);
    }

    @Override
    public AdminHubOverviewResponse getHubOverview(Long parkId) {
        var overview = hubOverviewService.getHubOverview(parkId);
        return AdminHubOverviewResponse.builder()
                .hubs(overview.hubs().stream().map(hub -> AdminHubStationStatusResponse.builder()
                        .stationId(hub.stationId())
                        .stationCode(hub.stationCode())
                        .stationName(hub.stationName())
                        .stationType(hub.stationType())
                        .capacityLimit(hub.capacityLimit())
                        .occupancy(hub.occupancy())
                        .full(hub.full())
                        .build()).toList())
                .queuedTasks(overview.queuedTasks().stream().map(task -> AdminHubQueuedTaskResponse.builder()
                        .taskId(task.taskId())
                        .taskNo(task.taskNo())
                        .orderId(task.orderId())
                        .status(task.status())
                        .hubStationId(task.hubStationId())
                        .hubStationName(task.hubStationName())
                        .suggestion(task.capacityAvailable()
                                ? "可尝试自动派车"
                                : "枢纽已满，建议改派至其他缓冲点或等待释放")
                        .build()).toList())
                .build();
    }

    @Override
    public List<AdminAutomationRuleResponse> listAutomationRules(Long parkId) {
        return ruleService.listAutomationRules(parkId).stream().map(this::toRuleResponse).toList();
    }

    @Override
    public AdminAutomationRuleResponse createAutomationRule(AdminAutomationRuleUpsertRequest request, String operator) {
        return toRuleResponse(ruleService.createAutomationRule(toRuleCommand(request), operator));
    }

    @Override
    public AdminAutomationRuleResponse updateAutomationRule(Long ruleId,
                                                            AdminAutomationRuleUpsertRequest request,
                                                            String operator) {
        return toRuleResponse(ruleService.updateAutomationRule(ruleId, toRuleCommand(request), operator));
    }

    @Override
    public void deleteAutomationRule(Long ruleId, String operator) {
        ruleService.deleteAutomationRule(ruleId, operator);
    }

    @Override
    public AdminAutomationRuleResponse toggleAutomationRule(Long ruleId, String operator) {
        return toRuleResponse(ruleService.toggleAutomationRule(ruleId, operator));
    }

    @Override
    public List<AdminAutomationRuleAuditResponse> listAutomationRuleAudit(Long ruleId) {
        return ruleService.listAutomationRuleAudit(ruleId).stream()
                .map(audit -> AdminAutomationRuleAuditResponse.builder()
                        .id(audit.id())
                        .ruleId(audit.ruleId())
                        .action(audit.action())
                        .operator(audit.operator())
                        .detail(audit.detail())
                        .createdAt(audit.createdAt())
                        .build())
                .toList();
    }

    private RouteCommand toRouteCommand(AdminDispatchRouteUpsertRequest request) {
        return new RouteCommand(request.getParkId(), request.getRouteCode(), request.getRouteName(),
                request.getStatus(), request.getServiceStartTime(), request.getServiceEndTime(),
                request.getRequiredVehicleType(), request.getMaxConcurrentTasks(), request.getStationIds(),
                request.getRemark());
    }

    private RuleCommand toRuleCommand(AdminAutomationRuleUpsertRequest request) {
        return new RuleCommand(request.getParkId(), request.getRuleName(), request.getConditionType(),
                request.getConditionValue(), request.getActionType(), request.getActionParamsJson(), request.getEnabled());
    }

    private AdminDispatchRouteResponse toRouteResponse(DispatchRouteManagementService.RouteView route) {
        List<AdminRouteStationResponse> stations = route.stations().stream()
                .map(stop -> AdminRouteStationResponse.builder()
                        .stationId(stop.stationId())
                        .stationCode(stop.stationCode())
                        .stationName(stop.stationName())
                        .stationType(stop.stationType())
                        .sequenceNo(stop.sequenceNo())
                        .build())
                .toList();
        return AdminDispatchRouteResponse.builder()
                .id(route.id())
                .parkId(route.parkId())
                .routeCode(route.routeCode())
                .routeName(route.routeName())
                .status(route.status())
                .serviceStartTime(route.serviceStartTime())
                .serviceEndTime(route.serviceEndTime())
                .requiredVehicleType(route.requiredVehicleType())
                .maxConcurrentTasks(route.maxConcurrentTasks())
                .activeTaskCount(route.activeTaskCount())
                .stations(stations)
                .remark(route.remark())
                .updatedAt(route.updatedAt())
                .build();
    }

    private AdminPeakModeResponse toPeakModeResponse(PeakModeService.PeakModeStateView state) {
        return AdminPeakModeResponse.builder()
                .parkId(state.parkId())
                .mode(state.mode())
                .templateCode(state.templateCode())
                .scheduleCron(state.scheduleCron())
                .scheduleEndCron(state.scheduleEndCron())
                .enabledAt(state.enabledAt())
                .updatedAt(state.updatedAt())
                .build();
    }

    private AdminAutomationRuleResponse toRuleResponse(AutomationRuleManagementService.RuleView rule) {
        return AdminAutomationRuleResponse.builder()
                .id(rule.id())
                .parkId(rule.parkId())
                .ruleName(rule.ruleName())
                .conditionType(rule.conditionType())
                .conditionValue(rule.conditionValue())
                .actionType(rule.actionType())
                .actionParamsJson(rule.actionParamsJson())
                .enabled(rule.enabled())
                .updatedAt(rule.updatedAt())
                .build();
    }
}
