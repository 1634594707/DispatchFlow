package com.fsd.admin.controller;

import com.fsd.admin.auth.AdminAuthSupport;
import com.fsd.common.model.ApiResponse;
import com.fsd.dispatch.service.DispatchDecisionQueryService;
import com.fsd.dispatch.vo.AdminDecisionExplainResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/dispatch/decisions")
@Tag(name = "Dispatch Decisions", description = "Read-side explanation of past vehicle-selection decisions")
@SecurityRequirement(name = "adminToken")
public class AdminDecisionSnapshotController {

    private static final int DEFAULT_LIMIT = 5;

    private final DispatchDecisionQueryService queryService;

    public AdminDecisionSnapshotController(DispatchDecisionQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    @Operation(summary = "List decision snapshots for a task or order",
            description = "Returns the candidate funnel and per-candidate score breakdown, newest first")
    public ApiResponse<List<AdminDecisionExplainResponse>> list(@RequestParam(required = false) Long taskId,
                                                                @RequestParam(required = false) Long orderId,
                                                                @RequestParam(required = false) Integer limit,
                                                                HttpServletRequest request) {
        AdminAuthSupport.requireAuth(request);
        return ApiResponse.success(queryService.latest(taskId, orderId, limit == null ? DEFAULT_LIMIT : limit));
    }
}
