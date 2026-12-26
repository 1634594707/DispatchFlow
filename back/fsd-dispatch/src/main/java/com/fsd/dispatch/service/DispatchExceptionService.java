package com.fsd.dispatch.service;

import com.fsd.dispatch.dto.DispatchExceptionResolveRequest;
import com.fsd.dispatch.entity.DispatchExceptionRecordEntity;
import java.time.LocalDateTime;

public interface DispatchExceptionService {

    void recordException(Long taskId, Long orderId, Long vehicleId, String exceptionType, String exceptionMsg);

    void recordException(Long taskId, Long orderId, Long vehicleId, String exceptionType, String exceptionMsg, String severity);

    void recordVehicleException(Long vehicleId, String exceptionType, String exceptionMsg);

    void resolveException(Long exceptionId, DispatchExceptionResolveRequest request);

    void resolveExceptions(java.util.List<Long> exceptionIds, DispatchExceptionResolveRequest request);

    DispatchExceptionRecordEntity getException(Long exceptionId);

    void resolveOpenExceptionsForTask(Long taskId, String resolverId, String remark);

    java.util.List<DispatchExceptionRecordEntity> listOpenExceptions();

    /**
     * P1-02：开放异常按园区在查询层过滤，并限制预览条数；{@code limit <= 0} 表示不限制。
     * 园区判据：订单属于该园区，或异常挂在属于该园区的车辆上。
     */
    java.util.List<DispatchExceptionRecordEntity> listOpenExceptions(Long parkId, int limit);

    /** 与 {@link #listOpenExceptions(Long, int)} 同一园区判据的计数，供工作台/SSE 使用。 */
    long countOpenExceptions(Long parkId);

    java.util.List<DispatchExceptionRecordEntity> listOpenExceptionsByTaskId(Long taskId);

    /** 标记超时未处理的 OPEN 异常并发布升级事件，返回升级条数。 */
    int escalateStaleOpenExceptions(LocalDateTime threshold, int adminCount);
}
