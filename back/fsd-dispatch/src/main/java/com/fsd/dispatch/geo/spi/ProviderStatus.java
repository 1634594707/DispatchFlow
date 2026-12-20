package com.fsd.dispatch.geo.spi;

/**
 * 单个地理 provider 的运行状态，供健康端点与指标按 provider 上报。
 *
 * @param providerName  provider 标识（amap / local-graph / local-park / openrouting 等）
 * @param capability    能力类别：ROUTING / DISTANCE / GEOCODING
 * @param available     当前是否可用（开关开启且凭证或本地数据就绪）
 * @param successCount  成功调用次数（不可用时为 0）
 * @param fallbackCount 降级次数（不可用时为 0）
 * @param lastError     最近一次失败摘要；不含密钥与完整响应体；无错误为 null
 * @param basis         该 provider 返回坐标的基准
 */
public record ProviderStatus(
        String providerName,
        String capability,
        boolean available,
        long successCount,
        long fallbackCount,
        String lastError,
        CoordinateBasis basis) {

    public static final String CAPABILITY_ROUTING = "ROUTING";
    public static final String CAPABILITY_DISTANCE = "DISTANCE";
    public static final String CAPABILITY_GEOCODING = "GEOCODING";

    public static ProviderStatus unknown(String providerName) {
        return new ProviderStatus(providerName, CAPABILITY_ROUTING, false, 0L, 0L, null, CoordinateBasis.GCJ02);
    }
}
