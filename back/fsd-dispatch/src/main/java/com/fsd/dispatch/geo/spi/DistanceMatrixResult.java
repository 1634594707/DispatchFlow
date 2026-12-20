package com.fsd.dispatch.geo.spi;

import java.util.List;

/**
 * 距离矩阵结果（N 起点 → 1 终点）。
 *
 * @param distanceMeters 与 origins 索引对齐的距离（米）；不可达条目为 {@link Double#MAX_VALUE}
 * @param providerName   产出该结果的 provider 标识
 * @param basis          距离对应坐标的基准；距离本身始终为米
 */
public record DistanceMatrixResult(
        List<Double> distanceMeters,
        String providerName,
        CoordinateBasis basis) {

    public DistanceMatrixResult {
        distanceMeters = distanceMeters == null ? List.of() : List.copyOf(distanceMeters);
    }
}
