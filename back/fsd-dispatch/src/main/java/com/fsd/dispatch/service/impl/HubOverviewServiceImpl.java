package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.common.enums.StationType;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.entity.StationEntity;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.dispatch.mapper.StationMapper;
import com.fsd.dispatch.service.HubCapacityService;
import com.fsd.dispatch.service.HubOverviewService;
import com.fsd.order.service.OrderAdminQueryService;
import com.fsd.order.vo.OrderAdminListItemResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class HubOverviewServiceImpl implements HubOverviewService {

    private static final Set<String> HUB_TYPES = Set.of(
            StationType.HUB.name(), StationType.BUFFER.name(), StationType.MOTHERSHIP.name());
    private static final Set<String> QUEUED_STATUSES = Set.of("PENDING", "MANUAL_PENDING");

    private final StationMapper stationMapper;
    private final HubCapacityService hubCapacityService;
    private final OrderAdminQueryService orderAdminQueryService;
    private final DispatchTaskMapper dispatchTaskMapper;

    public HubOverviewServiceImpl(StationMapper stationMapper, HubCapacityService hubCapacityService,
                                  OrderAdminQueryService orderAdminQueryService, DispatchTaskMapper dispatchTaskMapper) {
        this.stationMapper = stationMapper;
        this.hubCapacityService = hubCapacityService;
        this.orderAdminQueryService = orderAdminQueryService;
        this.dispatchTaskMapper = dispatchTaskMapper;
    }

    @Override
    public Overview getHubOverview(Long parkId) {
        List<StationEntity> hubs = stationMapper.selectList(new LambdaQueryWrapper<StationEntity>()
                .eq(StationEntity::getDeleted, 0)
                .eq(StationEntity::getStatus, "ACTIVE")
                .eq(parkId != null, StationEntity::getParkId, parkId)
                .in(StationEntity::getStationType, HUB_TYPES)
                .orderByAsc(StationEntity::getSortOrder));
        List<HubStatus> statuses = hubs.stream().map(station -> {
            int occupancy = hubCapacityService.countOccupancy(station.getId());
            Integer limit = station.getCapacityLimit();
            boolean full = limit != null && limit > 0 && occupancy >= limit;
            return new HubStatus(station.getId(), station.getStationCode(), station.getStationName(),
                    station.getStationType(), limit, occupancy, full);
        }).toList();
        if (statuses.isEmpty()) {
            return new Overview(statuses, List.of());
        }
        Map<Long, HubStatus> byId = statuses.stream()
                .collect(Collectors.toMap(HubStatus::stationId, Function.identity()));
        List<DispatchTaskEntity> queuedTasks = dispatchTaskMapper.selectList(new LambdaQueryWrapper<DispatchTaskEntity>()
                .eq(DispatchTaskEntity::getDeleted, 0)
                .in(DispatchTaskEntity::getStatus, QUEUED_STATUSES)
                .orderByAsc(DispatchTaskEntity::getCreatedAt));
        Map<Long, OrderAdminListItemResponse> orders = loadOrders(queuedTasks);
        List<QueuedTask> queued = new ArrayList<>();
        for (DispatchTaskEntity task : queuedTasks) {
            if (task.getOrderId() == null) {
                continue;
            }
            OrderAdminListItemResponse order = orders.get(task.getOrderId());
            if (order == null) {
                continue;
            }
            HubStatus hub = byId.get(resolveHubStationId(order, byId.keySet()));
            if (hub != null) {
                queued.add(new QueuedTask(task.getId(), task.getTaskNo(), order.getOrderId(), task.getStatus(),
                        hub.stationId(), hub.stationName(), !hub.full()));
            }
        }
        return new Overview(statuses, queued);
    }

    private Map<Long, OrderAdminListItemResponse> loadOrders(List<DispatchTaskEntity> tasks) {
        List<Long> orderIds = tasks.stream().map(DispatchTaskEntity::getOrderId).filter(Objects::nonNull).distinct().toList();
        if (orderIds.isEmpty()) {
            return Map.of();
        }
        return orderAdminQueryService.findOrdersByIds(orderIds)
                .stream()
                .collect(Collectors.toMap(OrderAdminListItemResponse::getOrderId, Function.identity(), (a, b) -> a));
    }

    private Long resolveHubStationId(OrderAdminListItemResponse order, Set<Long> hubStationIds) {
        if (hubStationIds.contains(order.getDropoffPointId())) {
            return order.getDropoffPointId();
        }
        if (hubStationIds.contains(order.getPickupPointId())) {
            return order.getPickupPointId();
        }
        return null;
    }
}
