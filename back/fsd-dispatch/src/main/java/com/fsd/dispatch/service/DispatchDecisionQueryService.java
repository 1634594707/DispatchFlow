package com.fsd.dispatch.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fsd.dispatch.entity.DispatchDecisionSnapshotEntity;
import com.fsd.dispatch.mapper.DispatchDecisionSnapshotMapper;
import com.fsd.dispatch.vo.AdminDecisionExplainResponse;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/** 按任务或订单回看派车决策，快照的存储格式只在调度模块内解析。 */
@Service
public class DispatchDecisionQueryService {

    private final DispatchDecisionSnapshotMapper snapshotMapper;
    private final ObjectMapper objectMapper;

    public DispatchDecisionQueryService(DispatchDecisionSnapshotMapper snapshotMapper, ObjectMapper objectMapper) {
        this.snapshotMapper = snapshotMapper;
        this.objectMapper = objectMapper;
    }

    public List<AdminDecisionExplainResponse> latest(Long taskId, Long orderId, int limit) {
        if (taskId == null && orderId == null) {
            return List.of();
        }
        int boundedLimit = Math.max(1, Math.min(limit, 20));
        return snapshotMapper.selectList(new LambdaQueryWrapper<DispatchDecisionSnapshotEntity>()
                        .eq(taskId != null, DispatchDecisionSnapshotEntity::getTaskId, taskId)
                        .eq(taskId == null, DispatchDecisionSnapshotEntity::getOrderId, orderId)
                        .eq(DispatchDecisionSnapshotEntity::getDeleted, 0)
                        .orderByDesc(DispatchDecisionSnapshotEntity::getGeneratedAt)
                        .orderByDesc(DispatchDecisionSnapshotEntity::getId)
                        .last("LIMIT " + boundedLimit))
                .stream().map(this::toResponse).toList();
    }

    private AdminDecisionExplainResponse toResponse(DispatchDecisionSnapshotEntity row) {
        List<AdminDecisionExplainResponse.Candidate> candidates = readCandidates(row.getCandidatesJson());
        return AdminDecisionExplainResponse.builder()
                .snapshotId(row.getId())
                .taskId(row.getTaskId())
                .orderId(row.getOrderId())
                .orderNo(row.getOrderNo())
                .policyId(row.getPolicyId())
                .policyVersion(row.getPolicyVersion())
                .matchAlgorithm(row.getMatchAlgorithm())
                .roadGraphVersion(row.getRoadGraphVersion())
                .generatedAt(row.getGeneratedAt())
                .durationMicros(row.getDurationMicros())
                .failReason(row.getFailReason())
                .remark(row.getRemark())
                .funnel(AdminDecisionExplainResponse.Funnel.builder()
                        .candidateTotal(row.getCandidateTotal())
                        .freshTelemetry(row.getFreshTelemetryCount())
                        .socEligible(row.getSocEligibleCount())
                        .socChainEligible(row.getSocChainEligibleCount())
                        .reachable(row.getReachableCount())
                        .evaluated(row.getCandidateEvaluated())
                        .build())
                .winner(pickWinner(candidates, row.getWinnerVehicleId()))
                .runnerUpScore(row.getRunnerUpScore())
                .scoreGap(row.getScoreGap())
                .tieCount(row.getTieCount())
                .candidates(candidates)
                .shadow(row.getShadowPolicyId() == null ? null
                        : AdminDecisionExplainResponse.Shadow.builder()
                        .policyId(row.getShadowPolicyId())
                        .policyVersion(row.getShadowPolicyVersion())
                        .winnerCode(row.getShadowWinnerCode())
                        .agreed(row.getShadowAgreed() == null ? null : row.getShadowAgreed() == 1)
                        .regret(row.getShadowRegret())
                        .build())
                .build();
    }

    private static AdminDecisionExplainResponse.Candidate pickWinner(
            List<AdminDecisionExplainResponse.Candidate> candidates, Long winnerVehicleId) {
        if (candidates.isEmpty()) {
            return null;
        }
        if (winnerVehicleId == null) {
            return candidates.get(0);
        }
        return candidates.stream()
                .filter(candidate -> winnerVehicleId.equals(candidate.getVehicleId()))
                .findFirst()
                .orElse(candidates.get(0));
    }

    /** 快照里存的是写侧序列化的候选数组；解析失败只丢候选，不丢整条解释。 */
    private List<AdminDecisionExplainResponse.Candidate> readCandidates(String candidatesJson) {
        List<AdminDecisionExplainResponse.Candidate> candidates = new ArrayList<>();
        if (candidatesJson == null || candidatesJson.isBlank()) {
            return candidates;
        }
        try {
            JsonNode root = objectMapper.readTree(candidatesJson);
            if (!root.isArray()) {
                return candidates;
            }
            int rank = 1;
            for (JsonNode node : root) {
                candidates.add(AdminDecisionExplainResponse.Candidate.builder()
                        .rank(rank++)
                        .vehicleId(node.path("vehicleId").isNumber() ? node.path("vehicleId").asLong() : null)
                        .vehicleCode(node.path("vehicleCode").asText(null))
                        .distance(node.path("distance").asDouble(0D))
                        .socMargin(node.path("socMargin").asDouble(0D))
                        .pluggedBonus(node.path("pluggedBonus").asDouble(0D))
                        .idleBonus(node.path("idleBonus").asDouble(0D))
                        .priorityFactor(node.path("priorityFactor").asDouble(1D))
                        .forecastPenalty(node.path("forecastPenalty").asDouble(0D))
                        .total(node.path("total").asDouble(0D))
                        .build());
            }
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            return List.of();
        }
        return candidates;
    }
}
