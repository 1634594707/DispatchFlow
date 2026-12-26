package com.fsd.dispatch.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public interface StationFacilityManagementService {

    List<StationView> listStations(Long parkId);

    StationView createStation(UpsertStationCommand command);

    StationView updateStation(Long stationId, UpsertStationCommand command);

    List<ParkingSlotView> listParkingSlots(Long parkId);

    ParkingSlotView createParkingSlot(UpsertParkingSlotCommand command);

    ParkingSlotView updateParkingSlot(Long slotId, UpsertParkingSlotCommand command);

    List<ChargingPileView> listChargingPiles(Long parkId);

    ChargingPileView createChargingPile(UpsertChargingPileCommand command);

    ChargingPileView updateChargingPile(Long pileId, UpsertChargingPileCommand command);

    List<BatterySwapCabinetView> listBatterySwapCabinets(Long parkId);

    BatterySwapCabinetView createBatterySwapCabinet(UpsertBatterySwapCabinetCommand command);

    BatterySwapCabinetView updateBatterySwapCabinet(Long cabinetId, UpsertBatterySwapCabinetCommand command);

    void deleteBatterySwapCabinet(Long cabinetId);

    record UpsertStationCommand(Long parkId,
                                String stationCode,
                                String stationName,
                                String stationType,
                                BigDecimal coordX,
                                BigDecimal coordY,
                                BigDecimal coordLng,
                                BigDecimal coordLat,
                                String area,
                                String status,
                                Integer sortOrder,
                                Integer capacityLimit,
                                String remark) {
    }

    record StationView(Long id,
                       Long parkId,
                       String parkName,
                       String stationCode,
                       String stationName,
                       String stationType,
                       BigDecimal coordX,
                       BigDecimal coordY,
                       BigDecimal coordLng,
                       BigDecimal coordLat,
                       String area,
                       String status,
                       Integer sortOrder,
                       Integer capacityLimit,
                       String anchorNodeCode,
                       String serviceDirection,
                       String allowedVehicleTypes,
                       String unreachableReason,
                       LocalDateTime unreachableUntil,
                       String remark,
                       LocalDateTime createdAt,
                       LocalDateTime updatedAt) {
    }

    record UpsertParkingSlotCommand(Long parkId,
                                    String slotCode,
                                    String slotName,
                                    String slotType,
                                    BigDecimal coordX,
                                    BigDecimal coordY,
                                    String status,
                                    Integer sortOrder,
                                    String remark) {
    }

    record ParkingSlotView(Long id,
                           Long parkId,
                           String parkName,
                           String slotCode,
                           String slotName,
                           String slotType,
                           BigDecimal coordX,
                           BigDecimal coordY,
                           String status,
                           Long occupiedVehicleId,
                           Integer sortOrder,
                           String facingDirection,
                           String entryNodeCode,
                           String exitNodeCode,
                           Integer blockingMainRoad,
                           String remark,
                           LocalDateTime createdAt,
                           LocalDateTime updatedAt) {
    }

    record UpsertChargingPileCommand(Long parkId,
                                     String pileCode,
                                     String pileName,
                                     Long parkingSlotId,
                                     String status,
                                     BigDecimal maxPowerKw,
                                     Integer sortOrder,
                                     String remark) {
    }

    record ChargingPileView(Long id,
                            Long parkId,
                            String parkName,
                            String pileCode,
                            String pileName,
                            Long parkingSlotId,
                            String parkingSlotCode,
                            String status,
                            Long occupiedVehicleId,
                            BigDecimal maxPowerKw,
                            Integer sortOrder,
                            String entryNodeCode,
                            String exitNodeCode,
                            String plugType,
                            String reservationState,
                            LocalDateTime estimatedReleaseAt,
                            String remark,
                            LocalDateTime createdAt,
                            LocalDateTime updatedAt) {
    }

    record UpsertBatterySwapCabinetCommand(Long parkId,
                                           String cabinetCode,
                                           String cabinetName,
                                           BigDecimal coordX,
                                           BigDecimal coordY,
                                           Integer slotCount,
                                           String status,
                                           String remark) {
    }

    record BatterySwapCabinetView(Long id,
                                  Long parkId,
                                  String parkName,
                                  String cabinetCode,
                                  String cabinetName,
                                  BigDecimal coordX,
                                  BigDecimal coordY,
                                  Integer slotCount,
                                  String status,
                                  String remark,
                                  LocalDateTime createdAt,
                                  LocalDateTime updatedAt) {
    }
}
