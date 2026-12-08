package com.fsd.admin.controller;

import com.fsd.admin.auth.AdminAuthSupport;
import com.fsd.common.model.ApiResponse;
import com.fsd.dispatch.service.ParkOrderPrecheckService;
import com.fsd.dispatch.service.ParkOrderPrecheckService.PrecheckCommand;
import com.fsd.dispatch.service.ParkOrderPrecheckService.PrecheckResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** P1-03：只读地址预检。与正式下单共用判据，但不会在库里落自动站点。 */
@RestController
@RequestMapping("/api/admin/park/order-precheck")
@Tag(name = "OrderPrecheck", description = "地址预检：实际交接点、服务时段、可送结果与拒绝原因")
@SecurityRequirement(name = "adminToken")
public class AdminOrderPrecheckController {

    private final ParkOrderPrecheckService precheckService;

    public AdminOrderPrecheckController(ParkOrderPrecheckService precheckService) {
        this.precheckService = precheckService;
    }

    @PostMapping
    @Operation(summary = "预检两个端点（只读）：返回实际交接点、时段、地图版本或拒绝原因")
    public ApiResponse<PrecheckResult> precheck(@RequestBody PrecheckCommand command,
                                                HttpServletRequest request) {
        AdminAuthSupport.requireAuth(request);
        return ApiResponse.success(precheckService.precheck(command));
    }
}
