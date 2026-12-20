package com.fsd.admin.vo;

import lombok.Builder;
import lombok.Data;

/**
 * 单个路线 provider 的健康快照（admin 响应体视图）。
 *
 * <p>刻意不直接暴露 SPI {@code ProviderStatus} record：响应体只承载展示所需的扁平字段，
 * 坐标基准以枚举名字符串传输。
 */
@Data
@Builder
public class RouteProviderHealthVO {

    private String providerName;
    private String capability;
    private boolean available;
    private long successCount;
    private long fallbackCount;
    private String lastError;
    private String basis;
}
