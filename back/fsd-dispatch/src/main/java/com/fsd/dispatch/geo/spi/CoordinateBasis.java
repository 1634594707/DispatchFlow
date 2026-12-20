package com.fsd.dispatch.geo.spi;

/**
 * 坐标基准标识。SPI 接口与结果 DTO 必须显式标注基准，避免 GCJ-02 / WGS-84 / 园区像素混用。
 */
public enum CoordinateBasis {

    /** 火星坐标系（高德、腾讯等国内地图），后端内部真实道路坐标的规范口径。 */
    GCJ02,

    /** GPS 原始坐标系；只允许出现在外部 provider 适配器边界内部。 */
    WGS84,

    /** 园区 schematic 像素坐标（ParkPoint x/y），与经纬度分离。 */
    PARK_PX
}
