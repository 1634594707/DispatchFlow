package com.fsd.order.service;

import com.fsd.order.entity.OrderEntity;

public interface OrderStateService {

    OrderEntity getOrder(Long orderId);

    void markDispatched(Long orderId, Long dispatchTaskId);

    void revertToWaitingDispatch(Long orderId);

    void markInProgress(Long orderId);

    void markCompleted(Long orderId);

    void markFailed(Long orderId, String failReason);

    void markCancelled(Long orderId);

    void bumpPriorityToUrgent(Long orderId);
}
