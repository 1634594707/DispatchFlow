package com.fsd.dispatch.geo.spi;

import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import java.util.List;
import java.util.Optional;

/**
 * 距离估算 SPI：批量返回起点到终点的米制距离。
 *
 * <p>实现只负责外部/本地距离计算与解析，<b>不做</b>评分权重混合、不做米→园区像素换算；
 * 这些领域评分逻辑保留在调度领域服务中。
 */
public interface DispatchDistanceProvider {

    /** provider 标识，健康端点与指标按此识别。 */
    String providerName();

    /** 该 provider 当前是否可用（开关开启且凭证或本地数据就绪）。 */
    boolean isAvailable();

    /**
     * 批量距离（米）。
     *
     * @param origins     起点坐标（内部规范口径 GCJ-02）；列表中允许出现 null，实现需按不可达处理
     * @param destination 终点坐标（GCJ-02）
     * @return 索引对齐的距离结果；provider 不可用或整体请求失败时返回 {@link Optional#empty()}
     */
    Optional<DistanceMatrixResult> batchDistance(List<GeoPoint> origins, GeoPoint destination);
}
