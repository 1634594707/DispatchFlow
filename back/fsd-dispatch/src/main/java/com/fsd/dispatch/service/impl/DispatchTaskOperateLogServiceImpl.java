package com.fsd.dispatch.service.impl;

import com.fsd.common.model.PageResponse;
import com.fsd.dispatch.entity.DispatchTaskOperateLogEntity;
import com.fsd.dispatch.mapper.DispatchTaskOperateLogMapper;
import com.fsd.dispatch.service.DispatchTaskOperateLogService;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DispatchTaskOperateLogServiceImpl implements DispatchTaskOperateLogService {

    private final DispatchTaskOperateLogMapper operateLogMapper;

    public DispatchTaskOperateLogServiceImpl(DispatchTaskOperateLogMapper operateLogMapper) {
        this.operateLogMapper = operateLogMapper;
    }

    @Override
    @Transactional
    public void record(Long taskId, String operateType, String beforeStatus, String afterStatus,
                       String operatorType, String operatorId, String operatorName, String remark) {
        DispatchTaskOperateLogEntity entity = new DispatchTaskOperateLogEntity();
        entity.setTaskId(taskId);
        entity.setOperateType(operateType);
        entity.setBeforeStatus(beforeStatus);
        entity.setAfterStatus(afterStatus);
        entity.setOperatorType(operatorType);
        entity.setOperatorId(operatorId);
        entity.setOperatorName(operatorName);
        entity.setOperateRemark(remark);
        entity.setCreatedAt(LocalDateTime.now());
        operateLogMapper.insert(entity);
    }

    @Override
    public List<OperateLogView> listByTaskId(Long taskId) {
        return listByTaskId(taskId, null);
    }

    @Override
    public List<OperateLogView> listByTaskId(Long taskId, Long parkId) {
        return operateLogMapper.selectByTask(taskId, parkId);
    }

    @Override
    public List<OperateLogView> listByTaskIds(Collection<Long> taskIds) {
        if (taskIds == null || taskIds.isEmpty()) {
            return List.of();
        }
        return operateLogMapper.selectByTasks(taskIds);
    }

    @Override
    public List<OperateLogView> listByVehicleId(Long vehicleId, Long parkId) {
        return operateLogMapper.selectByVehicle(vehicleId, parkId);
    }

    @Override
    public List<OperateLogView> query(OperateLogFilter filter) {
        return operateLogMapper.selectFiltered(filter, 0, null);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<OperateLogView> queryPage(OperateLogFilter filter, Integer pageNo, Integer pageSize) {
        int page = pageNo == null || pageNo < 1 ? 1 : pageNo;
        int size = pageSize == null || pageSize < 1 ? 20 : pageSize;
        long offset = (page - 1L) * size;
        long total = operateLogMapper.countFiltered(filter);
        return PageResponse.<OperateLogView>builder()
                .pageNo(page)
                .pageSize(size)
                .total(total)
                .records(offset >= total ? List.of() : operateLogMapper.selectFiltered(filter, offset, size))
                .build();
    }
}
