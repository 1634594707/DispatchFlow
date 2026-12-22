package com.fsd.admin.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.admin.service.GlobalSearchAdminService;
import com.fsd.admin.vo.AdminGlobalSearchItem;
import com.fsd.admin.vo.AdminGlobalSearchResponse;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.order.service.OrderAdminQueryService;
import com.fsd.order.vo.OrderAdminListItemResponse;
import com.fsd.vehicle.service.VehicleAdminQueryService;
import com.fsd.vehicle.vo.VehicleAdminListItemResponse;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class GlobalSearchAdminServiceImpl implements GlobalSearchAdminService {

    private final OrderAdminQueryService orderQueryService;
    private final DispatchTaskMapper dispatchTaskMapper;
    private final VehicleAdminQueryService vehicleQueryService;

    public GlobalSearchAdminServiceImpl(OrderAdminQueryService orderQueryService,
                                        DispatchTaskMapper dispatchTaskMapper,
                                        VehicleAdminQueryService vehicleQueryService) {
        this.orderQueryService = orderQueryService;
        this.dispatchTaskMapper = dispatchTaskMapper;
        this.vehicleQueryService = vehicleQueryService;
    }

    @Override
    public AdminGlobalSearchResponse search(String keyword, int limit) {
        return search(keyword, limit, null);
    }

    @Override
    public AdminGlobalSearchResponse search(String keyword, int limit, Long parkId) {
        String normalized = keyword == null ? "" : keyword.trim();
        // perType 为服务端计算的边界整数（3-10），用于分页 size；不再通过 .last("LIMIT " + n) 拼接。
        int perType = Math.max(3, Math.min(limit, 30) / 3);
        List<AdminGlobalSearchItem> items = new ArrayList<>();
        if (!StringUtils.hasText(normalized)) {
            return AdminGlobalSearchResponse.builder().keyword(normalized).items(items).build();
        }
        Long numericId = parseNumericId(normalized);
        orderQueryService.searchOrders(normalized, numericId, parkId, perType)
                .forEach(order -> items.add(AdminGlobalSearchItem.builder()
                        .type("ORDER")
                        .id(order.getOrderId())
                        .code(order.getOrderNo())
                        .title("订单 " + order.getOrderNo())
                        .subtitle("状态 " + order.getStatus())
                        .routePath("/orders/" + order.getOrderId())
                        .build()));
        Page<DispatchTaskEntity> taskPage = new Page<>(1, perType);
        LambdaQueryWrapper<DispatchTaskEntity> taskQuery = new LambdaQueryWrapper<DispatchTaskEntity>()
                .eq(DispatchTaskEntity::getDeleted, 0)
                .and(wrapper -> wrapper
                        .like(DispatchTaskEntity::getTaskNo, normalized)
                        .or()
                        .eq(numericId != null, DispatchTaskEntity::getId, numericId))
                .orderByDesc(DispatchTaskEntity::getId);
        if (parkId != null) {
            taskQuery.apply("order_id IN (SELECT id FROM t_order WHERE deleted = 0 AND park_id = {0})", parkId);
        }
        dispatchTaskMapper.selectPage(taskPage, taskQuery)
                .getRecords()
                .forEach(task -> items.add(AdminGlobalSearchItem.builder()
                        .type("TASK")
                        .id(task.getId())
                        .code(task.getTaskNo())
                        .title("任务 " + task.getTaskNo())
                        .subtitle("状态 " + task.getStatus())
                        .routePath("/tasks/" + task.getId())
                        .build()));
        vehicleQueryService.searchVehicles(normalized, numericId, parkId, perType)
                .forEach(vehicle -> items.add(AdminGlobalSearchItem.builder()
                        .type("VEHICLE")
                        .id(vehicle.getVehicleId())
                        .code(vehicle.getVehicleCode())
                        .title(vehicle.getVehicleCode())
                        .subtitle(vehicle.getVehicleName())
                        .routePath("/vehicles/" + vehicle.getVehicleId())
                        .build()));
        return AdminGlobalSearchResponse.builder()
                .keyword(normalized)
                .items(items.stream().limit(limit).toList())
                .build();
    }

    private Long parseNumericId(String keyword) {
        try {
            return Long.parseLong(keyword);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
