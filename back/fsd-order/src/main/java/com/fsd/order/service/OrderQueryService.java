package com.fsd.order.service;

import com.fsd.common.model.PageResponse;
import com.fsd.order.dto.OrderSnapshot;
import com.fsd.order.vo.OrderDetailResponse;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface OrderQueryService {

    String STATUS_GROUP_ALL = "ALL";
    String STATUS_GROUP_ACTIVE = "ACTIVE";
    String STATUS_GROUP_COMPLETED = "COMPLETED";
    String STATUS_GROUP_FAILED = "FAILED";
    String STATUS_GROUP_CANCELLED = "CANCELLED";

    /** 个人订单历史查询条件：先筛选再分页，标签数量与分页同口径。 */
    record ClientOrderQuery(String clientId, Long parkId, String statusGroup, String keyword, String date) {
    }

    OrderSnapshot getOrder(Long orderId);

    OrderSnapshot findTrackedOrder(Long orderId);

    /** 按主键倒序取候选。指定时间下界时，仅对终态订单应用该下界。 */
    List<OrderSnapshot> recentOrders(int limit, LocalDateTime terminalUpdatedSince);

    /** 紧急优先级（P0/P1）订单 ID：供派车任务池筛选，避免调度模块直接读 t_order。 */
    List<Long> findUrgentOrderIds();

    long countActiveOrders(Long parkId);

    default PageResponse<OrderSnapshot> pageClientOrders(String clientId, Long parkId, int page, int size) {
        return pageClientOrders(new ClientOrderQuery(clientId, parkId, STATUS_GROUP_ALL, null, null), page, size);
    }

    PageResponse<OrderSnapshot> pageClientOrders(ClientOrderQuery query, int page, int size);

    /** 个人历史各状态档的完整数量（与分页筛选同口径，不受当前页影响）。 */
    Map<String, Long> countClientOrderStatusGroups(ClientOrderQuery query);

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
