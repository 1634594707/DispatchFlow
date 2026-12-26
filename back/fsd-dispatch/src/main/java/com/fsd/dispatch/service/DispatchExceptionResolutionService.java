package com.fsd.dispatch.service;

import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.dto.DispatchExceptionResolveRequest;
import com.fsd.dispatch.dto.DispatchTaskManualAssignRequest;
import com.fsd.dispatch.entity.DispatchExceptionRecordEntity;
import com.fsd.dispatch.vo.ExceptionBatchResult;
import java.util.List;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;

/** 单条异常可触发任务改派，批量处理沿用异常服务的批量规则。 */
@Service
public class DispatchExceptionResolutionService {

    private final DispatchExceptionService dispatchExceptionService;
    private final DispatchTaskService dispatchTaskService;

    public DispatchExceptionResolutionService(DispatchExceptionService dispatchExceptionService,
                                              DispatchTaskService dispatchTaskService) {
        this.dispatchExceptionService = dispatchExceptionService;
        this.dispatchTaskService = dispatchTaskService;
    }

    @Transactional
    public void resolveException(Long exceptionId, DispatchExceptionResolveRequest request) {
        DispatchExceptionRecordEntity exception = dispatchExceptionService.getException(exceptionId);
        if (exception == null) {
            throw new BusinessException("DISPATCH_EXCEPTION_NOT_FOUND", "Dispatch exception not found");
        }
        if ("RESOLVED".equals(exception.getExceptionStatus())) {
            throw new BusinessException("DISPATCH_EXCEPTION_ALREADY_RESOLVED", "Dispatch exception already resolved");
        }
        if ("REASSIGN".equals(request.getAction())) {
            if (request.getVehicleId() == null) {
                throw new BusinessException("DISPATCH_EXCEPTION_VEHICLE_REQUIRED", "Reassign action requires vehicleId");
            }
            DispatchTaskManualAssignRequest assignRequest = new DispatchTaskManualAssignRequest();
            assignRequest.setVehicleId(request.getVehicleId());
            assignRequest.setOperatorId(request.getResolverId());
            assignRequest.setOperatorName(request.getResolverName());
            assignRequest.setRemark(request.getRemark());
            dispatchTaskService.reassignTask(exception.getTaskId(), assignRequest);
        }
        dispatchExceptionService.resolveException(exceptionId, request);
    }

    public ExceptionBatchResult resolveExceptions(List<Long> exceptionIds, DispatchExceptionResolveRequest request) {
        if ("REASSIGN".equals(request.getAction())) {
            throw new BusinessException("DISPATCH_EXCEPTION_ACTION_INVALID", "请逐条选择改派车辆");
        }
        var items = exceptionIds.stream().distinct().map(id -> resolveOne(id, request)).toList();
        long closed = items.stream().filter(item -> "CLOSED".equals(item.status())).count();
        return new ExceptionBatchResult(closed, items);
    }

    private ExceptionBatchResult.Item resolveOne(Long id, DispatchExceptionResolveRequest request) {
        try {
            // 通过独立的事务服务提交每一条，单条失败不回滚已成功的处置。
            dispatchExceptionService.resolveException(id, request);
            return new ExceptionBatchResult.Item(id, "CLOSED", "已关闭");
        } catch (BusinessException ex) {
            return switch (ex.getCode()) {
                case "DISPATCH_EXCEPTION_ALREADY_RESOLVED" -> new ExceptionBatchResult.Item(id, "ALREADY_RESOLVED", "已处理");
                case "DISPATCH_EXCEPTION_NOT_FOUND" -> new ExceptionBatchResult.Item(id, "NOT_FOUND", "记录不存在");
                case "PARK_SCOPE_DENIED" -> new ExceptionBatchResult.Item(id, "PARK_SCOPE_DENIED", "记录不属于当前园区");
                default -> new ExceptionBatchResult.Item(id, "FAILED", ex.getMessage());
            };
        } catch (RuntimeException ex) {
            org.slf4j.LoggerFactory.getLogger(getClass()).error("Failed to resolve exception {}", id, ex);
            return new ExceptionBatchResult.Item(id, "FAILED", "处置失败，请重试");
        }
    }
}
