package com.fsd.admin.scheduler;

import com.fsd.dispatch.service.PeakModeService;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class PeakModeCronScheduler {

    private static final Logger log = LoggerFactory.getLogger(PeakModeCronScheduler.class);

    /** 没有结束 cron 的 PEAK 超时自动回落 —— 计数是这条兜底唯一对外可见的痕迹。 */
    static final String AUTO_RESET_METRIC = "dispatchflow.peak.auto_reset";

    /** 高峰档有没有时间来源（no_time_source / peak_without_schedule / invalid_cron）。 */
    static final String SCHEDULE_METRIC = "dispatchflow.peak.schedule";

    private final PeakModeService peakModeService;
    private final MeterRegistry registry;
    private final Duration maxPeakDuration;

    public PeakModeCronScheduler(PeakModeService peakModeService,
                                 MeterRegistry registry,
                                 @Value("${fsd.peak-mode.max-peak-duration-minutes:120}") long maxPeakDurationMinutes) {
        this.peakModeService = peakModeService;
        this.registry = registry;
        this.maxPeakDuration = Duration.ofMinutes(Math.max(1L, maxPeakDurationMinutes));
    }

    @Scheduled(fixedDelayString = "${fsd.peak-mode.cron-check-ms:60000}")
    @Transactional
    public void applyScheduledPeakModes() {
        List<PeakModeService.PeakModeStateView> states = peakModeService.listStates();
        LocalDateTime now = LocalDateTime.now();
        for (PeakModeService.PeakModeStateView state : states) {
            if (shouldFire(state.scheduleCron(), state.lastSchedulePeakAt(), now, state.parkId())) {
                peakModeService.setMode(
                        state.parkId(),
                        "PEAK",
                        state.templateCode(),
                        state.scheduleCron(),
                        state.scheduleEndCron());
                peakModeService.stampPeakFired(state.parkId(), now);
                log.info("Peak mode cron activated parkId={}", state.parkId());
            }
            if (shouldFire(state.scheduleEndCron(), state.lastScheduleEndAt(), now, state.parkId())) {
                peakModeService.setMode(
                        state.parkId(),
                        "NORMAL",
                        state.templateCode(),
                        state.scheduleCron(),
                        state.scheduleEndCron());
                peakModeService.stampEndFired(state.parkId(), now);
                log.info("Peak mode cron deactivated parkId={}", state.parkId());
            }
            // §7.2：两条 cron 都为 NULL 时 shouldFire 恒 false ⇒ 高峰档没有任何时间来源，而 mode 已经是
            // PEAK 的园区（本地演示库 park 2 正是：mode=PEAK、两条 cron 全 NULL）**没有任何出口**，
            // peakSocDamping / peakDistanceFactor 会长期生效却没人知道是谁开的。规则：
            // **没有 schedule_end_cron 的 PEAK 必须有上限时长**，超时回落 NORMAL；有结束 cron 时不越权。
            if (isStuckPeak(state, now)) {
                peakModeService.setMode(
                        state.parkId(),
                        "NORMAL",
                        state.templateCode(),
                        state.scheduleCron(),
                        state.scheduleEndCron());
                peakModeService.stampEndFired(state.parkId(), now);
                registry.counter(AUTO_RESET_METRIC, "park", String.valueOf(state.parkId())).increment();
                log.warn("peak mode auto-reset: parkId={} 停在 PEAK 且没有 schedule_end_cron，"
                        + "已超过 {} 分钟，回落 NORMAL（要长期高峰请配 cron）",
                        state.parkId(), maxPeakDuration.toMinutes());
            } else if (!hasCron(state)) {
                // 没有任何时间来源：要么"高峰从未生效"，要么"高峰下不来"——两种都不该是静默的
                registry.counter(SCHEDULE_METRIC, "park", String.valueOf(state.parkId()),
                        "state", "PEAK".equalsIgnoreCase(state.mode())
                                ? "peak_without_schedule" : "no_time_source").increment();
            }
        }
    }

    /** 停在 PEAK、没有结束 cron、且已超过上限时长 —— 只有这一种情况兜底会动手。 */
    private boolean isStuckPeak(PeakModeService.PeakModeStateView state, LocalDateTime now) {
        if (!"PEAK".equalsIgnoreCase(state.mode()) || hasText(state.scheduleEndCron())) {
            return false;
        }
        LocalDateTime since = state.enabledAt() != null ? state.enabledAt() : state.updatedAt();
        return since != null && since.plus(maxPeakDuration).isBefore(now);
    }

    private boolean hasCron(PeakModeService.PeakModeStateView state) {
        return hasText(state.scheduleCron()) || hasText(state.scheduleEndCron());
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private boolean shouldFire(String cronExpression, LocalDateTime lastFiredAt, LocalDateTime now, Long parkId) {
        if (cronExpression == null || cronExpression.isBlank()) {
            return false;
        }
        try {
            CronExpression cron = CronExpression.parse(cronExpression);
            LocalDateTime last = lastFiredAt == null ? now.minusMinutes(2) : lastFiredAt;
            LocalDateTime next = cron.next(last);
            return next != null && !next.isAfter(now);
        } catch (IllegalArgumentException ex) {
            // cron 写错以前是"静默不触发"，和"没配 cron"长得一模一样 ⇒ 必须可区分
            registry.counter(SCHEDULE_METRIC, "park", String.valueOf(parkId), "state", "invalid_cron").increment();
            return false;
        }
    }
}
