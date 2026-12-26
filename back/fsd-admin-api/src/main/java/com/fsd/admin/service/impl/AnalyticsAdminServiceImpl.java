package com.fsd.admin.service.impl;

import com.fsd.admin.service.AnalyticsAdminService;
import com.fsd.common.exception.BusinessException;
import com.fsd.admin.service.AdminParkScopeService;
import com.fsd.admin.vo.AdminAnalyticsChargingHistoryItem;
import com.fsd.admin.vo.AdminAnalyticsChainKpiResponse;
import com.fsd.admin.vo.AdminAnalyticsChargingOverviewResponse;
import com.fsd.admin.vo.AdminAnalyticsChargingSessionItem;
import com.fsd.admin.vo.AdminAnalyticsDailySummaryResponse;
import com.fsd.admin.vo.AdminAnalyticsEfficiencyResponse;
import com.fsd.admin.vo.AdminAnalyticsEnergyForecastHourPoint;
import com.fsd.admin.vo.AdminAnalyticsEnergyForecastResponse;
import com.fsd.admin.vo.AdminAnalyticsEnergyForecastStationItem;
import com.fsd.admin.vo.AdminAnalyticsExceptionResponse;
import com.fsd.admin.vo.AdminAnalyticsHourlyPoint;
import com.fsd.admin.vo.AdminAnalyticsTrendPoint;
import com.fsd.admin.vo.AdminAnalyticsParkCompareItem;
import com.fsd.admin.vo.AdminAnalyticsTypeCount;
import com.fsd.admin.vo.AdminPeakCompareResponse;
import com.fsd.dispatch.config.EnergyForecastProperties;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.service.ChargingAnalyticsService;
import com.fsd.dispatch.service.DispatchAnalyticsQueryService;
import com.fsd.dispatch.service.DispatchAnalyticsQueryService.ExceptionSample;
import com.fsd.dispatch.service.DispatchAnalyticsQueryService.TaskSample;
import com.fsd.dispatch.service.DispatchAnalyticsQueryService.TimeOrder;
import com.fsd.dispatch.service.EnergyForecastService;
import com.fsd.order.service.OrderAdminQueryService;
import com.fsd.order.vo.OrderAdminListItemResponse;
import com.fsd.vehicle.dto.FleetVehicle;
import com.fsd.vehicle.service.FleetVehicleQueryService;
import com.fsd.vehicle.vo.VehicleAdminListItemResponse;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Paragraph;
import com.lowagie.text.pdf.PdfWriter;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.atomic.AtomicInteger;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class AnalyticsAdminServiceImpl implements AnalyticsAdminService {

    private static final DateTimeFormatter DAY_FMT = DateTimeFormatter.ofPattern("MM-dd");

    /** 单次导出最大数据行数（路线图 Phase 5）；超限提示改用报表计划/历史报表。 */
    @Value("${fsd.admin.export.max-rows:50000}")
    private int exportMaxRows;

    private final OrderAdminQueryService orderAdminQueryService;
    private final DispatchAnalyticsQueryService analytics;
    private final ChargingAnalyticsService chargingAnalytics;
    private final FleetVehicleQueryService fleetQueryService;
    private final FleetRuntimeService fleetRuntimeService;
    private final AdminParkScopeService adminParkScopeService;
    private final MeterRegistry meterRegistry;
    private final EnergyForecastService energyForecastService;
    private final EnergyForecastProperties energyForecastProperties;
    /** P1-1：调度指标的低 SOC 线等阈值统一从补能策略出口取（Redis 热更新 + YAML 回退）。 */
    private final com.fsd.dispatch.fleet.policy.FleetChargePolicy fleetChargePolicy;

    public AnalyticsAdminServiceImpl(OrderAdminQueryService orderAdminQueryService,
                                     DispatchAnalyticsQueryService analytics,
                                     ChargingAnalyticsService chargingAnalytics,
                                     FleetVehicleQueryService fleetQueryService,
                                     FleetRuntimeService fleetRuntimeService,
                                     AdminParkScopeService adminParkScopeService,
                                     MeterRegistry meterRegistry,
                                     EnergyForecastService energyForecastService,
                                     EnergyForecastProperties energyForecastProperties,
                                     com.fsd.dispatch.fleet.policy.FleetChargePolicy fleetChargePolicy) {
        this.orderAdminQueryService = orderAdminQueryService;
        this.analytics = analytics;
        this.chargingAnalytics = chargingAnalytics;
        this.fleetQueryService = fleetQueryService;
        this.fleetRuntimeService = fleetRuntimeService;
        this.adminParkScopeService = adminParkScopeService;
        this.meterRegistry = meterRegistry;
        this.energyForecastService = energyForecastService;
        this.energyForecastProperties = energyForecastProperties;
        this.fleetChargePolicy = fleetChargePolicy;
    }

    @Override
    public AdminAnalyticsEfficiencyResponse getEfficiency(String period, Long parkId) {
        String normalized = normalizePeriod(period);
        LocalDateTime start = rangeStart(normalized);
        List<OrderAdminListItemResponse> orders = orderAdminQueryService.listOrdersSince(start, parkId);
        List<TaskSample> tasks = filterTasksByPark(analytics.tasks(start, null), parkId);

        List<AdminAnalyticsTrendPoint> trend = buildOrderTrend(orders, normalized, start);
        double avgDuration = tasks.stream()
                .filter(task -> "SUCCESS".equals(task.status()))
                .filter(task -> task.startTime() != null && task.finishTime() != null)
                .mapToLong(task -> Duration.between(task.startTime(), task.finishTime()).toMinutes())
                .average()
                .orElse(0D);

        long busyTasks = tasks.stream().filter(task -> "EXECUTING".equals(task.status())).count();
        List<FleetVehicle> onlineFleet = fleetQueryService.listOnline()
                .stream()
                .filter(vehicle -> matchesFleetVehiclePark(vehicle, parkId))
                .toList();
        long onlineVehicles = onlineFleet.size();
        double utilization = onlineVehicles <= 0 ? 0D : (double) busyTasks / onlineVehicles;

        List<AdminAnalyticsHourlyPoint> peakHours = buildPeakHours(orders, tasks);
        com.fsd.admin.vo.AdminAnalyticsEfficiencyResponse.DispatchMetrics dispatchMetrics =
                buildDispatchMetrics(onlineFleet, orders);

        return AdminAnalyticsEfficiencyResponse.builder()
                .period(normalized)
                .orderCompletionTrend(trend)
                .avgTaskDurationMinutes(round1(avgDuration))
                .vehicleUtilizationRate(round1(utilization * 100))
                .peakHours(peakHours)
                .dispatchMetrics(dispatchMetrics)
                .build();
    }

    @Override
    public com.fsd.admin.vo.AdminAnalyticsStationHourResponse getStationHourlyDemand(String period, Long parkId) {
        String normalized = normalizePeriod(period);
        List<OrderAdminListItemResponse> orders = orderAdminQueryService.listOrdersSince(rangeStart(normalized), parkId);
        return com.fsd.admin.vo.AdminAnalyticsStationHourResponse.builder()
                .period(normalized)
                .rows(buildStationHourRows(orders))
                .build();
    }

    /**
     * P1-1：站点×小时聚合（页面 /station-hourly 与导出 dataset=station-hourly 共用本方法，天然一致）。
     * 站点 = 订单取货节点编码（pickupNodeCode，空记"未知"）；小时 = createdAt 本地小时；值为窗口内订单数。
     */
    java.util.List<com.fsd.admin.vo.AdminAnalyticsStationHourResponse.Row> buildStationHourRows(
            List<OrderAdminListItemResponse> orders) {
        java.util.Map<String, java.util.Map<Integer, Long>> byStationHour = new java.util.TreeMap<>();
        for (OrderAdminListItemResponse order : orders) {
            String station = order.getPickupNodeCode() == null || order.getPickupNodeCode().isBlank()
                    ? "未知"
                    : order.getPickupNodeCode();
            int hour = order.getCreatedAt() == null ? 0 : order.getCreatedAt().getHour();
            byStationHour.computeIfAbsent(station, key -> new java.util.TreeMap<>())
                    .merge(hour, 1L, Long::sum);
        }
        java.util.List<com.fsd.admin.vo.AdminAnalyticsStationHourResponse.Row> rows = new java.util.ArrayList<>();
        byStationHour.forEach((station, hours) -> hours.forEach((hour, count) -> rows.add(
                com.fsd.admin.vo.AdminAnalyticsStationHourResponse.Row.builder()
                        .station(station)
                        .hour(hour)
                        .orders(count)
                        .build())));
        return rows;
    }

    /**
     * P1-1：调度指标块。口径（页面与 {@code exportCsv("dispatch-metrics", ...)} 共用本方法，天然一致）：
     * <ul>
     *   <li>availableVehicles = 在线 && dispatchStatus=IDLE && SOC ≥ 最低可派线（补能策略出口）</li>
     *   <li>busyVehicles = dispatchStatus=BUSY；chargingVehicles = 运行态 ∈ {TO_CHARGING, CHARGING, WAIT_CHARGING}
     *       （8 态中的补能三态，来自 Redis 运行态，缺态的车不计入）</li>
     *   <li>manualPendingVehicles = 运行态含 MANUAL（手动接管）</li>
     *   <li>lowSocVehicles = 在线 && SOC &lt; 低电告警线——低 SOC 运力损失的代理口径（这些车即将退出可派集合）</li>
     *   <li>pendingOrders = 窗口内 status ∈ {CREATED, WAITING_DISPATCH}（未派 backlog）</li>
     *   <li>supplyDemandRatio = availableVehicles / max(pendingOrders, 1)，保留 2 位</li>
     * </ul>
     */
    /** 包级私有以便同包测试直测口径；页面与导出走同一方法，天然一致。 */
    com.fsd.admin.vo.AdminAnalyticsEfficiencyResponse.DispatchMetrics buildDispatchMetrics(
            List<FleetVehicle> onlineFleet, List<OrderAdminListItemResponse> orders) {
        int minAssignableSoc = fleetChargePolicy.minAssignableSoc();
        int lowSocLine = fleetChargePolicy.lowSocThreshold();
        java.util.List<Long> vehicleIds = onlineFleet.stream().map(FleetVehicle::getId).toList();
        java.util.Map<Long, com.fsd.dispatch.fleet.model.FleetRuntime> runtimes =
                fleetRuntimeService.getBatch(vehicleIds);

        long available = 0L;
        long busy = 0L;
        long charging = 0L;
        long manual = 0L;
        long lowSoc = 0L;
        for (FleetVehicle vehicle : onlineFleet) {
            String dispatchStatus = vehicle.getDispatchStatus();
            Integer soc = vehicle.getBatteryLevel();
            if ("BUSY".equals(dispatchStatus)) {
                busy++;
            }
            if ("IDLE".equals(dispatchStatus) && soc != null && soc >= minAssignableSoc) {
                available++;
            }
            if (soc != null && soc < lowSocLine) {
                lowSoc++;
            }
            com.fsd.dispatch.fleet.model.FleetRuntime runtime = runtimes.get(vehicle.getId());
            String stage = runtime == null ? null : runtime.getRuntimeStage();
            if (stage != null) {
                if ("TO_CHARGING".equals(stage) || "CHARGING".equals(stage) || "WAIT_CHARGING".equals(stage)) {
                    charging++;
                }
                if (stage.contains("MANUAL")) {
                    manual++;
                }
            }
        }
        long pending = orders.stream()
                .filter(order -> "CREATED".equals(order.getStatus())
                        || "WAITING_DISPATCH".equals(order.getStatus()))
                .count();
        double ratio = pending <= 0 ? available : Math.round(available / (double) pending * 100D) / 100D;
        return com.fsd.admin.vo.AdminAnalyticsEfficiencyResponse.DispatchMetrics.builder()
                .availableVehicles(available)
                .busyVehicles(busy)
                .chargingVehicles(charging)
                .manualPendingVehicles(manual)
                .lowSocVehicles(lowSoc)
                .pendingOrders(pending)
                .supplyDemandRatio(ratio)
                .build();
    }

    @Override
    public AdminAnalyticsExceptionResponse getExceptionAnalysis(String period, Long parkId) {
        String normalized = normalizePeriod(period);
        LocalDateTime start = rangeStart(normalized);
        List<ExceptionSample> exceptions = analytics.exceptions(start, null, TimeOrder.OLDEST_FIRST).stream()
                .filter(item -> adminParkScopeService.matchesOrder(item.orderId(), parkId))
                .toList();

        long total = exceptions.size();
        List<AdminAnalyticsTypeCount> typeDistribution = exceptions.stream()
                .collect(Collectors.groupingBy(ExceptionSample::exceptionType, Collectors.counting()))
                .entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .map(entry -> AdminAnalyticsTypeCount.builder()
                        .type(entry.getKey())
                        .count(entry.getValue())
                        .ratio(total == 0 ? 0D : round1(entry.getValue() * 100.0 / total))
                        .build())
                .toList();

        List<AdminAnalyticsTrendPoint> trend = buildExceptionTrend(exceptions, normalized, start);

        double avgResolution = exceptions.stream()
                .filter(item -> item.resolvedTime() != null && item.occurTime() != null)
                .mapToLong(item -> Duration.between(item.occurTime(), item.resolvedTime()).toMinutes())
                .average()
                .orElse(0D);

        List<AdminAnalyticsTypeCount> rootCauseHints = typeDistribution.stream().limit(5).toList();

        return AdminAnalyticsExceptionResponse.builder()
                .period(normalized)
                .typeDistribution(typeDistribution)
                .exceptionTrend(trend)
                .avgResolutionMinutes(round1(avgResolution))
                .rootCauseHints(rootCauseHints)
                .build();
    }

    @Override
    public AdminAnalyticsDailySummaryResponse getDailySummary(LocalDate date, Long parkId) {
        LocalDate target = date == null ? LocalDate.now() : date;
        LocalDateTime dayStart = target.atStartOfDay();
        LocalDateTime dayEnd = target.plusDays(1).atStartOfDay();
        LocalDateTime prevStart = target.minusDays(1).atStartOfDay();
        LocalDateTime weekStart = target.minusDays(7).atStartOfDay();
        LocalDateTime weekEnd = target.minusDays(6).atStartOfDay();

        List<OrderAdminListItemResponse> todayOrders = orderAdminQueryService.listOrdersBetween(dayStart, dayEnd, parkId);
        List<OrderAdminListItemResponse> yesterdayOrders = orderAdminQueryService.listOrdersBetween(prevStart, dayStart, parkId);
        List<OrderAdminListItemResponse> weekAgoOrders = orderAdminQueryService.listOrdersBetween(weekStart, weekEnd, parkId);

        long orderTotal = todayOrders.size();
        long orderCompleted = todayOrders.stream().filter(o -> "COMPLETED".equals(o.getStatus())).count();
        List<TaskSample> todayTasks = filterTasksByPark(analytics.tasks(dayStart, dayEnd), parkId);
        long taskSuccess = todayTasks.stream().filter(t -> "SUCCESS".equals(t.status())).count();

        List<ExceptionSample> todayExceptions = analytics.exceptions(dayStart, dayEnd, TimeOrder.OLDEST_FIRST).stream()
                .filter(item -> adminParkScopeService.matchesOrder(item.orderId(), parkId))
                .toList();
        long openCount = todayExceptions.stream().filter(e -> "OPEN".equals(e.exceptionStatus())).count();
        long resolvedCount = todayExceptions.stream().filter(e -> !"OPEN".equals(e.exceptionStatus())).count();

        double todayRate = orderTotal == 0 ? 0D : (double) orderCompleted / orderTotal;
        double yesterdayRate = yesterdayOrders.isEmpty() ? 0D
                : (double) yesterdayOrders.stream().filter(o -> "COMPLETED".equals(o.getStatus())).count()
                / yesterdayOrders.size();
        double weekRate = weekAgoOrders.isEmpty() ? 0D
                : (double) weekAgoOrders.stream().filter(o -> "COMPLETED".equals(o.getStatus())).count()
                / weekAgoOrders.size();

        List<String> highlights = new ArrayList<>();
        if (openCount > 0) {
            highlights.add(String.format("当日产生 %d 条未关闭异常", openCount));
        }
        if (taskSuccess > 0) {
            highlights.add(String.format("完成任务 %d 个", taskSuccess));
        }
        if (orderCompleted > 0) {
            highlights.add(String.format("完成订单 %d 单，完成率 %.1f%%", orderCompleted, todayRate * 100));
        }
        if (highlights.isEmpty()) {
            highlights.add("当日运营平稳，暂无显著事件");
        }

        return AdminAnalyticsDailySummaryResponse.builder()
                .date(target.toString())
                .orderTotal(orderTotal)
                .orderCompleted(orderCompleted)
                .orderCompletionRate(round1(todayRate * 100))
                .taskTotal(todayTasks.size())
                .taskSuccess(taskSuccess)
                .openExceptionCount(openCount)
                .resolvedExceptionCount(resolvedCount)
                .dayOverDayOrderRate(round1((todayRate - yesterdayRate) * 100))
                .weekOverWeekOrderRate(round1((todayRate - weekRate) * 100))
                .highlightEvents(highlights)
                .build();
    }

    @Override
    public AdminAnalyticsChargingOverviewResponse getChargingOverview() {
        return getChargingOverview(null);
    }

    @Override
    public AdminAnalyticsChargingOverviewResponse getChargingOverview(Long parkId) {
        var overview = chargingAnalytics.overview(parkId);
        return AdminAnalyticsChargingOverviewResponse.builder()
                .activeSessions(overview.activeSessions().stream().map(session -> AdminAnalyticsChargingSessionItem.builder()
                        .sessionId(session.sessionId())
                        .vehicleId(session.vehicleId())
                        .vehicleCode(session.vehicleCode())
                        .chargingPileId(session.chargingPileId())
                        .pileCode(session.pileCode())
                        .startSoc(session.startSoc())
                        .currentSoc(session.currentSoc())
                        .startTime(session.startTime())
                        .elapsedMinutes(session.elapsedMinutes())
                        .build()).toList())
                .activeSessionCount(overview.activeSessions().size())
                .occupiedPileCount(overview.occupiedPileCount())
                .totalPileCount(overview.totalPileCount())
                .avgChargeSpeedPerHour(overview.avgChargeSpeedPerHour())
                .activeSwapSessionCount(overview.activeSwapSessionCount())
                .totalChargeDurationMinutes(overview.totalChargeDurationMinutes())
                .totalSwapDurationMinutes(overview.totalSwapDurationMinutes())
                .recentHistory(overview.recentHistory().stream().map(session -> AdminAnalyticsChargingHistoryItem.builder()
                        .sessionId(session.sessionId())
                        .vehicleId(session.vehicleId())
                        .vehicleCode(session.vehicleCode())
                        .pileCode(session.pileCode())
                        .startSoc(session.startSoc())
                        .endSoc(session.endSoc())
                        .startTime(session.startTime())
                        .endTime(session.endTime())
                        .durationMinutes(session.durationMinutes())
                        .chargeSpeedPerHour(session.chargeSpeedPerHour())
                        .build()).toList())
                .build();
    }

    private record ExportFilter(String status, String orderNo, LocalDate day) {
    }

    @Override
    public String exportCsv(String dataset, String period, Long parkId,
                            String status, String orderNo, String date) {
        String normalized = normalizePeriod(period);
        LocalDate day = parseExportDate(date);
        ExportFilter filter = new ExportFilter(
                status == null || status.isBlank() ? null : status.trim(),
                orderNo == null || orderNo.isBlank() ? null : orderNo.trim(),
                day);
        AtomicInteger rows = new AtomicInteger();
        String datasetTag = dataset == null ? "unknown" : dataset.toLowerCase(Locale.ROOT);
        try {
            return doExportCsv(dataset, normalized, parkId, rows, datasetTag, filter);
        } catch (BusinessException ex) {
            meterRegistry.counter("dispatchflow.export.requests",
                    "dataset", datasetTag, "result", ex.getCode()).increment();
            throw ex;
        } catch (Exception ex) {
            meterRegistry.counter("dispatchflow.export.requests",
                    "dataset", datasetTag, "result", "error").increment();
            throw ex;
        } finally {
            if (rows.get() > 0) {
                meterRegistry.counter("dispatchflow.export.rows", "dataset", datasetTag).increment(rows.get());
            }
            meterRegistry.counter("dispatchflow.export.requests",
                    "dataset", datasetTag, "result", "completed").increment();
        }
    }

    private LocalDate parseExportDate(String date) {
        if (date == null || date.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(date.trim());
        } catch (java.time.format.DateTimeParseException ex) {
            throw new BusinessException("INVALID_PARAMETER", "日期格式应为 yyyy-MM-dd");
        }
    }

    private String doExportCsv(String dataset, String normalized, Long parkId,
                               AtomicInteger rows, String datasetTag, ExportFilter filter) {
        StringBuilder sb = new StringBuilder();
        LocalDateTime windowStart = filter.day() != null ? filter.day().atStartOfDay() : rangeStart(normalized);
        LocalDateTime windowEnd = filter.day() != null
                ? filter.day().plusDays(1).atStartOfDay()
                : LocalDateTime.now().plusDays(1);
        switch (dataset == null ? "" : dataset.toLowerCase(Locale.ROOT)) {
            case "orders" -> {
                sb.append("orderNo,status,priority,createdAt\n");
                orderAdminQueryService.listOrdersSince(windowStart, parkId).stream()
                        .filter(order -> inWindow(order.getCreatedAt(), windowStart, windowEnd)
                                && matchesExportValue(order.getStatus(), filter.status())
                                && matchesExportContains(order.getOrderNo(), filter.orderNo()))
                        .forEach(order -> appendRow(sb, rows, () -> sb.append(csv(order.getOrderNo())).append(',')
                                .append(csv(order.getStatus())).append(',')
                                .append(csv(order.getPriority())).append(',')
                                .append(order.getCreatedAt()).append('\n')));
            }
            case "tasks" -> {
                sb.append("taskNo,status,orderId,vehicleId,createdAt,finishTime\n");
                analytics.tasks(windowStart, null).stream()
                        .filter(task -> adminParkScopeService.matchesOrder(task.orderId(), parkId))
                        .filter(task -> inWindow(task.createdAt(), windowStart, windowEnd)
                                && matchesExportValue(task.status(), filter.status()))
                        .forEach(task -> appendRow(sb, rows, () -> sb.append(csv(task.taskNo())).append(',')
                                .append(csv(task.status())).append(',')
                                .append(task.orderId()).append(',')
                                .append(task.vehicleId()).append(',')
                                .append(task.createdAt()).append(',')
                                .append(task.finishTime()).append('\n')));
            }
            case "exceptions" -> {
                sb.append("exceptionType,status,severity,occurTime,resolvedTime\n");
                analytics.exceptions(windowStart, null, TimeOrder.NEWEST_FIRST).stream()
                        .filter(item -> adminParkScopeService.matchesOrder(item.orderId(), parkId))
                        .filter(item -> inWindow(item.occurTime(), windowStart, windowEnd)
                                && matchesExportValue(item.exceptionStatus(), filter.status()))
                        .forEach(item -> appendRow(sb, rows, () -> sb.append(csv(item.exceptionType())).append(',')
                                .append(csv(item.exceptionStatus())).append(',')
                                .append(csv(item.severity())).append(',')
                                .append(item.occurTime()).append(',')
                                .append(item.resolvedTime()).append('\n')));
            }
            case "vehicles" -> {
                sb.append("vehicleCode,vehicleName,onlineStatus,dispatchStatus,batteryLevel\n");
                fleetQueryService.listActiveByCode()
                        .stream()
                        .filter(vehicle -> matchesFleetVehiclePark(vehicle, parkId))
                        .forEach(vehicle -> appendRow(sb, rows, () -> sb.append(csv(vehicle.getVehicleCode())).append(',')
                                .append(csv(vehicle.getVehicleName())).append(',')
                                .append(csv(vehicle.getOnlineStatus())).append(',')
                                .append(csv(vehicle.getDispatchStatus())).append(',')
                                .append(vehicle.getBatteryLevel()).append('\n')));
            }
            case "dispatch-metrics" -> {
                // P1-1：与 getEfficiency 的 dispatchMetrics 共用 buildDispatchMetrics——页面与导出同口径
                String normalizedPeriod = normalized;
                List<FleetVehicle> fleet = fleetQueryService.listOnline()
                        .stream()
                        .filter(vehicle -> matchesFleetVehiclePark(vehicle, parkId))
                        .toList();
                var metrics = buildDispatchMetrics(fleet,
                        orderAdminQueryService.listOrdersSince(rangeStart(normalizedPeriod), parkId));
                sb.append("metric,value\n");
                appendRow(sb, rows, () -> sb.append("availableVehicles,").append(metrics.getAvailableVehicles()).append('\n'));
                appendRow(sb, rows, () -> sb.append("busyVehicles,").append(metrics.getBusyVehicles()).append('\n'));
                appendRow(sb, rows, () -> sb.append("chargingVehicles,").append(metrics.getChargingVehicles()).append('\n'));
                appendRow(sb, rows, () -> sb.append("manualPendingVehicles,").append(metrics.getManualPendingVehicles()).append('\n'));
                appendRow(sb, rows, () -> sb.append("lowSocVehicles,").append(metrics.getLowSocVehicles()).append('\n'));
                appendRow(sb, rows, () -> sb.append("pendingOrders,").append(metrics.getPendingOrders()).append('\n'));
                appendRow(sb, rows, () -> sb.append("supplyDemandRatio,").append(metrics.getSupplyDemandRatio()).append('\n'));
            }
            case "station-hourly" -> {
                // P1-1：与页面 /station-hourly 共用 buildStationHourRows——页面与导出同口径
                com.fsd.admin.vo.AdminAnalyticsStationHourResponse demand =
                        getStationHourlyDemand(normalized, parkId);
                sb.append("station,hour,orders\n");
                for (com.fsd.admin.vo.AdminAnalyticsStationHourResponse.Row row : demand.getRows()) {
                    appendRow(sb, rows, () -> sb.append(csv(row.getStation())).append(',')
                            .append(row.getHour()).append(',')
                            .append(row.getOrders()).append('\n'));
                }
            }
            default -> throw new IllegalArgumentException("Unsupported dataset: " + dataset);
        }
        return sb.toString();
    }

    /** 追加一行并执行导出行数上限检查（路线图 Phase 5）。 */
    private void appendRow(StringBuilder sb, AtomicInteger rows, Runnable appender) {
        if (rows.incrementAndGet() > exportMaxRows) {
            throw new BusinessException("EXPORT_ROW_LIMIT_EXCEEDED",
                    "导出数据量超过上限（" + exportMaxRows + " 行），请缩小时间范围，或使用报表计划与历史报表下载");
        }
        appender.run();
    }

    private List<AdminAnalyticsTrendPoint> buildOrderTrend(List<OrderAdminListItemResponse> orders, String period, LocalDateTime start) {
        Map<String, List<OrderAdminListItemResponse>> grouped = groupByBucket(orders, OrderAdminListItemResponse::getCreatedAt, period, start);
        List<AdminAnalyticsTrendPoint> trend = new ArrayList<>();
        grouped.forEach((label, bucket) -> {
            long total = bucket.size();
            long completed = bucket.stream().filter(o -> "COMPLETED".equals(o.getStatus())).count();
            trend.add(AdminAnalyticsTrendPoint.builder()
                    .label(label)
                    .totalCount(total)
                    .completedCount(completed)
                    .completionRate(round1(total == 0 ? 0D : completed * 100.0 / total))
                    .build());
        });
        return trend;
    }

    private List<AdminAnalyticsTrendPoint> buildExceptionTrend(List<ExceptionSample> exceptions,
                                                                 String period,
                                                                 LocalDateTime start) {
        Map<String, List<ExceptionSample>> grouped = groupByBucket(
                exceptions, ExceptionSample::occurTime, period, start);
        List<AdminAnalyticsTrendPoint> trend = new ArrayList<>();
        grouped.forEach((label, bucket) -> trend.add(AdminAnalyticsTrendPoint.builder()
                .label(label)
                .totalCount(bucket.size())
                .completedCount(bucket.stream().filter(e -> !"OPEN".equals(e.exceptionStatus())).count())
                .completionRate(0D)
                .build()));
        return trend;
    }

    private List<AdminAnalyticsHourlyPoint> buildPeakHours(List<OrderAdminListItemResponse> orders, List<TaskSample> tasks) {
        Map<Integer, AdminAnalyticsHourlyPoint> points = new LinkedHashMap<>();
        for (int hour = 0; hour < 24; hour++) {
            points.put(hour, AdminAnalyticsHourlyPoint.builder().hour(hour).orderCount(0).taskCount(0).build());
        }
        orders.forEach(order -> {
            if (order.getCreatedAt() == null) {
                return;
            }
            int hour = order.getCreatedAt().getHour();
            AdminAnalyticsHourlyPoint point = points.get(hour);
            point.setOrderCount(point.getOrderCount() + 1);
        });
        tasks.forEach(task -> {
            if (task.createdAt() == null) {
                return;
            }
            int hour = task.createdAt().getHour();
            AdminAnalyticsHourlyPoint point = points.get(hour);
            point.setTaskCount(point.getTaskCount() + 1);
        });
        return points.values().stream()
                .sorted(Comparator.comparingInt(AdminAnalyticsHourlyPoint::getHour))
                .toList();
    }

    private <T> Map<String, List<T>> groupByBucket(List<T> items,
                                                   Function<T, LocalDateTime> timeExtractor,
                                                   String period,
                                                   LocalDateTime start) {
        Map<String, List<T>> grouped = new LinkedHashMap<>();
        long bucketCount = "month".equals(period) ? 30 : ("week".equals(period) ? 7 : 1);
        LocalDate startDate = start.toLocalDate();
        for (int i = 0; i < bucketCount; i++) {
            LocalDate day = startDate.plusDays(i);
            if (day.isAfter(LocalDate.now())) {
                break;
            }
            grouped.put(day.format(DAY_FMT), new ArrayList<>());
        }
        for (T item : items) {
            LocalDateTime time = timeExtractor.apply(item);
            if (time == null) {
                continue;
            }
            String key = time.toLocalDate().format(DAY_FMT);
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(item);
        }
        return grouped;
    }

    private String normalizePeriod(String period) {
        if (period == null || period.isBlank()) {
            return "week";
        }
        String normalized = period.toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "day", "week", "month" -> normalized;
            default -> "week";
        };
    }

    private LocalDateTime rangeStart(String period) {
        LocalDate today = LocalDate.now();
        return switch (period) {
            case "day" -> today.atStartOfDay();
            case "month" -> today.minusDays(29).atStartOfDay();
            default -> today.minusDays(6).atStartOfDay();
        };
    }

    @Override
    public List<AdminAnalyticsParkCompareItem> getParkComparison(String period) {
        LocalDateTime start = rangeStart(normalizePeriod(period));
        return analytics.compareParks(start).stream()
                .map(park -> AdminAnalyticsParkCompareItem.builder()
                        .parkId(park.parkId())
                        .parkName(park.parkName())
                        .orderCount(park.orderCount())
                        .taskSuccessCount(park.taskSuccessCount())
                        .openExceptionCount(park.openExceptionCount())
                        .build())
                .toList();
    }

    private List<TaskSample> filterTasksByPark(List<TaskSample> tasks, Long parkId) {
        if (parkId == null) {
            return tasks;
        }
        return tasks.stream()
                .filter(task -> adminParkScopeService.matchesOrder(task.orderId(), parkId))
                .toList();
    }

    private boolean matchesFleetVehiclePark(FleetVehicle vehicle, Long parkId) {
        if (parkId == null) {
            return true;
        }
        return adminParkScopeService.matchesVehicle(
                VehicleAdminListItemResponse.builder()
                        .vehicleId(vehicle.getId())
                        .parkId(vehicle.getParkId())
                        .currentOrderId(vehicle.getCurrentOrderId())
                        .currentTaskId(vehicle.getCurrentTaskId())
                        .build(),
                parkId);
    }

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private String csv(String value) {
        if (value == null) {
            return "";
        }
        String escaped = value.replace("\"", "\"\"");
        return "\"" + escaped + "\"";
    }

    private boolean inWindow(LocalDateTime timestamp, LocalDateTime start, LocalDateTime end) {
        return timestamp != null && !timestamp.isBefore(start) && timestamp.isBefore(end);
    }

    private boolean matchesExportValue(String actual, String expected) {
        return expected == null || expected.equals(actual);
    }

    private boolean matchesExportContains(String actual, String expected) {
        return expected == null || (actual != null && actual.contains(expected));
    }

    @Override
    public AdminAnalyticsChainKpiResponse getChainKpi(String period, Long parkId) {
        String normalized = normalizePeriod(period);
        LocalDateTime start = rangeStart(normalized);
        List<TaskSample> tasks = filterTasksByPark(analytics.tasks(start, null), parkId);
        List<TaskSample> success = tasks.stream()
                .filter(t -> "SUCCESS".equals(t.status()))
                .filter(t -> t.startTime() != null && t.finishTime() != null)
                .toList();
        double avgCompletion = success.stream()
                .mapToLong(t -> Duration.between(t.startTime(), t.finishTime()).toMinutes())
                .average()
                .orElse(0D);
        List<Long> waitMinutes = tasks.stream()
                .filter(t -> t.createdAt() != null && t.assignTime() != null)
                .map(t -> Duration.between(t.createdAt(), t.assignTime()).toMinutes())
                .sorted()
                .toList();
        double p50 = percentile(waitMinutes, 50);
        double p90 = percentile(waitMinutes, 90);
        long days = Math.max(1, java.time.temporal.ChronoUnit.DAYS.between(start.toLocalDate(), LocalDate.now()) + 1);
        long vehicleCount = fleetQueryService.listActive(null)
                .stream()
                .filter(v -> matchesFleetVehiclePark(v, parkId))
                .count();
        long successCount = success.size();
        double tasksPerVehiclePerDay = vehicleCount <= 0 ? 0D : (double) successCount / vehicleCount / days;
        return AdminAnalyticsChainKpiResponse.builder()
                .period(normalized)
                .parkId(parkId)
                .avgCompletionMinutes(round1(avgCompletion))
                .waitP50Minutes(round1(p50))
                .waitP90Minutes(round1(p90))
                .tasksPerVehiclePerDay(round1(tasksPerVehiclePerDay))
                .build();
    }

    @Override
    public AdminPeakCompareResponse getPeakCompare(String period, Long parkId) {
        String normalized = normalizePeriod(period);
        LocalDateTime start = rangeStart(normalized);
        List<TaskSample> tasks = filterTasksByPark(analytics.tasks(start, null), parkId);
        return AdminPeakCompareResponse.builder()
                .normalMode(buildChainKpiFromTasks(tasks, normalized, parkId, "NORMAL"))
                .peakMode(buildChainKpiFromTasks(tasks, normalized, parkId, "PEAK"))
                .build();
    }

    private AdminAnalyticsChainKpiResponse buildChainKpiFromTasks(List<TaskSample> tasks,
                                                                  String period,
                                                                  Long parkId,
                                                                  String peakMode) {
        List<TaskSample> filtered = tasks.stream()
                .filter(t -> peakMode.equalsIgnoreCase(t.peakModeAtFinish()))
                .filter(t -> "SUCCESS".equals(t.status()))
                .toList();
        double avgCompletion = filtered.stream()
                .filter(t -> t.startTime() != null && t.finishTime() != null)
                .mapToLong(t -> Duration.between(t.startTime(), t.finishTime()).toMinutes())
                .average()
                .orElse(0D);
        List<Long> waitMinutes = tasks.stream()
                .filter(t -> peakMode.equalsIgnoreCase(t.peakModeAtFinish()))
                .filter(t -> t.createdAt() != null && t.assignTime() != null)
                .map(t -> Duration.between(t.createdAt(), t.assignTime()).toMinutes())
                .sorted()
                .toList();
        long vehicleCount = fleetQueryService.listActive(null)
                .stream()
                .filter(v -> matchesFleetVehiclePark(v, parkId))
                .count();
        long days = Math.max(1, java.time.temporal.ChronoUnit.DAYS.between(rangeStart(period).toLocalDate(), LocalDate.now()) + 1);
        double tasksPerVehiclePerDay = vehicleCount <= 0 ? 0D : (double) filtered.size() / vehicleCount / days;
        return AdminAnalyticsChainKpiResponse.builder()
                .period(period)
                .parkId(parkId)
                .avgCompletionMinutes(round1(avgCompletion))
                .waitP50Minutes(round1(percentile(waitMinutes, 50)))
                .waitP90Minutes(round1(percentile(waitMinutes, 90)))
                .tasksPerVehiclePerDay(round1(tasksPerVehiclePerDay))
                .build();
    }

    @Override
    public AdminAnalyticsEnergyForecastResponse getEnergyForecast(LocalDate date, Long parkId) {
        LocalDate forecastDate = date == null ? LocalDate.now() : date;
        // 与既有 analytics 口径一致：parkId 为空时取默认园区（单园区部署下即唯一园区）
        Long resolvedParkId = parkId != null ? parkId : adminParkScopeService.resolveDefaultParkId();
        List<EnergyForecastService.StationHourlyProfile> profiles = resolvedParkId == null
                ? List.of()
                : energyForecastService.parkHourlyProfiles(forecastDate, resolvedParkId);

        double threshold = energyForecastProperties.getPressureThreshold();
        List<AdminAnalyticsEnergyForecastStationItem> stations = profiles.stream()
                .map(profile -> toEnergyForecastStation(profile, threshold))
                .sorted(Comparator.comparing(AdminAnalyticsEnergyForecastStationItem::getStationId,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();

        return AdminAnalyticsEnergyForecastResponse.builder()
                .enabled(energyForecastService.isEnabled())
                .pressureThreshold(threshold)
                .maxDataAgeHours(energyForecastProperties.getMaxDataAgeHours())
                .forecastDate(forecastDate)
                .parkId(resolvedParkId)
                .serverTime(LocalDateTime.now())
                .stationCount(stations.size())
                .anyData(!stations.isEmpty())
                .anyStale(stations.stream().anyMatch(AdminAnalyticsEnergyForecastStationItem::isStale))
                .stations(stations)
                .build();
    }

    private static AdminAnalyticsEnergyForecastStationItem toEnergyForecastStation(
            EnergyForecastService.StationHourlyProfile profile, double pressureThreshold) {
        List<AdminAnalyticsEnergyForecastHourPoint> hours = profile.hours().stream()
                .map(point -> AdminAnalyticsEnergyForecastHourPoint.builder()
                        .hourOfDay(point.hourOfDay())
                        .demandP50(point.demandP50())
                        .demandP90(point.demandP90())
                        .pressureP95(point.pressureP95())
                        .build())
                .toList();

        BigDecimal peakPressure = hours.stream()
                .map(AdminAnalyticsEnergyForecastHourPoint::getPressureP95)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(BigDecimal.ZERO);
        int peakHour = hours.stream()
                .filter(point -> point.getPressureP95() != null
                        && peakPressure.compareTo(point.getPressureP95()) == 0)
                .mapToInt(AdminAnalyticsEnergyForecastHourPoint::getHourOfDay)
                .findFirst()
                .orElse(0);
        BigDecimal peakP90 = hours.stream()
                .map(AdminAnalyticsEnergyForecastHourPoint::getDemandP90)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(BigDecimal.ZERO);

        return AdminAnalyticsEnergyForecastStationItem.builder()
                .parkId(profile.parkId())
                .stationId(profile.stationId())
                .stationCode(profile.stationCode())
                .modelVersion(profile.modelVersion())
                .generatedAt(profile.generatedAt())
                .stale(profile.stale())
                .sampleCount(profile.sampleCount())
                .hourCount(hours.size())
                .peakPressureP95(peakPressure)
                .peakHourOfDay(peakHour)
                .peakDemandP90(peakP90)
                .pressureThresholdExceeded(peakPressure.doubleValue() >= pressureThreshold)
                .hours(hours)
                .build();
    }

    @Override
    public byte[] exportPdf(LocalDate date, Long parkId) {
        LocalDate target = date == null ? LocalDate.now() : date;
        AdminAnalyticsDailySummaryResponse summary = getDailySummary(target, parkId);
        AdminAnalyticsEfficiencyResponse efficiency = getEfficiency("day", parkId);
        AdminAnalyticsChainKpiResponse chain = getChainKpi("day", parkId);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            Document document = new Document();
            PdfWriter.getInstance(document, out);
            document.open();
            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16);
            Font bodyFont = FontFactory.getFont(FontFactory.HELVETICA, 11);
            document.add(new Paragraph("DispatchFlow 运营日报", titleFont));
            document.add(new Paragraph("日期: " + summary.getDate(), bodyFont));
            document.add(new Paragraph("订单完成: " + summary.getOrderCompleted() + "/" + summary.getOrderTotal()
                    + " (" + summary.getOrderCompletionRate() + "%)", bodyFont));
            document.add(new Paragraph("平均任务时长: " + efficiency.getAvgTaskDurationMinutes() + " 分钟", bodyFont));
            document.add(new Paragraph("车辆利用率: " + efficiency.getVehicleUtilizationRate() + "%", bodyFont));
            document.add(new Paragraph("链路 KPI — 完成均时: " + chain.getAvgCompletionMinutes()
                    + " 分, 等待 P50/P90: " + chain.getWaitP50Minutes() + "/" + chain.getWaitP90Minutes()
                    + " 分, 单车日均: " + chain.getTasksPerVehiclePerDay(), bodyFont));
            document.close();
            return out.toByteArray();
        } catch (DocumentException ex) {
            throw new IllegalStateException("PDF export failed", ex);
        }
    }

    private static double percentile(List<Long> sorted, int pct) {
        if (sorted.isEmpty()) {
            return 0D;
        }
        int index = (int) Math.ceil(pct / 100.0 * sorted.size()) - 1;
        index = Math.max(0, Math.min(index, sorted.size() - 1));
        return sorted.get(index);
    }
}
