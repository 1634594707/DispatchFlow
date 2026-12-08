package com.fsd.dispatch.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 地图数据版本表（P2-6）。
 * 能追溯某次调度使用的路网版本，支持审计与回放。
 */
@Data
@TableName("t_map_data_version")
public class MapDataVersionEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long parkId;

    private String versionCode;

    private String versionLabel;

    private Integer roadNodeCount;

    private Integer roadSegmentCount;

    private Integer stationCount;

    private Integer buildingBlockCount;

    /** 可派单围栏条数（P1-01 起纳入摘要：受理判据的一半在围栏上）。 */
    private Integer geofenceCount;

    /** 充电桩条数（摘要覆盖，只含地图内容不含占用状态）。 */
    private Integer chargingPileCount;

    /** 换电柜条数（摘要覆盖）。 */
    private Integer swapCabinetCount;

    private LocalDateTime publishedAt;

    private String publishedBy;

    /** 是否当前激活版本（1=是） */
    private Integer isActive;

    private String checksum;

    /** 摘要覆盖范围（{@code MapContentDigest.SCOPE}），事后可解释"这一版算了什么"。 */
    private String digestScope;

    private String remark;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;


    private Integer deleted;
}
