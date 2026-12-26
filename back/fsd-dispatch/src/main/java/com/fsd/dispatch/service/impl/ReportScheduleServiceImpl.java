package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.ReportScheduleEntity;
import com.fsd.dispatch.mapper.ReportScheduleMapper;
import com.fsd.dispatch.service.ReportScheduleService;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ReportScheduleServiceImpl implements ReportScheduleService {

    private final ReportScheduleMapper reportScheduleMapper;

    public ReportScheduleServiceImpl(ReportScheduleMapper reportScheduleMapper) {
        this.reportScheduleMapper = reportScheduleMapper;
    }

    @Override
    public List<ScheduleView> list(Long parkId) {
        LambdaQueryWrapper<ReportScheduleEntity> query = new LambdaQueryWrapper<ReportScheduleEntity>()
                .eq(parkId != null, ReportScheduleEntity::getParkId, parkId);
        if (parkId != null) {
            query.orderByDesc(ReportScheduleEntity::getUpdatedAt);
        }
        return reportScheduleMapper.selectList(query).stream().map(this::toView).toList();
    }

    @Override
    @Transactional
    public ScheduleView upsert(UpsertCommand command, Long scopeParkId) {
        ReportScheduleEntity entity;
        if (command.id() == null) {
            entity = new ReportScheduleEntity();
            entity.setCreatedAt(LocalDateTime.now());
        } else {
            entity = reportScheduleMapper.selectById(command.id());
            if (entity == null) {
                throw new BusinessException("SCHEDULE_NOT_FOUND", "定时任务不存在");
            }
            if (scopeParkId != null && !scopeParkId.equals(entity.getParkId())) {
                throw new BusinessException("PARK_SCOPE_DENIED", "定时任务不属于当前园区");
            }
        }
        if (scopeParkId != null && !scopeParkId.equals(command.parkId())) {
            throw new BusinessException("PARK_SCOPE_DENIED", "定时任务园区必须与当前园区一致");
        }
        entity.setParkId(command.parkId());
        entity.setCronExpression(command.cronExpression());
        entity.setRecipients(command.recipients());
        entity.setEnabled(Boolean.TRUE.equals(command.enabled()) ? 1 : 0);
        entity.setUpdatedAt(LocalDateTime.now());
        if (command.id() == null) {
            reportScheduleMapper.insert(entity);
        } else {
            reportScheduleMapper.updateById(entity);
        }
        return toView(entity);
    }

    @Override
    @Transactional
    public void delete(Long id, Long scopeParkId) {
        if (scopeParkId != null) {
            ReportScheduleEntity entity = reportScheduleMapper.selectById(id);
            if (entity == null) {
                throw new BusinessException("SCHEDULE_NOT_FOUND", "定时任务不存在");
            }
            if (!scopeParkId.equals(entity.getParkId())) {
                throw new BusinessException("PARK_SCOPE_DENIED", "定时任务不属于当前园区");
            }
        }
        reportScheduleMapper.deleteById(id);
    }

    @Override
    public List<ScheduleView> listEnabled() {
        return reportScheduleMapper.selectList(new LambdaQueryWrapper<ReportScheduleEntity>()
                        .eq(ReportScheduleEntity::getEnabled, 1))
                .stream()
                .map(this::toView)
                .toList();
    }

    @Override
    public void markSent(Long id, LocalDateTime sentAt) {
        ReportScheduleEntity entity = reportScheduleMapper.selectById(id);
        if (entity == null) {
            return;
        }
        entity.setLastSentAt(sentAt);
        reportScheduleMapper.updateById(entity);
    }

    private ScheduleView toView(ReportScheduleEntity entity) {
        return new ScheduleView(
                entity.getId(),
                entity.getParkId(),
                entity.getCronExpression(),
                entity.getRecipients(),
                entity.getEnabled() != null && entity.getEnabled() == 1,
                entity.getLastSentAt());
    }
}
