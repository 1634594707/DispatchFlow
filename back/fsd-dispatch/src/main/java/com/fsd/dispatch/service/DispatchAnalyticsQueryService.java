package com.fsd.dispatch.service;

import java.time.LocalDateTime;
import java.util.List;

public interface DispatchAnalyticsQueryService {

    /** 创建时间窗口左闭右开，结束时间可为空。 */
    List<TaskSample> tasks(LocalDateTime start, LocalDateTime endExclusive);

    /** 发生时间窗口左闭右开，导出使用倒序。 */
    List<ExceptionSample> exceptions(LocalDateTime start, LocalDateTime endExclusive, TimeOrder order);

    List<ParkTotals> compareParks(LocalDateTime start);

    enum TimeOrder { OLDEST_FIRST, NEWEST_FIRST }

    record TaskSample(String taskNo, Long orderId, Long vehicleId, String status, LocalDateTime createdAt,
                      LocalDateTime assignTime, LocalDateTime startTime, LocalDateTime finishTime,
                      String peakModeAtFinish) {}

    record ExceptionSample(Long orderId, String exceptionType, String exceptionStatus, String severity,
                           LocalDateTime occurTime, LocalDateTime resolvedTime) {}

    record ParkTotals(Long parkId, String parkName, long orderCount, long taskSuccessCount, long openExceptionCount) {}
}
