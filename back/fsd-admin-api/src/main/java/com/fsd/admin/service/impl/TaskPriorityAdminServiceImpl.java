package com.fsd.admin.service.impl;

import com.fsd.admin.service.TaskPriorityAdminService;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.service.DispatchAdminQueryService;
import com.fsd.dispatch.vo.DispatchTaskListItemResponse;
import com.fsd.order.service.OrderStateService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskPriorityAdminServiceImpl implements TaskPriorityAdminService {

    private final DispatchAdminQueryService dispatchQueryService;
    private final OrderStateService orderStateService;

    public TaskPriorityAdminServiceImpl(DispatchAdminQueryService dispatchQueryService, OrderStateService orderStateService) {
        this.dispatchQueryService = dispatchQueryService;
        this.orderStateService = orderStateService;
    }

    @Override
    @Transactional
    public void bumpTaskPriority(Long taskId) {
        DispatchTaskListItemResponse task = dispatchQueryService.findActiveTask(taskId);
        if (task == null) {
            throw new BusinessException("DISPATCH_TASK_NOT_FOUND", "任务不存在");
        }
        orderStateService.bumpPriorityToUrgent(task.getOrderId());
    }
}
