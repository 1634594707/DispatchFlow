package com.fsd.order.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.order.entity.OrderEntity;
import com.fsd.order.mapper.OrderMapper;
import com.fsd.order.service.OrderAdminQueryService;
import com.fsd.order.vo.OrderAdminListItemResponse;
import java.util.List;
import java.util.Collection;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;

@Service
public class OrderAdminQueryServiceImpl implements OrderAdminQueryService {

    private final OrderMapper orderMapper;

    public OrderAdminQueryServiceImpl(OrderMapper orderMapper) {
        this.orderMapper = orderMapper;
    }

    @Override
    public List<OrderAdminListItemResponse> listOrders() {
        return orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                        .eq(OrderEntity::getDeleted, 0)
                        .orderByDesc(OrderEntity::getCreatedAt))
                .stream()
                .map(this::toAdminListItem)
                .toList();
    }

    @Override
    public List<OrderAdminListItemResponse> listOrders(Long parkId) {
        LambdaQueryWrapper<OrderEntity> wrapper = new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getDeleted, 0)
                .orderByDesc(OrderEntity::getCreatedAt);
        if (parkId != null) {
            wrapper.eq(OrderEntity::getParkId, parkId);
        }
        return orderMapper.selectList(wrapper).stream()
                .map(this::toAdminListItem)
                .toList();
    }

    @Override
    public List<OrderAdminListItemResponse> searchOrders(String keyword, Long numericId, Long parkId, int limit) {
        LambdaQueryWrapper<OrderEntity> wrapper = new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getDeleted, 0)
                .and(query -> query.like(OrderEntity::getOrderNo, keyword)
                        .or()
                        .eq(numericId != null, OrderEntity::getId, numericId))
                .orderByDesc(OrderEntity::getId);
        if (parkId != null) {
            wrapper.eq(OrderEntity::getParkId, parkId);
        }
        return orderMapper.selectPage(new Page<>(1, limit), wrapper).getRecords().stream()
                .map(this::toAdminListItem)
                .toList();
    }

    @Override
    public List<OrderAdminListItemResponse> findOrdersByIds(Collection<Long> orderIds) {
        if (orderIds == null || orderIds.isEmpty()) {
            return List.of();
        }
        return orderMapper.selectList(new LambdaQueryWrapper<OrderEntity>()
                        .in(OrderEntity::getId, orderIds)
                        .eq(OrderEntity::getDeleted, 0))
                .stream()
                .map(this::toAdminListItem)
                .toList();
    }

    @Override
    public List<OrderAdminListItemResponse> listOrdersSince(LocalDateTime start, Long parkId) {
        LambdaQueryWrapper<OrderEntity> wrapper = new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getDeleted, 0)
                .ge(start != null, OrderEntity::getCreatedAt, start)
                .orderByAsc(OrderEntity::getCreatedAt);
        if (parkId != null) {
            wrapper.eq(OrderEntity::getParkId, parkId);
        }
        return orderMapper.selectList(wrapper).stream().map(this::toAdminListItem).toList();
    }

    @Override
    public List<OrderAdminListItemResponse> listOrdersBetween(LocalDateTime start, LocalDateTime end, Long parkId) {
        LambdaQueryWrapper<OrderEntity> wrapper = new LambdaQueryWrapper<OrderEntity>()
                .eq(OrderEntity::getDeleted, 0)
                .ge(OrderEntity::getCreatedAt, start)
                .lt(OrderEntity::getCreatedAt, end);
        if (parkId != null) {
            wrapper.eq(OrderEntity::getParkId, parkId);
        }
        return orderMapper.selectList(wrapper).stream().map(this::toAdminListItem).toList();
    }

    private OrderAdminListItemResponse toAdminListItem(OrderEntity order) {
        return OrderAdminListItemResponse.builder()
                .orderId(order.getId())
                .orderNo(order.getOrderNo())
                .externalOrderNo(order.getExternalOrderNo())
                .status(order.getStatus())
                .weight(order.getWeight())
                .priority(order.getPriority())
                .dispatchTaskId(order.getDispatchTaskId())
                .parkId(order.getParkId())
                .pickupPointId(order.getPickupPointId())
                .dropoffPointId(order.getDropoffPointId())
                .pickupNodeCode(order.getPickupNodeCode())
                .createdAt(order.getCreatedAt())
                .updatedAt(order.getUpdatedAt())
                .build();
    }
}
