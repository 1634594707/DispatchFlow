package com.fsd.dispatch.service;

import com.fsd.common.model.PageResponse;
import com.fsd.dispatch.dto.DispatchTaskQueryRequest;
import com.fsd.dispatch.vo.DispatchExceptionListItemResponse;
import com.fsd.dispatch.vo.DispatchInterventionCountsResponse;
import com.fsd.dispatch.vo.DispatchInterventionQueueResponse;
import com.fsd.dispatch.vo.DispatchWorkbenchResponse;
import com.fsd.dispatch.vo.DispatchSummaryResponse;
import com.fsd.dispatch.vo.DispatchTaskDetailResponse;
import com.fsd.dispatch.vo.DispatchTaskListItemResponse;
import com.fsd.dispatch.vo.TaskTimelineResponse;
import java.util.List;

public interface DispatchAdminQueryService {

    record VehicleIncidents(long openExceptions, long failedTasks) {}

    VehicleIncidents vehicleIncidents(Long vehicleId);

    List<DispatchTaskListItemResponse> listTasks();

    default List<DispatchTaskListItemResponse> listTasks(Long parkId) {
        return listTasks();
    }

    PageResponse<DispatchTaskListItemResponse> queryTasks(DispatchTaskQueryRequest request);

    List<DispatchTaskListItemResponse> searchTasks(String keyword, Long numericId, Long parkId, int limit);

    /** 写操作按任务主键定位所属订单，任务状态由写服务校验。 */
    Long findTaskOrderId(Long taskId);

    /** 车辆归属与提优只读取未删除的任务。 */
    DispatchTaskListItemResponse findActiveTask(Long taskId);

    DispatchTaskDetailResponse getTaskDetail(Long taskId);

    /** 统一任务时间线读取模型（路线图 3.2）：订单创建→派车→回报→异常→重试/改派→终态。 */
    TaskTimelineResponse getTaskTimeline(Long taskId);

    List<DispatchExceptionListItemResponse> listExceptions();

    default List<DispatchExceptionListItemResponse> listExceptions(Long parkId) {
        return listExceptions();
    }

    /** 按 ID 定位单条异常（P0-03：工作台/通知入口深链，不依赖当前列表页）。 */
    DispatchExceptionListItemResponse getException(Long exceptionId, Long parkId);

    DispatchInterventionQueueResponse getInterventionQueue();

    DispatchInterventionQueueResponse getInterventionQueue(Long parkId);

    /** 全量开放异常（按园区过滤、不截断），供数字孪生/异常页使用；工作台预览走 getInterventionQueue。 */
    List<DispatchExceptionListItemResponse> listOpenExceptionItems(Long parkId);

    /** 只读三个计数：SSE/工作台头部不装配任务预览与异常详情（P1-02）。 */
    DispatchInterventionCountsResponse getInterventionCounts(Long parkId);

    DispatchSummaryResponse getSummary();

    DispatchSummaryResponse getSummary(Long parkId);

    DispatchWorkbenchResponse getWorkbench(Long parkId);
}
