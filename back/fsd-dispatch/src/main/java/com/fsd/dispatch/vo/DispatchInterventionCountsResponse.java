package com.fsd.dispatch.vo;

import lombok.Builder;
import lombok.Data;

/**
 * 工作台/SSE 只需要三个计数时的轻量响应（P1-02）。
 *
 * <p>SSE 每 3 s 推一次快照，之前调的是 {@code getInterventionQueue} —— 除了这三个数，
 * 还会装配两组任务预览、全量开放异常和它们关联的任务/订单。订阅者只读三个计数，
 * 其余全是白读；这里把"计数"与"分页详情"的读取边界拆开。</p>
 */
@Data
@Builder
public class DispatchInterventionCountsResponse {

    private int pendingCount;

    private int manualPendingCount;

    private int openExceptionCount;
}
