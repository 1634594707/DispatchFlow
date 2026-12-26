package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.dispatch.entity.DispatchEventOutboxEntity;
import com.fsd.dispatch.mapper.DispatchEventOutboxMapper;
import com.fsd.dispatch.service.DispatchOutboxHealthService;
import org.springframework.stereotype.Service;

@Service
public class DispatchOutboxHealthServiceImpl implements DispatchOutboxHealthService {

    private final DispatchEventOutboxMapper outboxMapper;

    public DispatchOutboxHealthServiceImpl(DispatchEventOutboxMapper outboxMapper) {
        this.outboxMapper = outboxMapper;
    }

    @Override
    public OutboxCounts counts() {
        long pending = outboxMapper.selectCount(new LambdaQueryWrapper<DispatchEventOutboxEntity>()
                .eq(DispatchEventOutboxEntity::getStatus, "PENDING"));
        long failed = outboxMapper.selectCount(new LambdaQueryWrapper<DispatchEventOutboxEntity>()
                .eq(DispatchEventOutboxEntity::getStatus, "FAILED"));
        return new OutboxCounts(pending, failed);
    }
}
