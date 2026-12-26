package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.dispatch.entity.DispatchExceptionRecordEntity;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.entity.ParkEntity;
import com.fsd.dispatch.mapper.DispatchExceptionRecordMapper;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.dispatch.mapper.ParkMapper;
import com.fsd.dispatch.service.DispatchAnalyticsQueryService;
import com.fsd.order.service.OrderAdminQueryService;
import com.fsd.order.vo.OrderAdminListItemResponse;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class DispatchAnalyticsQueryServiceImpl implements DispatchAnalyticsQueryService {

    private final DispatchTaskMapper taskMapper;
    private final DispatchExceptionRecordMapper exceptionMapper;
    private final ParkMapper parkMapper;
    private final OrderAdminQueryService orderQueryService;

    public DispatchAnalyticsQueryServiceImpl(DispatchTaskMapper taskMapper,
                                             DispatchExceptionRecordMapper exceptionMapper,
                                             ParkMapper parkMapper,
                                             OrderAdminQueryService orderQueryService) {
        this.taskMapper = taskMapper;
        this.exceptionMapper = exceptionMapper;
        this.parkMapper = parkMapper;
        this.orderQueryService = orderQueryService;
    }

    @Override
    public List<TaskSample> tasks(LocalDateTime start, LocalDateTime endExclusive) {
        return taskMapper.selectList(new LambdaQueryWrapper<DispatchTaskEntity>()
                        .select(DispatchTaskEntity::getTaskNo, DispatchTaskEntity::getOrderId,
                                DispatchTaskEntity::getVehicleId, DispatchTaskEntity::getStatus,
                                DispatchTaskEntity::getCreatedAt, DispatchTaskEntity::getAssignTime,
                                DispatchTaskEntity::getStartTime, DispatchTaskEntity::getFinishTime,
                                DispatchTaskEntity::getPeakModeAtFinish)
                        .eq(DispatchTaskEntity::getDeleted, 0)
                        .ge(DispatchTaskEntity::getCreatedAt, start)
                        .lt(endExclusive != null, DispatchTaskEntity::getCreatedAt, endExclusive)
                        .orderByAsc(DispatchTaskEntity::getCreatedAt))
                .stream()
                .map(task -> new TaskSample(task.getTaskNo(), task.getOrderId(), task.getVehicleId(),
                        task.getStatus(), task.getCreatedAt(), task.getAssignTime(), task.getStartTime(),
                        task.getFinishTime(), task.getPeakModeAtFinish()))
                .toList();
    }

    @Override
    public List<ExceptionSample> exceptions(LocalDateTime start, LocalDateTime endExclusive, TimeOrder order) {
        return exceptionMapper.selectList(new LambdaQueryWrapper<DispatchExceptionRecordEntity>()
                        .select(DispatchExceptionRecordEntity::getOrderId, DispatchExceptionRecordEntity::getExceptionType,
                                DispatchExceptionRecordEntity::getExceptionStatus, DispatchExceptionRecordEntity::getSeverity,
                                DispatchExceptionRecordEntity::getOccurTime, DispatchExceptionRecordEntity::getResolvedTime)
                        .ge(DispatchExceptionRecordEntity::getOccurTime, start)
                        .lt(endExclusive != null, DispatchExceptionRecordEntity::getOccurTime, endExclusive)
                        .orderBy(true, order == TimeOrder.OLDEST_FIRST, DispatchExceptionRecordEntity::getOccurTime))
                .stream()
                .map(record -> new ExceptionSample(record.getOrderId(), record.getExceptionType(),
                        record.getExceptionStatus(), record.getSeverity(), record.getOccurTime(), record.getResolvedTime()))
                .toList();
    }

    @Override
    public List<ParkTotals> compareParks(LocalDateTime start) {
        // 只归集同一窗口内创建的订单。园区对比按异常记录创建时间统计，趋势报表按发生时间统计。
        Map<Long, Long> parkByOrder = new HashMap<>();
        for (OrderAdminListItemResponse order : orderQueryService.listOrdersSince(start, null)) {
            if (order.getOrderId() != null && order.getParkId() != null) {
                parkByOrder.put(order.getOrderId(), order.getParkId());
            }
        }
        Map<Long, Long> orders = parkByOrder.values().stream()
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        Map<Long, Long> successes = taskMapper.selectList(new LambdaQueryWrapper<DispatchTaskEntity>()
                        .select(DispatchTaskEntity::getOrderId, DispatchTaskEntity::getStatus)
                        .eq(DispatchTaskEntity::getDeleted, 0)
                        .ge(DispatchTaskEntity::getCreatedAt, start))
                .stream()
                .filter(task -> "SUCCESS".equals(task.getStatus()))
                .map(task -> parkByOrder.get(task.getOrderId()))
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        Map<Long, Long> open = exceptionMapper.selectList(new LambdaQueryWrapper<DispatchExceptionRecordEntity>()
                        .select(DispatchExceptionRecordEntity::getOrderId, DispatchExceptionRecordEntity::getExceptionStatus)
                        .ge(DispatchExceptionRecordEntity::getCreatedAt, start))
                .stream()
                .filter(record -> "OPEN".equalsIgnoreCase(record.getExceptionStatus()))
                .map(record -> parkByOrder.get(record.getOrderId()))
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()));
        return parkMapper.selectList(new LambdaQueryWrapper<ParkEntity>()
                        .select(ParkEntity::getId, ParkEntity::getParkName)
                        .eq(ParkEntity::getDeleted, 0)
                        .eq(ParkEntity::getStatus, "ACTIVE"))
                .stream()
                .map(park -> new ParkTotals(park.getId(), park.getParkName(), orders.getOrDefault(park.getId(), 0L),
                        successes.getOrDefault(park.getId(), 0L), open.getOrDefault(park.getId(), 0L)))
                .sorted(Comparator.comparingLong(ParkTotals::orderCount).reversed())
                .toList();
    }
}
