package com.fsd.order.service.impl;

import com.fsd.common.exception.BusinessException;
import com.fsd.order.entity.OrderEntity;
import com.fsd.order.mapper.OrderMapper;
import com.fsd.order.service.OrderQueryService;
import com.fsd.order.vo.OrderDetailResponse;
import org.springframework.stereotype.Service;

@Service
public class OrderQueryServiceImpl implements OrderQueryService {

    private final OrderMapper orderMapper;

    public OrderQueryServiceImpl(OrderMapper orderMapper) {
        this.orderMapper = orderMapper;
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
}
