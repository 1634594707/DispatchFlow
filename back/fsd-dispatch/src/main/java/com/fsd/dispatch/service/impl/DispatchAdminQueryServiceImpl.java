package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.common.enums.DispatchTaskStatus;
import com.fsd.common.model.PageResponse;
import com.fsd.dispatch.dto.DispatchTaskQueryRequest;
import com.fsd.dispatch.entity.DispatchExceptionRecordEntity;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.mapper.DispatchExceptionRecordMapper;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.dispatch.mapper.DispatchTaskOperateLogMapper;
import com.fsd.dispatch.fleet.policy.FleetChargePolicy;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.service.DispatchAdminQueryService;
import com.fsd.dispatch.service.DispatchExceptionService;
import com.fsd.dispatch.service.DispatchRouteService;
import com.fsd.dispatch.service.DispatchTaskService;
import com.fsd.dispatch.service.ParkPilotService;
import com.fsd.dispatch.vo.DispatchFleetMetricsResponse;
import com.fsd.dispatch.vo.DispatchWorkbenchResponse;
import com.fsd.dispatch.vo.ParkVehicleSnapshotResponse;
import com.fsd.dispatch.vo.DispatchExceptionListItemResponse;
import com.fsd.dispatch.vo.DispatchInterventionCountsResponse;
import com.fsd.dispatch.vo.DispatchInterventionQueueResponse;
import com.fsd.dispatch.vo.DispatchOpenExceptionBrief;
import com.fsd.dispatch.vo.DispatchSummaryResponse;
import com.fsd.dispatch.vo.TaskTimelineResponse;
import com.fsd.dispatch.vo.DispatchTaskDetailResponse;
import com.fsd.dispatch.vo.DispatchTaskListItemResponse;
import com.fsd.order.service.OrderQueryService;
import com.fsd.order.service.OrderQueryService.DispatchOrder;
import com.fsd.order.service.OrderQueryService.OrderCreation;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class DispatchAdminQueryServiceImpl implements DispatchAdminQueryService {

    private static final int INTERVENTION_TASK_PREVIEW_SIZE = 50;

    /** 异常预览条数上限（P1-02）：计数仍是全量，列表只给工作台实际展示的这一屏。 */
    private static final int INTERVENTION_EXCEPTION_PREVIEW_SIZE = 20;

    private final DispatchTaskMapper dispatchTaskMapper;
    private final DispatchExceptionRecordMapper exceptionRecordMapper;
    private final DispatchTaskOperateLogMapper operateLogMapper;
    private final DispatchTaskService dispatchTaskService;
    private final DispatchExceptionService dispatchExceptionService;
    private final ParkPilotService parkPilotService;
    private final FleetRuntimeService fleetRuntimeService;
    private final FleetChargePolicy fleetChargePolicy;
    private final OrderQueryService orderQueryService;
    private final DispatchRouteService dispatchRouteService;

    public DispatchAdminQueryServiceImpl(DispatchTaskMapper dispatchTaskMapper,
                                         DispatchExceptionRecordMapper exceptionRecordMapper,
                                         DispatchTaskOperateLogMapper operateLogMapper,
                                         DispatchTaskService dispatchTaskService,
                                         DispatchExceptionService dispatchExceptionService,
                                         ParkPilotService parkPilotService,
                                         FleetRuntimeService fleetRuntimeService,
                                         FleetChargePolicy fleetChargePolicy,
                                         OrderQueryService orderQueryService,
                                         DispatchRouteService dispatchRouteService) {
        this.dispatchTaskMapper = dispatchTaskMapper;
        this.exceptionRecordMapper = exceptionRecordMapper;
        this.operateLogMapper = operateLogMapper;
        this.dispatchTaskService = dispatchTaskService;
        this.dispatchExceptionService = dispatchExceptionService;
        this.parkPilotService = parkPilotService;
        this.fleetRuntimeService = fleetRuntimeService;
        this.fleetChargePolicy = fleetChargePolicy;
        this.orderQueryService = orderQueryService;
        this.dispatchRouteService = dispatchRouteService;
    }

    @Override
    public VehicleIncidents vehicleIncidents(Long vehicleId) {
        long openExceptions = exceptionRecordMapper.selectCount(new LambdaQueryWrapper<DispatchExceptionRecordEntity>()
                .eq(DispatchExceptionRecordEntity::getVehicleId, vehicleId)
                .eq(DispatchExceptionRecordEntity::getExceptionStatus, "OPEN"));
        long failedTasks = dispatchTaskMapper.selectCount(new LambdaQueryWrapper<DispatchTaskEntity>()
                .eq(DispatchTaskEntity::getVehicleId, vehicleId)
                .eq(DispatchTaskEntity::getDeleted, 0)
                .eq(DispatchTaskEntity::getStatus, "FAILED"));
        return new VehicleIncidents(openExceptions, failedTasks);
    }

    @Override
    public List<DispatchTaskListItemResponse> listTasks() {
        DispatchTaskQueryRequest request = new DispatchTaskQueryRequest();
        request.setPageNo(1);
        request.setPageSize(10_000);
        return queryTasks(request).getRecords();
    }

    @Override
    public List<DispatchTaskListItemResponse> listTasks(Long parkId) {
        DispatchTaskQueryRequest request = new DispatchTaskQueryRequest();
        request.setPageNo(1);
        request.setPageSize(10_000);
        request.setParkId(parkId);
        return queryTasks(request).getRecords();
    }

    @Override
    public List<DispatchTaskListItemResponse> searchTasks(String keyword, Long numericId, Long parkId, int limit) {
        LambdaQueryWrapper<DispatchTaskEntity> query = new LambdaQueryWrapper<DispatchTaskEntity>()
                .and(wrapper -> wrapper.like(DispatchTaskEntity::getTaskNo, keyword)
                        .or(numericId != null, nested -> nested.eq(DispatchTaskEntity::getId, numericId)))
                .orderByDesc(DispatchTaskEntity::getId);
        return dispatchTaskMapper.selectTaskPage(new Page<>(1, limit, false), parkId, query).getRecords().stream()
                .map(this::toTaskListItem)
                .toList();
    }

    @Override
    public Long findTaskOrderId(Long taskId) {
        DispatchTaskEntity task = taskId == null ? null : dispatchTaskMapper.selectById(taskId);
        return task == null ? null : task.getOrderId();
    }

    @Override
    public DispatchTaskListItemResponse findActiveTask(Long taskId) {
        DispatchTaskEntity task = loadTask(taskId);
        return task == null ? null : toTaskListItem(task);
    }

    @Override
    public PageResponse<DispatchTaskListItemResponse> queryTasks(DispatchTaskQueryRequest request) {
        int pageNo = request.getPageNo() == null || request.getPageNo() < 1 ? 1 : request.getPageNo();
        int pageSize = request.getPageSize() == null || request.getPageSize() < 1 ? 20 : request.getPageSize();
        pageSize = Math.min(pageSize, 200);

        Page<DispatchTaskEntity> page = new Page<>(pageNo, pageSize);
        LambdaQueryWrapper<DispatchTaskEntity> wrapper = buildTaskQueryWrapper(request);
        if (request.getPoolStatus() != null && !request.getPoolStatus().isBlank()) {
            dispatchTaskMapper.selectTaskPoolPage(page, request.getParkId(), wrapper);
        } else {
            wrapper.orderByDesc(DispatchTaskEntity::getUpdatedAt);
            dispatchTaskMapper.selectTaskPage(page, request.getParkId(), wrapper);
        }

        Map<Long, List<DispatchOpenExceptionBrief>> openByTaskId = groupOpenExceptionsByTaskId(page.getRecords());
        List<DispatchTaskListItemResponse> records = page.getRecords().stream()
                .map(this::toTaskListItem)
                .toList();
        List<DispatchTaskListItemResponse> enriched = sortTasksByPriority(
                enrichedWithPriority(records, openByTaskId));
        if (Boolean.TRUE.equals(request.getWithOpenExceptionOnly())) {
            enriched = enriched.stream()
                    .filter(task -> task.getOpenExceptionCount() != null && task.getOpenExceptionCount() > 0)
                    .toList();
        }
        return PageResponse.<DispatchTaskListItemResponse>builder()
                .total(page.getTotal())
                .pageNo(pageNo)
                .pageSize(pageSize)
                .records(enriched)
                .build();
    }

    @Override
    public DispatchTaskDetailResponse getTaskDetail(Long taskId) {
        DispatchTaskDetailResponse detail = dispatchTaskService.getTaskDetail(taskId);
        List<DispatchOpenExceptionBrief> openExceptions = dispatchExceptionService.listOpenExceptionsByTaskId(taskId)
                .stream()
                .map(this::toOpenExceptionBrief)
                .toList();
        detail.setOpenExceptionCount(openExceptions.size());
        detail.setOpenExceptions(openExceptions);
        return detail;
    }


    @Override
    public TaskTimelineResponse getTaskTimeline(Long taskId) {
        DispatchTaskEntity task = dispatchTaskMapper.selectById(taskId);
        if (task == null || Integer.valueOf(1).equals(task.getDeleted())) {
            throw new com.fsd.common.exception.BusinessException("DISPATCH_TASK_NOT_FOUND", "Dispatch task not found");
        }

        List<TaskTimelineResponse.Entry> entries = new ArrayList<>();

        OrderCreation order = orderQueryService.findOrderCreation(task.getOrderId());
        if (order != null) {
            entries.add(TaskTimelineResponse.Entry.builder()
                    .time(order.createdAt())
                    .eventType("CREATE_ORDER")
                    .afterStatus(order.status())
                    .source("PARK".equals(order.sourceType()) ? "MOBILE" : "SYSTEM")
                    .message("订单创建")
                    .exception(false)
                    .build());
        }

        List<com.fsd.dispatch.entity.DispatchTaskOperateLogEntity> logs = operateLogMapper.selectList(
                new LambdaQueryWrapper<com.fsd.dispatch.entity.DispatchTaskOperateLogEntity>()
                        .eq(com.fsd.dispatch.entity.DispatchTaskOperateLogEntity::getTaskId, taskId)
                        .orderByAsc(com.fsd.dispatch.entity.DispatchTaskOperateLogEntity::getId));
        for (com.fsd.dispatch.entity.DispatchTaskOperateLogEntity logEntry : logs) {
            boolean failureLike = "FINISH_FAILED".equals(logEntry.getOperateType())
                    || "COMMAND_FAILED".equals(logEntry.getOperateType())
                    || "ENTER_MANUAL_PENDING".equals(logEntry.getOperateType());
            entries.add(TaskTimelineResponse.Entry.builder()
                    .time(logEntry.getCreatedAt())
                    .eventType(logEntry.getOperateType())
                    .beforeStatus(logEntry.getBeforeStatus())
                    .afterStatus(logEntry.getAfterStatus())
                    .source(logEntry.getOperatorType())
                    .operatorName(logEntry.getOperatorName())
                    .message(firstNonBlank(logEntry.getOperateRemark(), logEntry.getAfterStatus()))
                    .failReason(failureLike ? firstNonBlank(logEntry.getOperateRemark(), task.getFailReasonMsg()) : null)
                    .exception(failureLike)
                    .build());
        }

        List<DispatchExceptionRecordEntity> exceptions = exceptionRecordMapper.selectList(
                new LambdaQueryWrapper<DispatchExceptionRecordEntity>()
                        .eq(DispatchExceptionRecordEntity::getTaskId, taskId)
                        .orderByAsc(DispatchExceptionRecordEntity::getId));
        for (DispatchExceptionRecordEntity exception : exceptions) {
            entries.add(TaskTimelineResponse.Entry.builder()
                    .time(exception.getOccurTime())
                    .eventType("EXCEPTION_RAISED")
                    .afterStatus(exception.getExceptionStatus())
                    .source("SYSTEM")
                    .message(exception.getExceptionMsg())
                    .failReason(exception.getExceptionMsg())
                    .exception(true)
                    .severity(exception.getSeverity())
                    .build());
            if (exception.getResolvedTime() != null) {
                entries.add(TaskTimelineResponse.Entry.builder()
                        .time(exception.getResolvedTime())
                        .eventType("EXCEPTION_RESOLVED")
                        .beforeStatus(exception.getExceptionStatus())
                        .afterStatus("RESOLVED")
                        .source("DISPATCHER")
                        .operatorName(exception.getResolverId())
                        .message(firstNonBlank(exception.getResolveAction(), "异常已处理"))
                        .exception(false)
                        .build());
            }
        }

        entries.sort(Comparator.comparing(TaskTimelineResponse.Entry::getTime,
                Comparator.nullsLast(Comparator.naturalOrder())));

        return TaskTimelineResponse.builder()
                .taskId(task.getId())
                .taskNo(task.getTaskNo())
                .taskStatus(task.getStatus())
                .orderId(task.getOrderId())
                .entries(entries)
                .build();
    }

    private String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary;
        }
        return fallback;
    }

    @Override
    public List<DispatchExceptionListItemResponse> listExceptions() {
        List<DispatchExceptionRecordEntity> exceptions = exceptionRecordMapper.selectList(
                new LambdaQueryWrapper<DispatchExceptionRecordEntity>()
                        .orderByDesc(DispatchExceptionRecordEntity::getOccurTime));
        Map<Long, DispatchTaskEntity> taskById = loadTasksByIds(exceptions.stream()
                .map(DispatchExceptionRecordEntity::getTaskId)
                .filter(taskId -> taskId != null)
                .distinct()
                .toList());
        return exceptions.stream()
                .map(exception -> toExceptionListItem(exception, taskById.get(exception.getTaskId())))
                .toList();
    }

    @Override
    public List<DispatchExceptionListItemResponse> listExceptions(Long parkId) {
        if (parkId == null) {
            return listExceptions();
        }
        List<DispatchExceptionListItemResponse> exceptions = listExceptions();
        List<Long> orderIds = exceptions.stream().map(DispatchExceptionListItemResponse::getOrderId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, DispatchOrder> orders = orderQueryService.findDispatchOrders(orderIds);
        return exceptions.stream()
                .filter(exception -> matchesParkOrder(orders, exception.getOrderId(), parkId))
                .toList();
    }

    @Override
    public DispatchExceptionListItemResponse getException(Long exceptionId, Long parkId) {
        DispatchExceptionRecordEntity exception = exceptionRecordMapper.selectById(exceptionId);
        if (exception == null) {
            throw new com.fsd.common.exception.BusinessException(
                    "DISPATCH_EXCEPTION_NOT_FOUND", "异常记录不存在或已删除");
        }
        // 与列表同一套园区判据：指定园区时必须能看到这单才允许打开，不能让深链绕过园区范围。
        Long orderId = exception.getOrderId();
        if (parkId != null && (orderId == null
                || !matchesParkOrder(orderQueryService.findDispatchOrders(List.of(orderId)), orderId, parkId))) {
            throw new com.fsd.common.exception.BusinessException(
                    "PARK_SCOPE_DENIED", "记录不属于当前园区");
        }
        return toExceptionListItem(exception, loadTask(exception.getTaskId()));
    }

    @Override
    public DispatchInterventionQueueResponse getInterventionQueue() {
        return getInterventionQueue(null);
    }

    @Override
    public DispatchInterventionQueueResponse getInterventionQueue(Long parkId) {
        DispatchInterventionCountsResponse counts = getInterventionCounts(parkId);

        DispatchTaskQueryRequest pendingPreview = poolPreviewRequest(parkId, DispatchTaskStatus.PENDING.name());
        DispatchTaskQueryRequest manualPreview = poolPreviewRequest(parkId, DispatchTaskStatus.MANUAL_PENDING.name());

        // 园区过滤下推到 SQL，异常关联任务按页批读：原来每条异常一次 loadTask + 一次订单 selectById。
        List<DispatchExceptionRecordEntity> openExceptionRows = dispatchExceptionService
                .listOpenExceptions(parkId, INTERVENTION_EXCEPTION_PREVIEW_SIZE);
        Map<Long, DispatchTaskEntity> taskById = loadTasksByIds(openExceptionRows.stream()
                .map(DispatchExceptionRecordEntity::getTaskId)
                .filter(taskId -> taskId != null)
                .distinct()
                .toList());
        List<DispatchExceptionListItemResponse> openExceptions = openExceptionRows.stream()
                .map(exception -> toExceptionListItem(exception, taskById.get(exception.getTaskId())))
                .toList();

        return DispatchInterventionQueueResponse.builder()
                .pendingCount(counts.getPendingCount())
                .manualPendingCount(counts.getManualPendingCount())
                .openExceptionCount(counts.getOpenExceptionCount())
                .pendingTasks(queryTasks(pendingPreview).getRecords())
                .manualPendingTasks(queryTasks(manualPreview).getRecords())
                .openExceptions(openExceptions)
                .build();
    }

    @Override
    public DispatchInterventionCountsResponse getInterventionCounts(Long parkId) {
        Map<String, Object> counts = dispatchTaskMapper.countPoolTasks(parkId);
        return DispatchInterventionCountsResponse.builder()
                .pendingCount((int) countValue(counts, "pending_count"))
                .manualPendingCount((int) countValue(counts, "manual_pending_count"))
                .openExceptionCount((int) dispatchExceptionService.countOpenExceptions(parkId))
                .build();
    }

    @Override
    public List<DispatchExceptionListItemResponse> listOpenExceptionItems(Long parkId) {
        List<DispatchExceptionRecordEntity> rows = dispatchExceptionService.listOpenExceptions(parkId, 0);
        Map<Long, DispatchTaskEntity> taskById = loadTasksByIds(rows.stream()
                .map(DispatchExceptionRecordEntity::getTaskId)
                .filter(taskId -> taskId != null)
                .distinct()
                .toList());
        return rows.stream()
                .map(exception -> toExceptionListItem(exception, taskById.get(exception.getTaskId())))
                .toList();
    }

    @Override
    public DispatchSummaryResponse getSummary() {
        return getSummary(null);
    }

    @Override
    public DispatchSummaryResponse getSummary(Long parkId) {
        Map<String, Object> counts = dispatchTaskMapper.countStatusSummary(parkId);
        return DispatchSummaryResponse.builder()
                .pendingCount(countValue(counts, "pending_count"))
                .assigningCount(countValue(counts, "assigning_count"))
                .manualPendingCount(countValue(counts, "manual_pending_count"))
                .executingCount(countValue(counts, "executing_count"))
                .failedCount(countValue(counts, "failed_count"))
                .build();
    }

    /** JDBC 驱动/Map 键大小写不保证一致，取值时统一按小写+下划线归一。 */
    private long countValue(Map<String, Object> counts, String key) {
        if (counts == null) {
            return 0L;
        }
        for (Map.Entry<String, Object> entry : counts.entrySet()) {
            String normalized = entry.getKey().toLowerCase(Locale.ROOT);
            if (normalized.equals(key) && entry.getValue() instanceof Number number) {
                return number.longValue();
            }
        }
        return 0L;
    }

    @Override
    public DispatchWorkbenchResponse getWorkbench(Long parkId) {
        DispatchInterventionQueueResponse intervention = getInterventionQueue(parkId);
        List<ParkVehicleSnapshotResponse> vehicles = parkPilotService.listVehicleSnapshots(parkId);
        DispatchFleetMetricsResponse fleetMetrics = buildFleetMetrics(vehicles);
        return DispatchWorkbenchResponse.builder()
                .intervention(intervention)
                .fleetMetrics(fleetMetrics)
                .parkLayout(parkId == null ? parkPilotService.getLayout() : parkPilotService.getLayout(parkId))
                .vehicles(vehicles)
                .build();
    }

    private LambdaQueryWrapper<DispatchTaskEntity> buildTaskQueryWrapper(DispatchTaskQueryRequest request) {
        LambdaQueryWrapper<DispatchTaskEntity> wrapper = new LambdaQueryWrapper<>();
        if (request.getTaskNo() != null && !request.getTaskNo().isBlank()) {
            wrapper.like(DispatchTaskEntity::getTaskNo, request.getTaskNo().trim());
        }
        if (request.getOrderId() != null) {
            wrapper.eq(DispatchTaskEntity::getOrderId, request.getOrderId());
        }
        if (request.getVehicleId() != null) {
            wrapper.eq(DispatchTaskEntity::getVehicleId, request.getVehicleId());
        }
        applyPoolStatusFilter(wrapper, request);
        if (request.getStatus() != null && !request.getStatus().isBlank()) {
            wrapper.eq(DispatchTaskEntity::getStatus, request.getStatus().trim());
        }
        if (request.getManualFlag() != null) {
            if (request.getManualFlag()) {
                wrapper.eq(DispatchTaskEntity::getStatus, DispatchTaskStatus.MANUAL_PENDING.name());
            } else {
                wrapper.ne(DispatchTaskEntity::getStatus, DispatchTaskStatus.MANUAL_PENDING.name());
            }
        }
        if (request.getDate() != null && !request.getDate().isBlank()) {
            LocalDate day;
            try {
                day = LocalDate.parse(request.getDate().trim());
            } catch (DateTimeParseException ex) {
                throw new com.fsd.common.exception.BusinessException("INVALID_PARAMETER", "日期格式应为 yyyy-MM-dd");
            }
            wrapper.ge(DispatchTaskEntity::getCreatedAt, day.atStartOfDay())
                    .lt(DispatchTaskEntity::getCreatedAt, day.plusDays(1).atStartOfDay());
        }
        return wrapper;
    }

    private void applyPoolStatusFilter(LambdaQueryWrapper<DispatchTaskEntity> wrapper, DispatchTaskQueryRequest request) {
        String poolStatus = request.getPoolStatus();
        if (poolStatus == null || poolStatus.isBlank()) {
            return;
        }
        switch (poolStatus.toUpperCase(Locale.ROOT)) {
            case "PENDING" -> wrapper.eq(DispatchTaskEntity::getStatus, DispatchTaskStatus.PENDING.name());
            case "MANUAL_PENDING" -> wrapper.eq(DispatchTaskEntity::getStatus, DispatchTaskStatus.MANUAL_PENDING.name());
            case "ALL_POOL" -> wrapper.in(DispatchTaskEntity::getStatus,
                    DispatchTaskStatus.PENDING.name(),
                    DispatchTaskStatus.MANUAL_PENDING.name());
            case "URGENT" -> {
                List<Long> urgentOrderIds = orderQueryService.findUrgentOrderIds();
                wrapper.in(DispatchTaskEntity::getStatus,
                                DispatchTaskStatus.PENDING.name(),
                                DispatchTaskStatus.MANUAL_PENDING.name())
                        .and(pool -> pool.le(DispatchTaskEntity::getCreatedAt, LocalDateTime.now().minusMinutes(15))
                                .or()
                                .in(DispatchTaskEntity::getOrderId,
                                        urgentOrderIds.isEmpty() ? List.of(-1L) : urgentOrderIds));
            }
            case "OVERDUE" -> wrapper
                    .in(DispatchTaskEntity::getStatus,
                            DispatchTaskStatus.PENDING.name(),
                            DispatchTaskStatus.MANUAL_PENDING.name())
                    .le(DispatchTaskEntity::getCreatedAt, LocalDateTime.now().minusMinutes(15));
            default -> {
            }
        }
    }

    private DispatchTaskQueryRequest poolPreviewRequest(Long parkId, String status) {
        DispatchTaskQueryRequest request = new DispatchTaskQueryRequest();
        request.setParkId(parkId);
        request.setPoolStatus(status);
        request.setPageNo(1);
        request.setPageSize(INTERVENTION_TASK_PREVIEW_SIZE);
        return request;
    }

    private boolean matchesParkOrder(Map<Long, DispatchOrder> orders, Long orderId, Long parkId) {
        DispatchOrder order = orderId == null ? null : orders.get(orderId);
        return order != null && parkId.equals(order.parkId());
    }

    private DispatchFleetMetricsResponse buildFleetMetrics(List<ParkVehicleSnapshotResponse> vehicles) {
        int assignable = 0;
        int pluggedStandby = 0;
        int charging = 0;
        int swapping = 0;
        int online = 0;
        for (ParkVehicleSnapshotResponse vehicle : vehicles) {
            if ("ONLINE".equals(vehicle.getOnlineStatus())) {
                online++;
            }
            if ("ONLINE".equals(vehicle.getOnlineStatus()) && "IDLE".equals(vehicle.getDispatchStatus())) {
                Integer battery = vehicle.getBatteryLevel();
                if (battery != null && fleetChargePolicy.isAssignable(battery)) {
                    assignable++;
                }
            }
            var runtime = fleetRuntimeService.get(vehicle.getVehicleId()).orElse(null);
            if (runtime != null) {
                if (Boolean.TRUE.equals(runtime.getPluggedIn())
                        && "STANDBY".equals(runtime.getRuntimeStage())) {
                    pluggedStandby++;
                }
                if (fleetChargePolicy.isActivelyCharging(runtime.getRuntimeStage())) {
                    charging++;
                }
                if (fleetChargePolicy.isActivelySwapping(runtime.getRuntimeStage())) {
                    swapping++;
                }
            } else if (Boolean.TRUE.equals(vehicle.getCharging())) {
                charging++;
            }
        }
        return DispatchFleetMetricsResponse.builder()
                .assignableVehicleCount(assignable)
                .pluggedStandbyCount(pluggedStandby)
                .chargingCount(charging)
                .swappingCount(swapping)
                .onlineVehicleCount(online)
                .build();
    }

    private Map<Long, List<DispatchOpenExceptionBrief>> groupOpenExceptionsByTaskId(List<DispatchTaskEntity> tasks) {
        if (tasks.isEmpty()) {
            return Map.of();
        }
        List<Long> taskIds = tasks.stream().map(DispatchTaskEntity::getId).toList();
        List<DispatchExceptionRecordEntity> openExceptions = exceptionRecordMapper.selectList(
                new LambdaQueryWrapper<DispatchExceptionRecordEntity>()
                        .eq(DispatchExceptionRecordEntity::getExceptionStatus, "OPEN")
                        .in(DispatchExceptionRecordEntity::getTaskId, taskIds));
        Map<Long, List<DispatchOpenExceptionBrief>> grouped = new LinkedHashMap<>();
        for (DispatchExceptionRecordEntity exception : openExceptions) {
            if (exception.getTaskId() == null) {
                continue;
            }
            grouped.computeIfAbsent(exception.getTaskId(), ignored -> new ArrayList<>())
                    .add(toOpenExceptionBrief(exception));
        }
        grouped.values().forEach(list -> list.sort(Comparator.comparing(DispatchOpenExceptionBrief::getOccurTime,
                Comparator.nullsLast(Comparator.reverseOrder()))));
        return grouped;
    }

    private Map<Long, DispatchTaskEntity> loadTasksByIds(List<Long> taskIds) {
        if (taskIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return dispatchTaskMapper.selectList(new LambdaQueryWrapper<DispatchTaskEntity>()
                        .in(DispatchTaskEntity::getId, taskIds)
                        .eq(DispatchTaskEntity::getDeleted, 0))
                .stream()
                .collect(Collectors.toMap(DispatchTaskEntity::getId, Function.identity(), (left, right) -> left));
    }

    private DispatchTaskEntity loadTask(Long taskId) {
        if (taskId == null) {
            return null;
        }
        return dispatchTaskMapper.selectOne(new LambdaQueryWrapper<DispatchTaskEntity>()
                .eq(DispatchTaskEntity::getId, taskId)
                .eq(DispatchTaskEntity::getDeleted, 0));
    }

    private DispatchTaskListItemResponse toTaskListItem(DispatchTaskEntity task) {
        return DispatchTaskListItemResponse.builder()
                .taskId(task.getId())
                .taskNo(task.getTaskNo())
                .orderId(task.getOrderId())
                .vehicleId(task.getVehicleId())
                .status(task.getStatus())
                .failReasonCode(task.getFailReasonCode())
                .failReasonMsg(task.getFailReasonMsg())
                .createdAt(task.getCreatedAt())
                .updatedAt(task.getUpdatedAt())
                .build();
    }

    private List<DispatchTaskListItemResponse> enrichedWithPriority(
            List<DispatchTaskListItemResponse> tasks,
            Map<Long, List<DispatchOpenExceptionBrief>> openByTaskId) {
        if (tasks.isEmpty()) {
            return List.of();
        }
        List<Long> orderIds = tasks.stream().map(DispatchTaskListItemResponse::getOrderId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, DispatchOrder> orderById = orderQueryService.findDispatchOrders(orderIds);
        LocalDateTime now = LocalDateTime.now();
        return tasks.stream()
                .map(task -> {
                    DispatchTaskListItemResponse enriched = enrichTaskListItem(
                            task, openByTaskId.getOrDefault(task.getTaskId(), List.of()));
                    DispatchOrder order = task.getOrderId() == null ? null : orderById.get(task.getOrderId());
                    enriched.setOrderPriority(order == null ? "P2" : order.priority());
                    if (order != null && order.routeId() != null) {
                        enriched.setRouteId(order.routeId());
                        dispatchRouteService.findRoute(order.routeId()).ifPresent(route -> {
                            enriched.setRouteCode(route.getRouteCode());
                            enriched.setRouteName(route.getRouteName());
                        });
                    }
                    LocalDateTime baseTime = task.getCreatedAt() != null ? task.getCreatedAt() : now;
                    enriched.setWaitMinutes(Math.max(0, Duration.between(baseTime, now).toMinutes()));
                    return enriched;
                })
                .toList();
    }

    private List<DispatchTaskListItemResponse> sortTasksByPriority(List<DispatchTaskListItemResponse> tasks) {
        return tasks.stream()
                .sorted(Comparator
                        .comparingInt((DispatchTaskListItemResponse task) -> priorityWeight(task.getOrderPriority()))
                        .thenComparingLong(task -> -(task.getWaitMinutes() == null ? 0L : task.getWaitMinutes()))
                        .thenComparing(DispatchTaskListItemResponse::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private int priorityWeight(String priority) {
        if (priority == null) {
            return 9;
        }
        return switch (priority.toUpperCase(Locale.ROOT)) {
            case "P0" -> 0;
            case "P1" -> 1;
            case "P2" -> 2;
            case "P3" -> 3;
            default -> 9;
        };
    }

    private DispatchTaskListItemResponse enrichTaskListItem(DispatchTaskListItemResponse task,
                                                            List<DispatchOpenExceptionBrief> openExceptions) {
        task.setOpenExceptions(openExceptions);
        task.setOpenExceptionCount(openExceptions.size());
        task.setPrimaryOpenException(openExceptions.isEmpty() ? null : openExceptions.getFirst());
        return task;
    }

    private DispatchOpenExceptionBrief toOpenExceptionBrief(DispatchExceptionRecordEntity exception) {
        return DispatchOpenExceptionBrief.builder()
                .exceptionId(exception.getId())
                .exceptionType(exception.getExceptionType())
                .exceptionMsg(exception.getExceptionMsg())
                .severity(exception.getSeverity())
                .exceptionStatus(exception.getExceptionStatus())
                .occurTime(exception.getOccurTime())
                .build();
    }

    private DispatchExceptionListItemResponse toExceptionListItem(DispatchExceptionRecordEntity exception,
                                                                  DispatchTaskEntity task) {
        return DispatchExceptionListItemResponse.builder()
                .id(exception.getId())
                .taskId(exception.getTaskId())
                .taskNo(task == null ? null : task.getTaskNo())
                .taskStatus(task == null ? null : task.getStatus())
                .taskFailReasonCode(task == null ? null : task.getFailReasonCode())
                .taskFailReasonMsg(task == null ? null : task.getFailReasonMsg())
                .orderId(exception.getOrderId())
                .vehicleId(exception.getVehicleId())
                .exceptionType(exception.getExceptionType())
                .exceptionStatus(exception.getExceptionStatus())
                .exceptionMsg(exception.getExceptionMsg())
                .severity(exception.getSeverity())
                .resolveAction(exception.getResolveAction())
                .occurTime(exception.getOccurTime())
                .resolvedTime(exception.getResolvedTime())
                .resolverId(exception.getResolverId())
                .resolveRemark(exception.getResolveRemark())
                .aggCount(exception.getAggCount())
                .createdAt(exception.getCreatedAt())
                .updatedAt(exception.getUpdatedAt())
                .build();
    }
}
