package com.fsd.admin.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.admin.service.TaskPriorityAdminService;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.order.service.OrderStateService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TaskPriorityAdminServiceImpl implements TaskPriorityAdminService {

    private final DispatchTaskMapper dispatchTaskMapper;
    private final OrderStateService orderStateService;

    public TaskPriorityAdminServiceImpl(DispatchTaskMapper dispatchTaskMapper, OrderStateService orderStateService) {
        this.dispatchTaskMapper = dispatchTaskMapper;
        this.orderStateService = orderStateService;
    }

    @Override
    @Transactional
    public void bumpTaskPriority(Long taskId) {
        DispatchTaskEntity task = dispatchTaskMapper.selectOne(new LambdaQueryWrapper<DispatchTaskEntity>()
                .eq(DispatchTaskEntity::getId, taskId)
                .eq(DispatchTaskEntity::getDeleted, 0));
        if (task == null) {
            throw new BusinessException("DISPATCH_TASK_NOT_FOUND", "任务不存在");
        }
        orderStateService.bumpPriorityToUrgent(task.getOrderId());
    }
}
