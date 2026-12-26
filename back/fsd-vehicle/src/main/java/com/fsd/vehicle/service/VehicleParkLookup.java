package com.fsd.vehicle.service;

/** 车辆建档只需确认园区存在，停用与删除的判定不同。 */
@FunctionalInterface
public interface VehicleParkLookup {
    boolean exists(Long parkId);
}
