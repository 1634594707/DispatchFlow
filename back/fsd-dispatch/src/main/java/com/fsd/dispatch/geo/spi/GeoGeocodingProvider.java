package com.fsd.dispatch.geo.spi;

import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import java.util.Optional;

/**
 * 地理编码 SPI（预留，当前后端无 geocode / reverseGeocode / POI 搜索调用）。
 *
 * <p>future-proof：未来接入地址解析服务时，领域代码只依赖本接口，不直接引用具体服务商实现。
 */
public interface GeoGeocodingProvider {

    String providerName();

    boolean isAvailable();

    /** 地址文本 → 坐标；无法解析返回 {@link Optional#empty()}。 */
    Optional<GeoPoint> geocode(String addressText);

    /** 坐标 → 地址文本；无法解析返回 {@link Optional#empty()}。 */
    Optional<String> reverseGeocode(GeoPoint point);
}
