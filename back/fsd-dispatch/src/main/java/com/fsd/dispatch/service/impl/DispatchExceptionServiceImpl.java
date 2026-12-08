package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.common.enums.ExceptionSeverity;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.dto.DispatchExceptionResolveRequest;
import com.fsd.dispatch.dto.DispatchTaskManualAssignRequest;
import com.fsd.dispatch.entity.DispatchExceptionRecordEntity;
import com.fsd.dispatch.event.DispatchEventPublisher;
import com.fsd.dispatch.event.DispatchEventType;
import com.fsd.dispatch.mapper.DispatchExceptionRecordMapper;
import com.fsd.order.entity.OrderEntity;
import com.fsd.order.mapper.OrderMapper;
import com.fsd.vehicle.entity.VehicleEntity;
import com.fsd.vehicle.mapper.VehicleMapper;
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
    private final OrderMapper orderMapper;
    private final VehicleMapper vehicleMapper;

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
                                        OrderMapper orderMapper,
                                        VehicleMapper vehicleMapper) {
        this.exceptionRecordMapper = exceptionRecordMapper;
        this.eventPublisher = eventPublisher;
        this.operateLogService = operateLogService;
        this.orderMapper = orderMapper;
        this.vehicleMapper = vehicleMapper;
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
        DispatchExceptionRecordEntity entity = exceptionRecordMapper.selectById(exceptionId);
        if (entity == null) {
            throw new BusinessException("DISPATCH_EXCEPTION_NOT_FOUND", "Dispatch exception not found");
        }
        if ("RESOLVED".equals(entity.getExceptionStatus())) {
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
        java.util.List<DispatchExceptionRecordEntity> entities = exceptionRecordMapper.selectList(
                new LambdaQueryWrapper<DispatchExceptionRecordEntity>()
                        .in(DispatchExceptionRecordEntity::getId, exceptionIds)
                        .eq(DispatchExceptionRecordEntity::getExceptionStatus, "OPEN"));
        for (DispatchExceptionRecordEntity entity : entities) {
            markResolved(entity, request.getResolverId(), request.getAction(), request.getRemark());
        }
    }

    @Override
    public DispatchExceptionRecordEntity getException(Long exceptionId) {
        DispatchExceptionRecordEntity entity = exceptionRecordMapper.selectById(exceptionId);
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
        LambdaQueryWrapper<DispatchExceptionRecordEntity> wrapper = openExceptionWrapper(parkId)
                .orderByDesc(DispatchExceptionRecordEntity::getOccurTime);
        if (limit > 0) {
            wrapper.last("LIMIT " + limit);
        }
        return exceptionRecordMapper.selectList(wrapper);
    }

    @Override
    public long countOpenExceptions(Long parkId) {
        Long count = exceptionRecordMapper.selectCount(openExceptionWrapper(parkId));
        return count == null ? 0L : count;
    }

    /**
     * 开放异常的园区判据收在 SQL 里：之前是取出全部 OPEN 再逐条 selectById 订单判断，
     * 异常一多就是 N+1，而且 SSE 每 3 s 会走一遍（P1-02）。
     */
    private LambdaQueryWrapper<DispatchExceptionRecordEntity> openExceptionWrapper(Long parkId) {
        LambdaQueryWrapper<DispatchExceptionRecordEntity> wrapper = new LambdaQueryWrapper<DispatchExceptionRecordEntity>()
                .eq(DispatchExceptionRecordEntity::getExceptionStatus, "OPEN");
        if (parkId != null) {
            wrapper.apply("(order_id IN (SELECT id FROM t_order WHERE deleted = 0 AND park_id = {0})"
                    + " OR vehicle_id IN (SELECT id FROM t_vehicle WHERE deleted = 0 AND park_id = {0}))", parkId);
        }
        return wrapper;
    }

    @Override
    public List<DispatchExceptionRecordEntity> listOpenExceptionsByTaskId(Long taskId) {
        return exceptionRecordMapper.selectList(new LambdaQueryWrapper<DispatchExceptionRecordEntity>()
                .eq(DispatchExceptionRecordEntity::getTaskId, taskId)
                .eq(DispatchExceptionRecordEntity::getExceptionStatus, "OPEN")
                .orderByDesc(DispatchExceptionRecordEntity::getOccurTime));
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
        Long parkId = null;
        if (entity.getOrderId() != null) {
            OrderEntity order = orderMapper == null ? null : orderMapper.selectById(entity.getOrderId());
            parkId = order == null ? null : order.getParkId();
        }
        if (parkId == null && entity.getVehicleId() != null) {
            VehicleEntity vehicle = vehicleMapper == null ? null : vehicleMapper.selectById(entity.getVehicleId());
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
