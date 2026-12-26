package com.fsd.order.service;

import com.fsd.common.model.PageResponse;
import com.fsd.order.dto.OrderSnapshot;
import com.fsd.order.vo.OrderDetailResponse;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface OrderQueryService {

    OrderSnapshot getOrder(Long orderId);

    OrderSnapshot findTrackedOrder(Long orderId);

    /** 按主键倒序取候选。指定时间下界时，仅对终态订单应用该下界。 */
    List<OrderSnapshot> recentOrders(int limit, LocalDateTime terminalUpdatedSince);

    long countActiveOrders(Long parkId);

    PageResponse<OrderSnapshot> pageClientOrders(String clientId, Long parkId, int page, int size);

    List<Long> orderIdsOnRoute(Long routeId);

    List<Long> orderIdsAtStation(Long stationId);

    /** 历史事件需要保留已删除订单的园区归属。 */
    Long findHistoricalParkId(Long orderId);

    OrderDetailResponse getOrderDetail(Long id);

    OrderDetailResponse findOrderDetail(Long id);

    /** Returns the owning park ID for an active order, or null when the order is absent. */
    Long findParkId(Long id);

    /** 任务时间线保留历史订单的创建事件。 */
    OrderCreation findOrderCreation(Long id);

    /** 批量读取未删除订单的园区、优先级与路线。 */
    Map<Long, DispatchOrder> findDispatchOrders(Collection<Long> orderIds);

    record OrderCreation(LocalDateTime createdAt, String status, String sourceType) {}

    record DispatchOrder(Long parkId, String priority, Long routeId) {}
}
