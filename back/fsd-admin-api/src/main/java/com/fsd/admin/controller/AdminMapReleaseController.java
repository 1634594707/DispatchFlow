package com.fsd.admin.controller;

import com.fsd.admin.auth.AdminAuthContext;
import com.fsd.admin.auth.AdminAuthSupport;
import com.fsd.common.model.ApiResponse;
import com.fsd.dispatch.map.MapContentDigest;
import com.fsd.dispatch.map.MapReleaseGuard;
import com.fsd.dispatch.service.MapReleaseService;
import com.fsd.dispatch.service.MapReleaseService.MapReleaseSnapshot;
import com.fsd.dispatch.service.MapReleaseService.MapReleaseState;
import com.fsd.dispatch.service.MapReleaseService.MapReleaseVersion;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 地图发布版本（P1-01）。工作台用它回答三个问题：
 * 现在生效的是哪一版、这一版的内容摘要是什么、出问题时能不能退回上一版。
 *
 * <p>与 {@code /admin/park/station-service-positions/map-versions} 的分工：那条老接口是
 * **人工登记**版本（版本号、计数、指纹都由调用方填）；这里的是**从库里算出来**的发布。
 * 两者共用 {@code t_map_data_version} 表，但只有这里的记录能作为"生效版本"被受理闸门认账 ——
 * 人工登记一条 checksum 随便填的记录就能过闸门，那闸门等于没有。
 */
@RestController
@RequestMapping("/api/admin/park/map-releases")
@Tag(name = "MapRelease", description = "地图发布版本：发布、回滚、状态与内容摘要")
@SecurityRequirement(name = "adminToken")
public class AdminMapReleaseController {

    private final MapReleaseService mapReleaseService;
    private final MapReleaseGuard mapReleaseGuard;

    public AdminMapReleaseController(MapReleaseService mapReleaseService, MapReleaseGuard mapReleaseGuard) {
        this.mapReleaseService = mapReleaseService;
        this.mapReleaseGuard = mapReleaseGuard;
    }

    @GetMapping("/state")
    @Operation(summary = "当前园区的地图发布状态（含不可受理原因）")
    public ApiResponse<MapReleaseState> state(@RequestParam Long parkId, HttpServletRequest request) {
        AdminAuthSupport.requireAuth(request);
        return ApiResponse.success(mapReleaseGuard.inspect(parkId));
    }

    @GetMapping("/preview")
    @Operation(summary = "预览：用当前数据发布会得到的内容摘要（不写库）")
    public ApiResponse<MapContentDigest.Result> preview(@RequestParam Long parkId, HttpServletRequest request) {
        AdminAuthSupport.requireAuth(request);
        return ApiResponse.success(mapReleaseService.preview(parkId));
    }

    @GetMapping("/history")
    @Operation(summary = "历史发布版本（按发布时间倒序）")
    public ApiResponse<List<MapReleaseVersion>> history(@RequestParam Long parkId, HttpServletRequest request) {
        AdminAuthSupport.requireAuth(request);
        return ApiResponse.success(mapReleaseService.history(parkId));
    }

    @PostMapping("/publish")
    @Operation(summary = "发布当前地图为新版本并置为生效（内容未变时幂等返回原版本）")
    public ApiResponse<MapReleaseSnapshot> publish(@RequestParam Long parkId,
                                                   @RequestParam(required = false) String label,
                                                   @RequestParam(required = false) String remark,
                                                   HttpServletRequest request) {
        AdminAuthContext admin = AdminAuthSupport.requireAdmin(request);
        return ApiResponse.success(mapReleaseService.publish(parkId, admin.getUsername(), label, remark));
    }

    @PostMapping("/rollback")
    @Operation(summary = "回滚到上一版（按发布时间紧邻的上一版）")
    public ApiResponse<MapReleaseSnapshot> rollback(@RequestParam Long parkId, HttpServletRequest request) {
        AdminAuthContext admin = AdminAuthSupport.requireAdmin(request);
        return ApiResponse.success(mapReleaseService.rollback(parkId, admin.getUsername()));
    }
}
