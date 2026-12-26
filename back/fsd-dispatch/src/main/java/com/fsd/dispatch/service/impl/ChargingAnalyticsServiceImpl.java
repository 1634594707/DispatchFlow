package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.common.enums.ChargingSessionStatus;
import com.fsd.dispatch.entity.BatterySwapSessionEntity;
import com.fsd.dispatch.entity.ChargingPileEntity;
import com.fsd.dispatch.entity.ChargingSessionEntity;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.mapper.BatterySwapSessionMapper;
import com.fsd.dispatch.mapper.ChargingPileMapper;
import com.fsd.dispatch.mapper.ChargingSessionMapper;
import com.fsd.dispatch.service.ChargingAnalyticsService;
import com.fsd.vehicle.dto.FleetVehicle;
import com.fsd.vehicle.service.FleetVehicleQueryService;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class ChargingAnalyticsServiceImpl implements ChargingAnalyticsService {

    private static final int HISTORY_LIMIT = 20;

    private final ChargingSessionMapper chargingSessionMapper;
    private final BatterySwapSessionMapper batterySwapSessionMapper;
    private final ChargingPileMapper chargingPileMapper;
    private final FleetVehicleQueryService fleetQueryService;
    private final FleetRuntimeService fleetRuntimeService;

    public ChargingAnalyticsServiceImpl(ChargingSessionMapper chargingSessionMapper,
                                        BatterySwapSessionMapper batterySwapSessionMapper,
                                        ChargingPileMapper chargingPileMapper,
                                        FleetVehicleQueryService fleetQueryService,
                                        FleetRuntimeService fleetRuntimeService) {
        this.chargingSessionMapper = chargingSessionMapper;
        this.batterySwapSessionMapper = batterySwapSessionMapper;
        this.chargingPileMapper = chargingPileMapper;
        this.fleetQueryService = fleetQueryService;
        this.fleetRuntimeService = fleetRuntimeService;
    }

    @Override
    public Overview overview(Long parkId) {
        List<ChargingSessionEntity> activeSessions = chargingSessionMapper.selectList(
                new LambdaQueryWrapper<ChargingSessionEntity>()
                        .eq(ChargingSessionEntity::getDeleted, 0)
                        .eq(ChargingSessionEntity::getSessionStatus, ChargingSessionStatus.ACTIVE.name())
                        .eq(parkId != null, ChargingSessionEntity::getParkId, parkId)
                        .orderByDesc(ChargingSessionEntity::getStartTime));

        Map<Long, FleetVehicle> vehicles = fleetQueryService.listActive(parkId)
                .stream()
                .collect(Collectors.toMap(FleetVehicle::getId, Function.identity(), (a, b) -> a));
        Map<Long, ChargingPileEntity> piles = chargingPileMapper.selectList(new LambdaQueryWrapper<ChargingPileEntity>()
                        .eq(ChargingPileEntity::getDeleted, 0)
                        .eq(parkId != null, ChargingPileEntity::getParkId, parkId))
                .stream()
                .collect(Collectors.toMap(ChargingPileEntity::getId, Function.identity(), (a, b) -> a));

        LocalDateTime now = LocalDateTime.now();
        List<ActiveSession> activeItems = activeSessions.stream()
                .map(session -> {
                    FleetVehicle vehicle = vehicles.get(session.getVehicleId());
                    ChargingPileEntity pile = piles.get(session.getChargingPileId());
                    Integer currentSoc = fleetRuntimeService.get(session.getVehicleId())
                            .map(runtime -> runtime.getSoc())
                            .orElse(session.getStartSoc());
                    return new ActiveSession(session.getId(), session.getVehicleId(),
                            vehicle == null ? String.valueOf(session.getVehicleId()) : vehicle.getVehicleCode(),
                            session.getChargingPileId(),
                            pile == null ? String.valueOf(session.getChargingPileId()) : pile.getPileCode(),
                            session.getStartSoc(), currentSoc, session.getStartTime(),
                            Math.max(0, Duration.between(session.getStartTime(), now).toMinutes()));
                })
                .toList();

        long totalPiles = piles.size();
        long occupied = activeSessions.stream().map(ChargingSessionEntity::getChargingPileId).distinct().count();

        Page<ChargingSessionEntity> recentCompletedPage = chargingSessionMapper.selectPage(
                new Page<>(1, HISTORY_LIMIT, false),
                new LambdaQueryWrapper<ChargingSessionEntity>()
                        .eq(ChargingSessionEntity::getDeleted, 0)
                        .eq(ChargingSessionEntity::getSessionStatus, ChargingSessionStatus.COMPLETED.name())
                        .eq(parkId != null, ChargingSessionEntity::getParkId, parkId)
                        .orderByDesc(ChargingSessionEntity::getEndTime));
        List<ChargingSessionEntity> recentCompleted = recentCompletedPage.getRecords();

        List<ChargeHistory> history = recentCompleted.stream()
                .map(session -> toHistoryItem(session, vehicles, piles))
                .toList();

        double avgSpeed = history.stream()
                .map(ChargeHistory::chargeSpeedPerHour)
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0D);

        // 换电指标沿用全局口径，充电会话和桩按园区筛选。
        long activeSwaps = batterySwapSessionMapper.selectCount(new LambdaQueryWrapper<BatterySwapSessionEntity>()
                .eq(BatterySwapSessionEntity::getStatus, "IN_PROGRESS"));
        Page<BatterySwapSessionEntity> completedSwapsPage = batterySwapSessionMapper.selectPage(
                new Page<>(1, HISTORY_LIMIT, false),
                new LambdaQueryWrapper<BatterySwapSessionEntity>()
                        .eq(BatterySwapSessionEntity::getStatus, "COMPLETED")
                        .orderByDesc(BatterySwapSessionEntity::getFinishedAt));
        List<BatterySwapSessionEntity> completedSwaps = completedSwapsPage.getRecords();
        long chargeDuration = history.stream().mapToLong(ChargeHistory::durationMinutes).sum();
        long swapDuration = completedSwaps.stream()
                .filter(swap -> swap.getStartedAt() != null && swap.getFinishedAt() != null)
                .mapToLong(swap -> Duration.between(swap.getStartedAt(), swap.getFinishedAt()).toMinutes())
                .sum();
        return new Overview(activeItems, occupied, totalPiles, round1(avgSpeed), activeSwaps,
                chargeDuration, swapDuration, history);
    }

    private ChargeHistory toHistoryItem(ChargingSessionEntity session, Map<Long, FleetVehicle> vehicles,
                                        Map<Long, ChargingPileEntity> piles) {
        FleetVehicle vehicle = vehicles.get(session.getVehicleId());
        ChargingPileEntity pile = piles.get(session.getChargingPileId());
        long minutes = session.getStartTime() != null && session.getEndTime() != null
                ? Duration.between(session.getStartTime(), session.getEndTime()).toMinutes()
                : 0L;
        Double speed = null;
        if (minutes > 0 && session.getStartSoc() != null && session.getEndSoc() != null) {
            speed = round1((session.getEndSoc() - session.getStartSoc()) * 60.0 / minutes);
        }
        return new ChargeHistory(session.getId(), session.getVehicleId(),
                vehicle == null ? String.valueOf(session.getVehicleId()) : vehicle.getVehicleCode(),
                pile == null ? String.valueOf(session.getChargingPileId()) : pile.getPileCode(),
                session.getStartSoc(), session.getEndSoc(), session.getStartTime(), session.getEndTime(), minutes, speed);
    }

    private double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
