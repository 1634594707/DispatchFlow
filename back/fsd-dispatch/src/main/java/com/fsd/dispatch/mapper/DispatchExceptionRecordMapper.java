package com.fsd.dispatch.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fsd.dispatch.entity.DispatchExceptionRecordEntity;
import java.util.List;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface DispatchExceptionRecordMapper extends BaseMapper<DispatchExceptionRecordEntity> {

    List<DispatchExceptionRecordEntity> selectOpen(@Param("parkId") Long parkId, @Param("limit") int limit);

    @Select("SELECT * FROM t_dispatch_exception_record WHERE id = #{id} FOR UPDATE")
    DispatchExceptionRecordEntity lockById(@Param("id") Long id);

    long countOpen(@Param("parkId") Long parkId);
}
