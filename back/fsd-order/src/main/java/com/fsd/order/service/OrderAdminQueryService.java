package com.fsd.order.service;

import com.fsd.order.vo.OrderAdminListItemResponse;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface OrderAdminQueryService {

    List<OrderAdminListItemResponse> listOrders();

    List<OrderAdminListItemResponse> searchOrders(String keyword, Long numericId, Long parkId, int limit);

    List<OrderAdminListItemResponse> findOrdersByIds(Collection<Long> orderIds);

    List<OrderAdminListItemResponse> listOrdersSince(LocalDateTime start, Long parkId);

    List<OrderAdminListItemResponse> listOrdersBetween(LocalDateTime start, LocalDateTime end, Long parkId);

    default List<OrderAdminListItemResponse> listOrders(Long parkId) {
        return listOrders().stream()
                .filter(order -> parkId == null || parkId.equals(order.getParkId()))
                .toList();
    }
}
