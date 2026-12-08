package com.fsd.admin.controller;

import com.fsd.admin.auth.AdminAuthSupport;
import com.fsd.admin.dto.AdminDispatchStrategyUpsertRequest;
import com.fsd.admin.service.DispatchStrategyAdminService;
import com.fsd.admin.service.EffectivePolicyAdminService;
import com.fsd.admin.vo.AdminDispatchStrategyResponse;
import com.fsd.admin.vo.AdminEffectivePolicyResponse;
import com.fsd.admin.vo.AdminStrategyChangeLogResponse;
import com.fsd.common.model.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/dispatch/strategy")
@Tag(name = "Dispatch Strategy", description = "Strategy profiles, activation, and change logs")
@SecurityRequirement(name = "adminToken")
public class AdminDispatchStrategyController {

    private final DispatchStrategyAdminService strategyAdminService;
    private final EffectivePolicyAdminService effectivePolicyAdminService;

    public AdminDispatchStrategyController(DispatchStrategyAdminService strategyAdminService,
                                           EffectivePolicyAdminService effectivePolicyAdminService) {
        this.strategyAdminService = strategyAdminService;
        this.effectivePolicyAdminService = effectivePolicyAdminService;
    }

    @GetMapping("/profiles")
    @Operation(summary = "List strategy profiles", description = "支持按园区过滤：命中园区专属或全局模板（路线图 2.1）")
    public ApiResponse<List<AdminDispatchStrategyResponse>> listProfiles(
            @RequestParam(required = false) Long parkId,
            HttpServletRequest request) {
        AdminAuthSupport.requireAdmin(request);
        return ApiResponse.success(strategyAdminService.listProfiles(parkId));
    }

    @GetMapping("/effective-policy")
    @Operation(summary = "Effective dispatch/charging thresholds for the workbench",
            description = "最低可派电量取生产侧策略档案覆盖；回充阈值取 Redis/YAML 热更新解析结果（P1-05）")
    public ApiResponse<AdminEffectivePolicyResponse> effectivePolicy(
            @RequestParam(required = false) Long parkId,
            HttpServletRequest request) {
        AdminAuthSupport.requireAdmin(request);
        return ApiResponse.success(effectivePolicyAdminService.getEffectivePolicy(parkId));
    }

    @GetMapping("/change-logs")
    @Operation(summary = "List strategy change logs")
    public ApiResponse<List<AdminStrategyChangeLogResponse>> changeLogs(HttpServletRequest request) {
        AdminAuthSupport.requireAdmin(request);
        return ApiResponse.success(strategyAdminService.listChangeLogs());
    }

    @PostMapping("/profiles")
    @Operation(summary = "Create strategy profile")
    public ApiResponse<AdminDispatchStrategyResponse> create(@Valid @RequestBody AdminDispatchStrategyUpsertRequest body,
                                                               HttpServletRequest request) {
        AdminAuthSupport.requireAdmin(request);
        return ApiResponse.success(strategyAdminService.create(body, operatorName(request)));
    }

    @PutMapping("/profiles/{id}")
    @Operation(summary = "Update strategy profile")
    public ApiResponse<AdminDispatchStrategyResponse> update(@PathVariable Long id,
                                                             @Valid @RequestBody AdminDispatchStrategyUpsertRequest body,
                                                             HttpServletRequest request) {
        AdminAuthSupport.requireAdmin(request);
        return ApiResponse.success(strategyAdminService.update(id, body, operatorName(request)));
    }

    @PostMapping("/profiles/{id}/activate")
    @Operation(summary = "Activate strategy profile")
    public ApiResponse<Void> activate(@PathVariable Long id, HttpServletRequest request) {
        AdminAuthSupport.requireAdmin(request);
        strategyAdminService.activate(id, operatorName(request));
        return ApiResponse.success(null);
    }

    private String operatorName(HttpServletRequest request) {
        var ctx = AdminAuthSupport.fromRequest(request);
        if (ctx == null || ctx.getDisplayName() == null) {
            return "admin";
        }
        return ctx.getDisplayName();
    }
}
