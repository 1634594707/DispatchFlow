package com.fsd.dispatch.service;

import java.time.LocalDateTime;
import java.util.List;

public interface ChargingAnalyticsService {

    Overview overview(Long parkId);

    record Overview(List<ActiveSession> activeSessions, long occupiedPileCount, long totalPileCount,
                    double avgChargeSpeedPerHour, long activeSwapSessionCount, long totalChargeDurationMinutes,
                    long totalSwapDurationMinutes, List<ChargeHistory> recentHistory) {}

    record ActiveSession(Long sessionId, Long vehicleId, String vehicleCode, Long chargingPileId, String pileCode,
                         Integer startSoc, Integer currentSoc, LocalDateTime startTime, long elapsedMinutes) {}

    record ChargeHistory(Long sessionId, Long vehicleId, String vehicleCode, String pileCode, Integer startSoc,
                         Integer endSoc, LocalDateTime startTime, LocalDateTime endTime, long durationMinutes,
                         Double chargeSpeedPerHour) {}
}
