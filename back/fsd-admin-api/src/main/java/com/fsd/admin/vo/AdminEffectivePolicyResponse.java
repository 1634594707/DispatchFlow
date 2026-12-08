package com.fsd.admin.vo;

import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

/**
 * 工作台「充电派送规则」要展示的生效值（P1-05）。
 *
 * <p>最低可派电量来自生产侧策略档案覆盖（未覆盖则 YAML）；回充阈值来自
 * {@code FleetEnergyThresholdResolver}（Redis 热更新优先，回退 YAML），并带来源与解析时间。
 */
@Data
@Builder
public class AdminEffectivePolicyResponse {

    private Long parkId;

    private Integer minAssignableSoc;

    /** PROFILE = 策略档案覆盖；YAML = 未命中档案，使用配置文件值。 */
    private String minAssignableSource;

    private Long profileId;

    private String profileName;

    private Integer returnToChargeSoc;

    /** REDIS = 热更新值；YAML = 回退配置值。 */
    private String returnToChargeSource;

    private LocalDateTime returnToChargeResolvedAt;

    private Integer criticalSoc;

    private Integer lowSoc;

    private Integer chargeCompleteSoc;

    private LocalDateTime resolvedAt;
}
