package com.fsd.dispatch.service;

import com.fsd.common.model.PageResponse;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface DispatchTaskOperateLogService {

    void record(Long taskId, String operateType, String beforeStatus, String afterStatus,
                String operatorType, String operatorId, String operatorName, String remark);

    List<OperateLogView> listByTaskId(Long taskId);

    List<OperateLogView> listByTaskId(Long taskId, Long parkId);

    List<OperateLogView> listByTaskIds(Collection<Long> taskIds);

    List<OperateLogView> listByVehicleId(Long vehicleId, Long parkId);

    List<OperateLogView> query(OperateLogFilter filter);

    PageResponse<OperateLogView> queryPage(OperateLogFilter filter, Integer pageNo, Integer pageSize);

    record OperateLogFilter(Long taskId,
                            Long vehicleId,
                            Long parkId,
                            String operateType,
                            String operatorName,
                            LocalDateTime startTime,
                            LocalDateTime endTime) {
    }

    record OperateLogView(Long id,
                          Long taskId,
                          String taskNo,
                          Long vehicleId,
                          String operateType,
                          String beforeStatus,
                          String afterStatus,
                          String operatorType,
                          String operatorId,
                          String operatorName,
                          String operateRemark,
                          LocalDateTime createdAt) {
    }
}
