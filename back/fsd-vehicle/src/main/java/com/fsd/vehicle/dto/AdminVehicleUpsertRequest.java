package com.fsd.vehicle.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class AdminVehicleUpsertRequest {

    @NotNull(message = "车辆所属园区不能为空")
    private Long parkId;

    @NotBlank(message = "车辆编码不能为空")
    @Size(max = 64)
    private String vehicleCode;

    @NotBlank(message = "车辆名称不能为空")
    @Size(max = 128)
    private String vehicleName;

    private String vehicleType;

    private String linkMode;

    @Size(max = 64)
    private String vdaManufacturer;

    @Size(max = 64)
    private String vdaSerialNumber;

    @Size(max = 32)
    private String vdaInterfaceName;

    @Size(max = 255)
    private String remark;
}
