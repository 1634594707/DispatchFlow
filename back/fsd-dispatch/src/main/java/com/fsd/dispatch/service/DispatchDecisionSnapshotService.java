package com.fsd.dispatch.service;

import com.fsd.dispatch.core.DecisionTrace;
import com.fsd.dispatch.dispatch.DispatchAssignResult;

public interface DispatchDecisionSnapshotService {

    /** 选车发生在订单回写之前，任务标识来自本次派车。 */
    record DecisionOrder(Long orderId, String orderNo, Long taskId) {}

    /**
     * 写一条选车决策快照。实现必须保证：快照写失败不得影响派单本身。
     *
     * @param order          决策关联的订单与任务
     * @param trace          决策过程（候选漏斗与各分项分数）
     * @param result         决策结果，成功失败都要留痕
     * @param durationMicros 决策耗时（微秒）
     */
    void record(DecisionOrder order, DecisionTrace trace,
                DispatchAssignResult result, long durationMicros);
}
