package com.fsd.order.service;

import com.fsd.order.vo.OrderDetailResponse;

public interface OrderQueryService {

    OrderDetailResponse getOrderDetail(Long id);

    OrderDetailResponse findOrderDetail(Long id);

    /** Returns the owning park ID for an active order, or null when the order is absent. */
    Long findParkId(Long id);
}
