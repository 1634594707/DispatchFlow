package com.fsd.dispatch.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public interface DispatchAssistantSnapshotService {

    SnapshotView latestByOrder(Long orderId);

    SnapshotStats snapshotStats(int limit);

    record SnapshotView(Long orderId,
                        String orderNo,
                        String policyId,
                        String policyVersion,
                        String failReason,
                        Integer candidateTotal,
                        Integer freshTelemetryCount,
                        Integer socEligibleCount,
                        Integer socChainEligibleCount,
                        Integer reachableCount,
                        Integer candidateEvaluated,
                        String winnerVehicleCode,
                        BigDecimal winnerScore,
                        BigDecimal runnerUpScore,
                        BigDecimal scoreGap,
                        Integer tieCount,
                        String candidatesJson,
                        String shadowPolicyId,
                        Integer shadowAgreed,
                        BigDecimal shadowRegret,
                        LocalDateTime generatedAt) {
    }

    record SnapshotStats(int sampled,
                         double meanCandidateTotal,
                         double shadowAgreedRate,
                         int shadowRows) {
    }
}
