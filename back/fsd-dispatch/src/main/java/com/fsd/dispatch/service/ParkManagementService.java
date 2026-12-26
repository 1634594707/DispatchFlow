package com.fsd.dispatch.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public interface ParkManagementService {

    List<ParkView> listParks();

    Map<Long, String> parkNames();

    ParkView requirePark(Long parkId);

    ParkView createPark(UpsertParkCommand command);

    ParkView updatePark(Long parkId, UpsertParkCommand command);

    ParkView toggleParkStatus(Long parkId);

    record UpsertParkCommand(String parkCode,
                             String parkName,
                             Integer mapWidth,
                             Integer mapHeight,
                             Integer minZoom,
                             Integer maxZoom,
                             BigDecimal vehicleSpeedPxPerSecond,
                             String status,
                             Boolean defaultPark,
                             String remark) {
    }

    record ParkView(Long id,
                    String parkCode,
                    String parkName,
                    Integer mapWidth,
                    Integer mapHeight,
                    Integer minZoom,
                    Integer maxZoom,
                    BigDecimal vehicleSpeedPxPerSecond,
                    String status,
                    boolean defaultPark,
                    String remark,
                    LocalDateTime createdAt,
                    LocalDateTime updatedAt) {
    }
}
