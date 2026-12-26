package com.fsd.order.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.common.exception.BusinessException;
import com.fsd.common.model.PageResponse;
import com.fsd.order.dto.OrderSnapshot;
import com.fsd.order.entity.OrderEntity;
import com.fsd.order.mapper.OrderMapper;
import com.fsd.order.service.OrderQueryService;
import com.fsd.order.vo.OrderDetailResponse;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class OrderQueryServiceImpl implements OrderQueryService {

    private final OrderMapper orderMapper;

    public OrderQueryServiceImpl(OrderMapper orderMapper) {
        this.orderMapper = orderMapper;
    }

    @Override
    public OrderSnapshot getOrder(Long orderId) {
        OrderEntity order = orderMapper.selectById(orderId);
        if (order == null || Integer.valueOf(1).equals(order.getDeleted())) {
            throw new BusinessException("ORDER_NOT_FOUND", "Order not found");
        }
        return snapshot(order);
    }

    @Override
    public OrderSnapshot findTrackedOrder(Long orderId) {
        OrderEntity order = orderId == null ? null : orderMapper.selectById(orderId);
        if (order == null || (order.getDeleted() != null && order.getDeleted() != 0)) {
            return null;
        }
        return snapshot(order);
    }

    @Override
    public List<OrderSnapshot> recentOrders(int limit, LocalDateTime terminalUpdatedSince) {
        if (limit <= 0) {
            return List.of();
        }
        var query = new LambdaQueryWrapper<OrderEntity>().eq(OrderEntity::getDeleted, 0);
        if (terminalUpdatedSince != null) {
            query.and(condition -> condition.notIn(OrderEntity::getStatus, OrderSnapshot.TERMINAL_STATUSES)
                    .or().ge(OrderEntity::getUpdatedAt, terminalUpdatedSince));
        }
        return orderMapper.selectList(query.orderByDesc(OrderEntity::getId).last("LIMIT " + limit))
                .stream().map(OrderQueryServiceImpl::snapshot).toList();
    }

    @Override
    public long countActiveOrders(Long parkId) {
        return orderMapper.selectCount(new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getParkId, parkId)
                .eq(OrderEntity::getDeleted, 0)
                .notIn(OrderEntity::getStatus, OrderSnapshot.TERMINAL_STATUSES));
    }

    @Override
    public PageResponse<OrderSnapshot> pageClientOrders(String clientId, Long parkId, int page, int size) {
        var orders = orderMapper.selectPage(new Page<>(page, size), new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getDeleted, 0)
                .eq(OrderEntity::getCreatedBy, clientId)
                .eq(parkId != null, OrderEntity::getParkId, parkId)
                .orderByDesc(OrderEntity::getId));
        return PageResponse.<OrderSnapshot>builder()
                .pageNo(page)
                .pageSize(size)
                .total(orders.getTotal())
                .records(orders.getRecords().stream().map(OrderQueryServiceImpl::snapshot).toList())
                .build();
    }

    @Override
    public List<Long> orderIdsOnRoute(Long routeId) {
        return orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                        .select(OrderEntity::getId)
                        .eq(OrderEntity::getDeleted, 0)
                        .eq(OrderEntity::getRouteId, routeId))
                .stream().map(OrderEntity::getId).toList();
    }

    @Override
    public List<Long> orderIdsAtStation(Long stationId) {
        return orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                        .select(OrderEntity::getId)
                        .eq(OrderEntity::getDeleted, 0)
                        .and(query -> query.eq(OrderEntity::getPickupPointId, stationId)
                                .or().eq(OrderEntity::getDropoffPointId, stationId)))
                .stream().map(OrderEntity::getId).toList();
    }

    @Override
    public Long findHistoricalParkId(Long orderId) {
        OrderEntity order = orderId == null ? null : orderMapper.selectById(orderId);
        return order == null ? null : order.getParkId();
    }

    private static OrderSnapshot snapshot(OrderEntity order) {
        OrderSnapshot snapshot = new OrderSnapshot();
        snapshot.setId(order.getId());
        snapshot.setOrderNo(order.getOrderNo());
        snapshot.setParkId(order.getParkId());
        snapshot.setRouteId(order.getRouteId());
        snapshot.setPickupPointId(order.getPickupPointId());
        snapshot.setDropoffPointId(order.getDropoffPointId());
        snapshot.setPriority(order.getPriority());
        snapshot.setWeight(order.getWeight());
        snapshot.setStatus(order.getStatus());
        snapshot.setDispatchTaskId(order.getDispatchTaskId());
        snapshot.setUpdatedAt(order.getUpdatedAt());
        return snapshot;
    }

    @Override
    public OrderDetailResponse getOrderDetail(Long id) {
        OrderDetailResponse detail = findOrderDetail(id);
        if (detail == null) {
            throw new BusinessException("ORDER_NOT_FOUND", "Order not found");
        }
        return detail;
    }

    @Override
    public OrderDetailResponse findOrderDetail(Long id) {
        if (id == null) {
            return null;
        }
        OrderEntity orderEntity = orderMapper.selectById(id);
        if (orderEntity == null || Integer.valueOf(1).equals(orderEntity.getDeleted())) {
            return null;
        }

        return OrderDetailResponse.builder()
                .orderId(orderEntity.getId())
                .parkId(orderEntity.getParkId())
                .pickupNodeCode(orderEntity.getPickupNodeCode())
                .orderNo(orderEntity.getOrderNo())
                .externalOrderNo(orderEntity.getExternalOrderNo())
                .sourceType(orderEntity.getSourceType())
                .bizType(orderEntity.getBizType())
                .pickupPointId(orderEntity.getPickupPointId())
                .dropoffPointId(orderEntity.getDropoffPointId())
                .weight(orderEntity.getWeight())
                .priority(orderEntity.getPriority())
                .status(orderEntity.getStatus())
                .dispatchTaskId(orderEntity.getDispatchTaskId())
                .remark(orderEntity.getRemark())
                .createdAt(orderEntity.getCreatedAt())
                .updatedAt(orderEntity.getUpdatedAt())
                .build();
    }

    @Override
    public Long findParkId(Long id) {
        if (id == null) {
            return null;
        }
        OrderEntity orderEntity = orderMapper.selectById(id);
        if (orderEntity == null || Integer.valueOf(1).equals(orderEntity.getDeleted())) {
            return null;
        }
        return orderEntity.getParkId();
    }

    @Override
    public OrderCreation findOrderCreation(Long id) {
        OrderEntity order = id == null ? null : orderMapper.selectById(id);
        return order == null ? null : new OrderCreation(order.getCreatedAt(), order.getStatus(), order.getSourceType());
    }

    @Override
    public Map<Long, DispatchOrder> findDispatchOrders(Collection<Long> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) {
            return Map.of();
        }
        var orders = orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                .select(OrderEntity::getId, OrderEntity::getParkId, OrderEntity::getPriority, OrderEntity::getRouteId)
                .in(OrderEntity::getId, orderIds)
                .eq(OrderEntity::getDeleted, 0));
        Map<Long, DispatchOrder> result = new HashMap<>();
        for (OrderEntity order : orders) {
            result.put(order.getId(), new DispatchOrder(order.getParkId(), order.getPriority(), order.getRouteId()));
        }
        return result;
    }
}
