package com.fsd.dispatch.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import java.util.Map;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

public interface DispatchTaskMapper extends BaseMapper<DispatchTaskEntity> {

    /**
     * P1-02：把工作台摘要的 5 条 COUNT 合成 1 条条件聚合。
     * 园区过滤仍走 order_id 子查询（与 applyParkFilter 同一谓词），避免为了计数 join 整张订单表。
     */
    @Select("""
            <script>
            SELECT
              COALESCE(SUM(status = 'PENDING'), 0) AS pending_count,
              COALESCE(SUM(status = 'ASSIGNING'), 0) AS assigning_count,
              COALESCE(SUM(status = 'MANUAL_PENDING'), 0) AS manual_pending_count,
              COALESCE(SUM(status = 'EXECUTING'), 0) AS executing_count,
              COALESCE(SUM(status = 'FAILED'), 0) AS failed_count
            FROM t_dispatch_task
            WHERE deleted = 0
            <if test="parkId != null">
              AND order_id IN (SELECT id FROM t_order WHERE deleted = 0 AND park_id = #{parkId})
            </if>
            </script>
            """)
    Map<String, Object> countStatusSummary(@Param("parkId") Long parkId);
}