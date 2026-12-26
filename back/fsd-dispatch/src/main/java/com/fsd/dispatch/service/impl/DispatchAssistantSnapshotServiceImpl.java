package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.DispatchDecisionSnapshotEntity;
import com.fsd.dispatch.mapper.DispatchDecisionSnapshotMapper;
import com.fsd.dispatch.service.DispatchAssistantSnapshotService;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class DispatchAssistantSnapshotServiceImpl implements DispatchAssistantSnapshotService {

    private final DispatchDecisionSnapshotMapper snapshotMapper;

    public DispatchAssistantSnapshotServiceImpl(DispatchDecisionSnapshotMapper snapshotMapper) {
        this.snapshotMapper = snapshotMapper;
    }

    @Override
    public SnapshotView latestByOrder(Long orderId) {
        List<DispatchDecisionSnapshotEntity> snapshots =
                snapshotMapper.selectList(new LambdaQueryWrapper<DispatchDecisionSnapshotEntity>()
                        .eq(DispatchDecisionSnapshotEntity::getOrderId, orderId)
                        .eq(DispatchDecisionSnapshotEntity::getDeleted, 0)
                        .orderByDesc(DispatchDecisionSnapshotEntity::getGeneratedAt)
                        .orderByDesc(DispatchDecisionSnapshotEntity::getId));
        if (snapshots.isEmpty()) {
            throw new BusinessException("ASSISTANT_SNAPSHOT_NOT_FOUND", "该订单没有决策快照");
        }
        return toView(snapshots.get(0));
    }

    @Override
    public SnapshotStats snapshotStats(int limit) {
        int bounded = Math.max(1, limit);
        List<DispatchDecisionSnapshotEntity> snapshots = snapshotMapper.selectList(
                new LambdaQueryWrapper<DispatchDecisionSnapshotEntity>()
                        .eq(DispatchDecisionSnapshotEntity::getDeleted, 0)
                        .orderByDesc(DispatchDecisionSnapshotEntity::getId)
                        .last("LIMIT " + bounded));
        if (snapshots.isEmpty()) {
            return new SnapshotStats(0, 0D, Double.NaN, 0);
        }
        long candidates = 0L;
        int shadowRows = 0;
        int shadowAgreed = 0;
        for (DispatchDecisionSnapshotEntity snapshot : snapshots) {
            candidates += snapshot.getCandidateTotal() == null ? 0 : snapshot.getCandidateTotal();
            if (snapshot.getShadowAgreed() != null) {
                shadowRows++;
                if (snapshot.getShadowAgreed() == 1) {
                    shadowAgreed++;
                }
            }
        }
        return new SnapshotStats(
                snapshots.size(),
                candidates / (double) snapshots.size(),
                shadowRows == 0 ? Double.NaN : shadowAgreed / (double) shadowRows,
                shadowRows);
    }

    private SnapshotView toView(DispatchDecisionSnapshotEntity snapshot) {
        return new SnapshotView(
                snapshot.getOrderId(),
                snapshot.getOrderNo(),
                snapshot.getPolicyId(),
                snapshot.getPolicyVersion(),
                snapshot.getFailReason(),
                snapshot.getCandidateTotal(),
                snapshot.getFreshTelemetryCount(),
                snapshot.getSocEligibleCount(),
                snapshot.getSocChainEligibleCount(),
                snapshot.getReachableCount(),
                snapshot.getCandidateEvaluated(),
                snapshot.getWinnerVehicleCode(),
                snapshot.getWinnerScore(),
                snapshot.getRunnerUpScore(),
                snapshot.getScoreGap(),
                snapshot.getTieCount(),
                snapshot.getCandidatesJson(),
                snapshot.getShadowPolicyId(),
                snapshot.getShadowAgreed(),
                snapshot.getShadowRegret(),
                snapshot.getGeneratedAt());
    }
}
