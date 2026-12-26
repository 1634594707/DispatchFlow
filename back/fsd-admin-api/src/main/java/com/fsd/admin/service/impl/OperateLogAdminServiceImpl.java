package com.fsd.admin.service.impl;

import com.fsd.admin.dto.AdminOperateLogQueryRequest;
import com.fsd.admin.service.OperateLogAdminService;
import com.fsd.admin.vo.AdminOperateLogResponse;
import com.fsd.common.model.PageResponse;
import com.fsd.dispatch.service.DispatchTaskOperateLogService;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

@Service
public class OperateLogAdminServiceImpl implements OperateLogAdminService {

    private final DispatchTaskOperateLogService operateLogService;

    public OperateLogAdminServiceImpl(DispatchTaskOperateLogService operateLogService) {
        this.operateLogService = operateLogService;
    }

    @Override
    public PageResponse<AdminOperateLogResponse> queryLogs(AdminOperateLogQueryRequest request) {
        var page = operateLogService.queryPage(filter(request), request.getPageNo(), request.getPageSize());
        return PageResponse.<AdminOperateLogResponse>builder()
                .total(page.getTotal())
                .pageNo(page.getPageNo())
                .pageSize(page.getPageSize())
                .records(map(page.getRecords()))
                .build();
    }

    @Override
    public List<AdminOperateLogResponse> listByTaskId(Long taskId) {
        return map(operateLogService.listByTaskId(taskId));
    }

    @Override
    public List<AdminOperateLogResponse> listByTaskId(Long taskId, Long parkId) {
        return map(operateLogService.listByTaskId(taskId, parkId));
    }

    @Override
    public List<AdminOperateLogResponse> listByVehicleId(Long vehicleId) {
        return map(operateLogService.listByVehicleId(vehicleId, null));
    }

    @Override
    public List<AdminOperateLogResponse> listByVehicleId(Long vehicleId, Long parkId) {
        return map(operateLogService.listByVehicleId(vehicleId, parkId));
    }

    @Override
    public String exportCsv(AdminOperateLogQueryRequest request) {
        List<AdminOperateLogResponse> logs = map(operateLogService.query(filter(request)));
        StringBuilder sb = new StringBuilder();
        sb.append("id,taskId,taskNo,operateType,beforeStatus,afterStatus,operatorType,operatorId,operatorName,operateRemark,createdAt\n");
        for (AdminOperateLogResponse log : logs) {
            sb.append(csv(log.getId()))
                    .append(',').append(csv(log.getTaskId()))
                    .append(',').append(csv(log.getTaskNo()))
                    .append(',').append(csv(log.getOperateType()))
                    .append(',').append(csv(log.getBeforeStatus()))
                    .append(',').append(csv(log.getAfterStatus()))
                    .append(',').append(csv(log.getOperatorType()))
                    .append(',').append(csv(log.getOperatorId()))
                    .append(',').append(csv(log.getOperatorName()))
                    .append(',').append(csv(log.getOperateRemark()))
                    .append(',').append(csv(log.getCreatedAt()))
                    .append('\n');
        }
        return sb.toString();
    }

    private DispatchTaskOperateLogService.OperateLogFilter filter(AdminOperateLogQueryRequest request) {
        return new DispatchTaskOperateLogService.OperateLogFilter(
                request.getTaskId(),
                request.getVehicleId(),
                request.getParkId(),
                request.getOperateType(),
                request.getOperatorName(),
                request.getStartTime(),
                request.getEndTime());
    }

    private List<AdminOperateLogResponse> map(
            List<DispatchTaskOperateLogService.OperateLogView> logs) {
        return logs.stream().map(this::toResponse).toList();
    }

    private AdminOperateLogResponse toResponse(DispatchTaskOperateLogService.OperateLogView entity) {
        return AdminOperateLogResponse.builder()
                .id(entity.id())
                .taskId(entity.taskId())
                .taskNo(entity.taskNo())
                .vehicleId(entity.vehicleId())
                .operateType(entity.operateType())
                .beforeStatus(entity.beforeStatus())
                .afterStatus(entity.afterStatus())
                .operatorType(entity.operatorType())
                .operatorId(entity.operatorId())
                .operatorName(entity.operatorName())
                .operateRemark(entity.operateRemark())
                .createdAt(entity.createdAt())
                .build();
    }

    private String csv(Object value) {
        if (value == null) {
            return "";
        }
        String text = Objects.toString(value);
        if (text.contains(",") || text.contains("\"") || text.contains("\n")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
