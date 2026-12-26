package com.fsd.order.service;

public interface OrderStateService {

    void markDispatched(Long orderId, Long dispatchTaskId);

    void revertToWaitingDispatch(Long orderId);

    void markInProgress(Long orderId);

    void markCompleted(Long orderId);

    void markFailed(Long orderId, String failReason);

    void markCancelled(Long orderId);

    void bumpPriorityToUrgent(Long orderId);
}
