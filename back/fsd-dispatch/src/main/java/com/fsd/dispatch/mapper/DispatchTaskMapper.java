package com.fsd.dispatch.mapper;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

public interface DispatchTaskMapper extends BaseMapper<DispatchTaskEntity> {

    Page<DispatchTaskEntity> selectTaskPage(Page<DispatchTaskEntity> page,
                                            @Param("parkId") Long parkId,
                                            @Param(Constants.WRAPPER) LambdaQueryWrapper<DispatchTaskEntity> filters);

    Page<DispatchTaskEntity> selectTaskPoolPage(Page<DispatchTaskEntity> page,
                                                @Param("parkId") Long parkId,
                                                @Param(Constants.WRAPPER) LambdaQueryWrapper<DispatchTaskEntity> filters);

    Map<String, Object> countStatusSummary(@Param("parkId") Long parkId);

    Map<String, Object> countPoolTasks(@Param("parkId") Long parkId);
}
