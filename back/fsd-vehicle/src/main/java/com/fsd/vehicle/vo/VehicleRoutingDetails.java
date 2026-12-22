package com.fsd.vehicle.vo;

import java.math.BigDecimal;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
public class VehicleRoutingDetails {

    Long vehicleId;

    String vehicleType;

    Integer widthCm;

    Integer lengthCm;

    BigDecimal turningRadiusM;

    String allowedRoadClasses;

    BigDecimal safetyBufferMeters;
}
