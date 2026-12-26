package com.fsd.dispatch.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fsd.dispatch.entity.DispatchTaskOperateLogEntity;
import com.fsd.dispatch.service.DispatchTaskOperateLogService.OperateLogFilter;
import com.fsd.dispatch.service.DispatchTaskOperateLogService.OperateLogView;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface DispatchTaskOperateLogMapper extends BaseMapper<DispatchTaskOperateLogEntity> {

    List<OperateLogView> selectByTask(@Param("taskId") Long taskId, @Param("parkId") Long parkId);

    List<OperateLogView> selectByTasks(@Param("taskIds") Collection<Long> taskIds);

    List<OperateLogView> selectByVehicle(@Param("vehicleId") Long vehicleId, @Param("parkId") Long parkId);

    List<OperateLogView> selectFiltered(@Param("filter") OperateLogFilter filter,
                                        @Param("offset") long offset, @Param("limit") Integer limit);

    long countFiltered(@Param("filter") OperateLogFilter filter);
}
