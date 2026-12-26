package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.common.enums.ExceptionSeverity;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.dto.DispatchExceptionResolveRequest;
import com.fsd.dispatch.entity.DispatchExceptionRecordEntity;
import com.fsd.dispatch.event.DispatchEventPublisher;
import com.fsd.dispatch.event.DispatchEventType;
import com.fsd.dispatch.mapper.DispatchExceptionRecordMapper;
import com.fsd.order.service.OrderQueryService;
import com.fsd.vehicle.dto.FleetVehicle;
import com.fsd.vehicle.service.FleetVehicleQueryService;
import com.fsd.dispatch.service.DispatchExceptionService;
import com.fsd.dispatch.service.DispatchTaskOperateLogService;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DispatchExceptionServiceImpl implements DispatchExceptionService {

    private static final Set<String> ALLOWED_ACTIONS = Set.of(
            "REASSIGN", "MARK_FAILED", "CLOSE", "VEHICLE_OFFLINE", "AUTO_RESOLVED");

    /**
     * ALG-14 fix: when an open exception's aggregate count crosses this threshold, the
     * severity is escalated to CRITICAL and a fresh EXCEPTION_OPEN event is republished
     * so operators are alerted instead of the failures being silently deduped away.
     */
    private static final int ESCALATION_AGG_THRESHOLD = 5;

    private final DispatchExceptionRecordMapper exceptionRecordMapper;
    private final DispatchEventPublisher eventPublisher;
    private final DispatchTaskOperateLogService operateLogService;
    private final OrderQueryService orderQueryService;
    private final FleetVehicleQueryService fleetQueryService;

    public DispatchExceptionServiceImpl(DispatchExceptionRecordMapper exceptionRecordMapper,
                                        DispatchEventPublisher eventPublisher,
                                        DispatchTaskOperateLogService operateLogService) {
        this(exceptionRecordMapper, eventPublisher, operateLogService, null, null);
    }

    /** 主构造器：Spring 注入入口（路线图 8.1 全量上下文启动依赖唯一确定构造器）。 */
    @Autowired
    public DispatchExceptionServiceImpl(DispatchExceptionRecordMapper exceptionRecordMapper,
                                        DispatchEventPublisher eventPublisher,
                                        DispatchTaskOperateLogService operateLogService,
                                        OrderQueryService orderQueryService,
                                        FleetVehicleQueryService fleetQueryService) {
        this.exceptionRecordMapper = exceptionRecordMapper;
        this.eventPublisher = eventPublisher;
        this.operateLogService = operateLogService;
        this.orderQueryService = orderQueryService;
        this.fleetQueryService = fleetQueryService;
    }

    @Override
    @Transactional
    public void recordException(Long taskId, Long orderId, Long vehicleId, String exceptionType, String exceptionMsg) {
        recordException(taskId, orderId, vehicleId, exceptionType, exceptionMsg, ExceptionSeverity.WARN.name());
    }

    @Override
    @Transactional
    public void recordException(Long taskId, Long orderId, Long vehicleId, String exceptionType, String exceptionMsg,
                                String severity) {
        if (ExceptionSeverity.INFO.name().equals(severity)) {
            return;
        }
        DispatchExceptionRecordEntity existing = findOpenException(taskId, null, exceptionType);
        if (existing != null) {
            if (existing.getId() != null) {
                existing.setAggCount(existing.getAggCount() == null ? 2 : existing.getAggCount() + 1);
                existing.setOccurTime(LocalDateTime.now());
                existing.setExceptionMsg(exceptionMsg);
                // ALG-14 fix: escalate severity once the aggregate count crosses the
                // threshold so repeated failures are surfaced instead of silently merged.
                boolean escalated = maybeEscalate(existing);
                exceptionRecordMapper.updateById(existing);
                if (escalated) {
                    eventPublisher.publish(DispatchEventType.EXCEPTION_OPEN,
                            String.valueOf(existing.getId()), buildPayload(existing));
                }
            }
            return;
        }
        DispatchExceptionRecordEntity entity = new DispatchExceptionRecordEntity();
        entity.setTaskId(taskId);
        entity.setOrderId(orderId);
        entity.setVehicleId(vehicleId);
        entity.setExceptionType(exceptionType);
        entity.setExceptionStatus("OPEN");
        entity.setExceptionMsg(exceptionMsg);
        entity.setSeverity(severity);
        entity.setOccurTime(LocalDateTime.now());
        entity.setAggCount(1);
        exceptionRecordMapper.insert(entity);
        eventPublisher.publish(DispatchEventType.EXCEPTION_OPEN, String.valueOf(entity.getId()), buildPayload(entity));
    }

    @Override
    @Transactional
    public void recordVehicleException(Long vehicleId, String exceptionType, String exceptionMsg) {
        DispatchExceptionRecordEntity existing = findOpenException(null, vehicleId, exceptionType);
        if (existing != null) {
            if (existing.getId() != null) {
                existing.setAggCount(existing.getAggCount() == null ? 2 : existing.getAggCount() + 1);
                existing.setOccurTime(LocalDateTime.now());
                existing.setExceptionMsg(exceptionMsg);
                boolean escalated = maybeEscalate(existing);
                exceptionRecordMapper.updateById(existing);
                if (escalated) {
                    eventPublisher.publish(DispatchEventType.EXCEPTION_OPEN,
                            String.valueOf(existing.getId()), buildPayload(existing));
                }
            }
            return;
        }
        DispatchExceptionRecordEntity entity = new DispatchExceptionRecordEntity();
        entity.setVehicleId(vehicleId);
        entity.setExceptionType(exceptionType);
        entity.setExceptionStatus("OPEN");
        entity.setExceptionMsg(exceptionMsg);
        entity.setSeverity(ExceptionSeverity.WARN.name());
        entity.setOccurTime(LocalDateTime.now());
        entity.setAggCount(1);
        exceptionRecordMapper.insert(entity);
        eventPublisher.publish(DispatchEventType.EXCEPTION_OPEN, String.valueOf(entity.getId()), buildPayload(entity));
    }

    /**
     * ALG-14: bump severity to CRITICAL when the aggregate count crosses the threshold.
     * Returns true if severity was escalated (so the caller can re-publish the event).
     */
    private boolean maybeEscalate(DispatchExceptionRecordEntity entity) {
        int count = entity.getAggCount() == null ? 0 : entity.getAggCount();
        if (count < ESCALATION_AGG_THRESHOLD) {
            return false;
        }
        String current = entity.getSeverity();
        if (ExceptionSeverity.CRITICAL.name().equals(current)) {
            return false;
        }
        entity.setSeverity(ExceptionSeverity.CRITICAL.name());
        return true;
    }

    @Override
    @Transactional
    public void resolveException(Long exceptionId, DispatchExceptionResolveRequest request) {
        validateAction(request.getAction());
        DispatchExceptionRecordEntity entity = exceptionRecordMapper.lockById(exceptionId);
        if (entity == null) {
            throw new BusinessException("DISPATCH_EXCEPTION_NOT_FOUND", "Dispatch exception not found");
        }
        if (request.getParkId() != null && !request.getParkId().equals(resolveParkId(entity))) {
            throw new BusinessException("PARK_SCOPE_DENIED", "记录不属于当前园区");
        }
        if (!"OPEN".equals(entity.getExceptionStatus())) {
            throw new BusinessException("DISPATCH_EXCEPTION_ALREADY_RESOLVED", "Dispatch exception already resolved");
        }
        markResolved(entity, request.getResolverId(), request.getAction(), request.getRemark());
    }

    @Override
    @Transactional
    public void resolveExceptions(java.util.List<Long> exceptionIds, DispatchExceptionResolveRequest request) {
        validateAction(request.getAction());
        if (exceptionIds == null || exceptionIds.isEmpty()) {
            return;
        }
        for (Long id : exceptionIds.stream().distinct().toList()) {
            resolveException(id, request);
        }
    }

    private Long resolveParkId(DispatchExceptionRecordEntity entity) {
        if (entity.getOrderId() != null) return orderQueryService.findParkId(entity.getOrderId());
        if (entity.getVehicleId() == null) return null;
        FleetVehicle vehicle = fleetQueryService.findMonitored(entity.getVehicleId());
        return vehicle == null ? null : vehicle.getParkId();
    }

    @Override
    public DispatchExceptionRecordEntity getException(Long exceptionId) {
        DispatchExceptionRecordEntity entity = exceptionRecordMapper.lockById(exceptionId);
        if (entity == null) {
            throw new BusinessException("DISPATCH_EXCEPTION_NOT_FOUND", "Dispatch exception not found");
        }
        return entity;
    }

    @Override
    @Transactional
    public void resolveOpenExceptionsForTask(Long taskId, String resolverId, String remark) {
        if (taskId == null) {
            return;
        }
        List<DispatchExceptionRecordEntity> openExceptions = listOpenExceptionsByTaskId(taskId);
        for (DispatchExceptionRecordEntity entity : openExceptions) {
            markResolved(entity, resolverId, "AUTO_RESOLVED", remark);
        }
    }

    @Override
    public List<DispatchExceptionRecordEntity> listOpenExceptions() {
        return listOpenExceptions(null, 0);
    }

    @Override
    public List<DispatchExceptionRecordEntity> listOpenExceptions(Long parkId, int limit) {
        return exceptionRecordMapper.selectOpen(parkId, limit);
    }

    @Override
    public long countOpenExceptions(Long parkId) {
        return exceptionRecordMapper.countOpen(parkId);
    }

    @Override
    public List<DispatchExceptionRecordEntity> listOpenExceptionsByTaskId(Long taskId) {
        return exceptionRecordMapper.selectList(new LambdaQueryWrapper<DispatchExceptionRecordEntity>()
                .eq(DispatchExceptionRecordEntity::getTaskId, taskId)
                .eq(DispatchExceptionRecordEntity::getExceptionStatus, "OPEN")
                .orderByDesc(DispatchExceptionRecordEntity::getOccurTime));
    }

    @Override
    @Transactional
    public int escalateStaleOpenExceptions(LocalDateTime threshold, int adminCount) {
        List<DispatchExceptionRecordEntity> stale = exceptionRecordMapper.selectList(
                new LambdaQueryWrapper<DispatchExceptionRecordEntity>()
                        .eq(DispatchExceptionRecordEntity::getExceptionStatus, "OPEN")
                        .isNull(DispatchExceptionRecordEntity::getEscalatedAt)
                        .lt(DispatchExceptionRecordEntity::getOccurTime, threshold));
        LocalDateTime escalatedAt = LocalDateTime.now();
        for (DispatchExceptionRecordEntity record : stale) {
            record.setEscalatedAt(escalatedAt);
            exceptionRecordMapper.updateById(record);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("exceptionId", record.getId());
            payload.put("exceptionType", record.getExceptionType());
            payload.put("message", record.getExceptionMsg());
            payload.put("adminCount", adminCount);
            eventPublisher.publish(DispatchEventType.EXCEPTION_ESCALATED, String.valueOf(record.getId()), payload);
        }
        return stale.size();
    }

    private void markResolved(DispatchExceptionRecordEntity entity, String resolverId, String action, String remark) {
        entity.setExceptionStatus("RESOLVED");
        entity.setResolvedTime(LocalDateTime.now());
        entity.setResolverId(resolverId);
        entity.setResolveAction(action);
        entity.setResolveRemark(action + ": " + (remark == null ? "" : remark));
        exceptionRecordMapper.updateById(entity);
        if (entity.getTaskId() != null) {
            operateLogService.record(entity.getTaskId(), "EXCEPTION_RESOLVE", action, "RESOLVED",
                    "DISPATCHER", resolverId, resolverId, remark);
        }
        eventPublisher.publish(DispatchEventType.EXCEPTION_RESOLVED, String.valueOf(entity.getId()), buildPayload(entity));
    }

    private void validateAction(String action) {
        if (action == null || !ALLOWED_ACTIONS.contains(action)) {
            throw new BusinessException("DISPATCH_EXCEPTION_ACTION_INVALID", "Unsupported exception resolve action");
        }
    }

    private DispatchExceptionRecordEntity findOpenException(Long taskId, Long vehicleId, String exceptionType) {
        LambdaQueryWrapper<DispatchExceptionRecordEntity> wrapper = new LambdaQueryWrapper<DispatchExceptionRecordEntity>()
                .eq(DispatchExceptionRecordEntity::getExceptionStatus, "OPEN")
                .eq(DispatchExceptionRecordEntity::getExceptionType, exceptionType);
        if (taskId != null) {
            wrapper.eq(DispatchExceptionRecordEntity::getTaskId, taskId);
        }
        if (vehicleId != null) {
            wrapper.eq(DispatchExceptionRecordEntity::getVehicleId, vehicleId);
        }
        Page<DispatchExceptionRecordEntity> page = exceptionRecordMapper.selectPage(new Page<>(1, 1, false), wrapper);
        List<DispatchExceptionRecordEntity> records = page.getRecords();
        return records.isEmpty() ? null : records.get(0);
    }

    private Map<String, Object> buildPayload(DispatchExceptionRecordEntity entity) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("exceptionId", entity.getId());
        payload.put("taskId", entity.getTaskId());
        payload.put("orderId", entity.getOrderId());
        Long parkId = orderQueryService == null || entity.getOrderId() == null
                ? null : orderQueryService.findHistoricalParkId(entity.getOrderId());
        if (parkId == null && entity.getVehicleId() != null && fleetQueryService != null) {
            FleetVehicle vehicle = fleetQueryService.findIncludingDeleted(entity.getVehicleId());
            parkId = vehicle == null ? null : vehicle.getParkId();
        }
        payload.put("parkId", parkId);
        payload.put("vehicleId", entity.getVehicleId());
        payload.put("exceptionType", entity.getExceptionType());
        payload.put("exceptionStatus", entity.getExceptionStatus());
        payload.put("exceptionMsg", entity.getExceptionMsg());
        payload.put("severity", entity.getSeverity());
        payload.put("aggCount", entity.getAggCount());
        payload.put("resolveAction", entity.getResolveAction());
        payload.put("occurTime", entity.getOccurTime());
        payload.put("resolvedTime", entity.getResolvedTime());
        payload.put("resolverId", entity.getResolverId());
        payload.put("resolveRemark", entity.getResolveRemark());
        return payload;
    }
}
