package com.fsd.vehicle.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 车队的业务快照。仿真在本地推进状态，持久化时仅写入运行字段。 */
@Data
public class FleetVehicle {

    private Long id;
    private Long parkId;
    private String vehicleCode;
    private String vehicleName;
    private String vehicleType;
    private String linkMode;
    private String vdaManufacturer;
    private String vdaSerialNumber;
    private String vdaInterfaceName;
    private String onlineStatus;
    private String dispatchStatus;
    private Long currentTaskId;
    private Long currentOrderId;
    private BigDecimal currentLatitude;
    private BigDecimal currentLongitude;
    private Integer batteryLevel;
    private LocalDateTime lastReportTime;
    private String remark;
    private Integer maxLoadCapacity;
    private BigDecimal currentHeading;
    private Integer manualOverride;
}
