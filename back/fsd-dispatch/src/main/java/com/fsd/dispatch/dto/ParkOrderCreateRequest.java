package com.fsd.dispatch.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import lombok.Data;

@Data
public class ParkOrderCreateRequest {

    @Schema(description = "幂等键：客户端为每个下单意图生成一次（建议 UUID），重试必须复用；重复提交返回原订单",
            example = "550e8400-e29b-41d4-a716-446655440000", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "idempotencyKey is required")
    @Pattern(regexp = "^[A-Za-z0-9._:-]{8,128}$", message = "idempotencyKey must match [A-Za-z0-9._:-]{8,128}")
    private String idempotencyKey;

    private String externalOrderNo;

    /**
     * 移动端下单归属（P2-01）：浏览器持久 UUID，写入 t_order.created_by，用于"我的订单"分页过滤。
     * 匿名页面没有账号体系，缺失时保持旧行为（created_by=system），不阻断下单。
     */
    @Schema(description = "移动端下单归属（浏览器持久 UUID，最长 64）")
    @jakarta.validation.constraints.Size(max = 64, message = "clientId max length is 64")
    private String clientId;

    private Long parkId;

    /** 取货站点。与下面的坐标二选一；两边都缺由受理侧拒单。 */
    private Long pickupStationId;

    /** 送货站点。与下面的坐标二选一。 */
    private Long dropoffStationId;

    /** 快递式任意点下单：地图上直接点的 GCJ-02 位置，站点退化成"常用点"而非派单前提。 */
    @Schema(description = "取货点 GCJ-02 经度；未给 pickupStationId 时必填")
    private BigDecimal pickupLng;

    @Schema(description = "取货点 GCJ-02 纬度")
    private BigDecimal pickupLat;

    @Schema(description = "送货点 GCJ-02 经度；未给 dropoffStationId 时必填")
    private BigDecimal dropoffLng;

    @Schema(description = "送货点 GCJ-02 纬度")
    private BigDecimal dropoffLat;

    /**
     * P1-03 预检结果回传：用户点「确认下单」时把预检看到的实际交接点带回来。
     * 三项都可为空（没走预检就按老路径），给了就必须在提交时逐项复核。
     */
    @Schema(description = "预检给出的取货交接点标识（STATION-* / GEO-*）")
    private String precheckPickupDoor;

    @Schema(description = "预检给出的送货交接点标识（STATION-* / GEO-*）")
    private String precheckDropoffDoor;

    @Schema(description = "预检时的地图发布版本串")
    private String precheckMapVersion;

    private Long routeId;

    private String priority;

    @Positive(message = "货物重量必须大于 0 kg")
    @Digits(integer = 8, fraction = 2, message = "货物重量最多 8 位整数、2 位小数")
    private BigDecimal weight;

    private String remark;
}
