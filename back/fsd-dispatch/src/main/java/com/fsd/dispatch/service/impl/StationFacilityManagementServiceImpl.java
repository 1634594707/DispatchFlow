package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.common.enums.ParkingSlotStatus;
import com.fsd.common.enums.ParkingSlotType;
import com.fsd.common.enums.StationType;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.BatterySwapCabinetEntity;
import com.fsd.dispatch.entity.ChargingPileEntity;
import com.fsd.dispatch.entity.ParkingSlotEntity;
import com.fsd.dispatch.entity.StationEntity;
import com.fsd.dispatch.geo.local.ParkStationGeoAdminService;
import com.fsd.dispatch.mapper.BatterySwapCabinetMapper;
import com.fsd.dispatch.mapper.ChargingPileMapper;
import com.fsd.dispatch.mapper.ParkingSlotMapper;
import com.fsd.dispatch.mapper.StationMapper;
import com.fsd.dispatch.service.ParkManagementService;
import com.fsd.dispatch.service.StationFacilityManagementService;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StationFacilityManagementServiceImpl implements StationFacilityManagementService {

    private final ParkManagementService parkManagementService;
    private final StationMapper stationMapper;
    private final ParkingSlotMapper parkingSlotMapper;
    private final ChargingPileMapper chargingPileMapper;
    private final BatterySwapCabinetMapper batterySwapCabinetMapper;
    private final ParkStationGeoAdminService parkStationGeoAdminService;

    public StationFacilityManagementServiceImpl(ParkManagementService parkManagementService,
                                                StationMapper stationMapper,
                                                ParkingSlotMapper parkingSlotMapper,
                                                ChargingPileMapper chargingPileMapper,
                                                BatterySwapCabinetMapper batterySwapCabinetMapper,
                                                ParkStationGeoAdminService parkStationGeoAdminService) {
        this.parkManagementService = parkManagementService;
        this.stationMapper = stationMapper;
        this.parkingSlotMapper = parkingSlotMapper;
        this.chargingPileMapper = chargingPileMapper;
        this.batterySwapCabinetMapper = batterySwapCabinetMapper;
        this.parkStationGeoAdminService = parkStationGeoAdminService;
    }

    @Override
    public List<StationView> listStations(Long parkId) {
        Map<Long, String> parkNames = parkManagementService.parkNames();
        LambdaQueryWrapper<StationEntity> wrapper = new LambdaQueryWrapper<StationEntity>()
                .eq(StationEntity::getDeleted, 0)
                .orderByAsc(StationEntity::getSortOrder)
                .orderByAsc(StationEntity::getId);
        if (parkId != null) {
            wrapper.eq(StationEntity::getParkId, parkId);
        }
        return stationMapper.selectList(wrapper).stream()
                .map(station -> toStationView(station, parkNames.get(station.getParkId())))
                .toList();
    }

    @Override
    @Transactional
    public StationView createStation(UpsertStationCommand command) {
        String parkName = parkManagementService.requirePark(command.parkId()).parkName();
        ensureUniqueStationCode(command.parkId(), command.stationCode(), null);
        StationEntity station = new StationEntity();
        applyStationFields(station, command);
        parkStationGeoAdminService.snapAndValidate(station);
        station.setStatus(resolveStationStatus(command.status(), "ACTIVE"));
        station.setDeleted(0);
        stationMapper.insert(station);
        return toStationView(station, parkName);
    }

    @Override
    @Transactional
    public StationView updateStation(Long stationId, UpsertStationCommand command) {
        StationEntity station = requireStation(stationId);
        String parkName = parkManagementService.requirePark(command.parkId()).parkName();
        ensureUniqueStationCode(command.parkId(), command.stationCode(), stationId);
        applyStationFields(station, command);
        parkStationGeoAdminService.snapAndValidate(station);
        if (command.status() != null && !command.status().isBlank()) {
            station.setStatus(resolveStationStatus(command.status(), station.getStatus()));
        }
        stationMapper.updateById(station);
        return toStationView(station, parkName);
    }

    @Override
    public List<ParkingSlotView> listParkingSlots(Long parkId) {
        Map<Long, String> parkNames = parkManagementService.parkNames();
        LambdaQueryWrapper<ParkingSlotEntity> wrapper = new LambdaQueryWrapper<ParkingSlotEntity>()
                .eq(ParkingSlotEntity::getDeleted, 0)
                .orderByAsc(ParkingSlotEntity::getSortOrder)
                .orderByAsc(ParkingSlotEntity::getId);
        if (parkId != null) {
            wrapper.eq(ParkingSlotEntity::getParkId, parkId);
        }
        return parkingSlotMapper.selectList(wrapper).stream()
                .map(slot -> toParkingSlotView(slot, parkNames.get(slot.getParkId())))
                .toList();
    }

    @Override
    @Transactional
    public ParkingSlotView createParkingSlot(UpsertParkingSlotCommand command) {
        String parkName = parkManagementService.requirePark(command.parkId()).parkName();
        ensureUniqueSlotCode(command.parkId(), command.slotCode(), null);
        ParkingSlotEntity slot = new ParkingSlotEntity();
        applyParkingSlotFields(slot, command);
        slot.setStatus(resolveSlotStatus(command.status(), ParkingSlotStatus.FREE.name()));
        slot.setDeleted(0);
        parkingSlotMapper.insert(slot);
        return toParkingSlotView(slot, parkName);
    }

    @Override
    @Transactional
    public ParkingSlotView updateParkingSlot(Long slotId, UpsertParkingSlotCommand command) {
        ParkingSlotEntity slot = requireParkingSlot(slotId);
        String parkName = parkManagementService.requirePark(command.parkId()).parkName();
        ensureUniqueSlotCode(command.parkId(), command.slotCode(), slotId);
        applyParkingSlotFields(slot, command);
        if (command.status() != null && !command.status().isBlank()) {
            slot.setStatus(resolveSlotStatus(command.status(), slot.getStatus()));
        }
        parkingSlotMapper.updateById(slot);
        return toParkingSlotView(slot, parkName);
    }

    @Override
    public List<ChargingPileView> listChargingPiles(Long parkId) {
        Map<Long, String> parkNames = parkManagementService.parkNames();
        Map<Long, ParkingSlotEntity> slots = parkingSlotMapper.selectList(new LambdaQueryWrapper<ParkingSlotEntity>()
                        .eq(ParkingSlotEntity::getDeleted, 0))
                .stream()
                .collect(Collectors.toMap(ParkingSlotEntity::getId, Function.identity()));
        LambdaQueryWrapper<ChargingPileEntity> wrapper = new LambdaQueryWrapper<ChargingPileEntity>()
                .eq(ChargingPileEntity::getDeleted, 0)
                .orderByAsc(ChargingPileEntity::getSortOrder)
                .orderByAsc(ChargingPileEntity::getId);
        if (parkId != null) {
            wrapper.eq(ChargingPileEntity::getParkId, parkId);
        }
        return chargingPileMapper.selectList(wrapper).stream()
                .map(pile -> toChargingPileView(
                        pile,
                        parkNames.get(pile.getParkId()),
                        slots.get(pile.getParkingSlotId())))
                .toList();
    }

    @Override
    @Transactional
    public ChargingPileView createChargingPile(UpsertChargingPileCommand command) {
        String parkName = parkManagementService.requirePark(command.parkId()).parkName();
        ParkingSlotEntity slot = requireParkingSlot(command.parkingSlotId());
        if (!Objects.equals(slot.getParkId(), command.parkId())) {
            throw new BusinessException("PILE_SLOT_PARK_MISMATCH", "绑定车位不属于该园区");
        }
        ensureUniquePileCode(command.parkId(), command.pileCode(), null);
        ensureSlotNotBound(command.parkingSlotId(), null);
        ChargingPileEntity pile = new ChargingPileEntity();
        applyChargingPileFields(pile, command);
        pile.setStatus(resolveSlotStatus(command.status(), ParkingSlotStatus.FREE.name()));
        pile.setDeleted(0);
        chargingPileMapper.insert(pile);
        return toChargingPileView(pile, parkName, slot);
    }

    @Override
    @Transactional
    public ChargingPileView updateChargingPile(Long pileId, UpsertChargingPileCommand command) {
        ChargingPileEntity pile = requireChargingPile(pileId);
        String parkName = parkManagementService.requirePark(command.parkId()).parkName();
        ParkingSlotEntity slot = requireParkingSlot(command.parkingSlotId());
        if (!Objects.equals(slot.getParkId(), command.parkId())) {
            throw new BusinessException("PILE_SLOT_PARK_MISMATCH", "绑定车位不属于该园区");
        }
        ensureUniquePileCode(command.parkId(), command.pileCode(), pileId);
        ensureSlotNotBound(command.parkingSlotId(), pileId);
        applyChargingPileFields(pile, command);
        if (command.status() != null && !command.status().isBlank()) {
            pile.setStatus(resolveSlotStatus(command.status(), pile.getStatus()));
        }
        chargingPileMapper.updateById(pile);
        return toChargingPileView(pile, parkName, slot);
    }

    @Override
    public List<BatterySwapCabinetView> listBatterySwapCabinets(Long parkId) {
        Map<Long, String> parkNames = parkManagementService.parkNames();
        LambdaQueryWrapper<BatterySwapCabinetEntity> wrapper = new LambdaQueryWrapper<BatterySwapCabinetEntity>()
                .eq(BatterySwapCabinetEntity::getDeleted, 0)
                .orderByAsc(BatterySwapCabinetEntity::getCabinetCode);
        if (parkId != null) {
            wrapper.eq(BatterySwapCabinetEntity::getParkId, parkId);
        }
        return batterySwapCabinetMapper.selectList(wrapper).stream()
                .map(cabinet -> toBatterySwapCabinetView(cabinet, parkNames.get(cabinet.getParkId())))
                .toList();
    }

    @Override
    @Transactional
    public BatterySwapCabinetView createBatterySwapCabinet(UpsertBatterySwapCabinetCommand command) {
        String parkName = parkManagementService.requirePark(command.parkId()).parkName();
        ensureUniqueCabinetCode(command.parkId(), command.cabinetCode(), null);
        BatterySwapCabinetEntity cabinet = new BatterySwapCabinetEntity();
        applyBatterySwapCabinetFields(cabinet, command);
        cabinet.setStatus(resolveCabinetStatus(command.status(), "ACTIVE"));
        cabinet.setDeleted(0);
        batterySwapCabinetMapper.insert(cabinet);
        return toBatterySwapCabinetView(cabinet, parkName);
    }

    @Override
    @Transactional
    public BatterySwapCabinetView updateBatterySwapCabinet(Long cabinetId,
                                                           UpsertBatterySwapCabinetCommand command) {
        BatterySwapCabinetEntity cabinet = requireBatterySwapCabinet(cabinetId);
        String parkName = parkManagementService.requirePark(command.parkId()).parkName();
        ensureUniqueCabinetCode(command.parkId(), command.cabinetCode(), cabinetId);
        applyBatterySwapCabinetFields(cabinet, command);
        if (command.status() != null && !command.status().isBlank()) {
            cabinet.setStatus(resolveCabinetStatus(command.status(), cabinet.getStatus()));
        }
        batterySwapCabinetMapper.updateById(cabinet);
        return toBatterySwapCabinetView(cabinet, parkName);
    }

    @Override
    @Transactional
    public void deleteBatterySwapCabinet(Long cabinetId) {
        BatterySwapCabinetEntity cabinet = requireBatterySwapCabinet(cabinetId);
        cabinet.setDeleted(1);
        batterySwapCabinetMapper.updateById(cabinet);
    }

    private void applyStationFields(StationEntity station, UpsertStationCommand command) {
        validateStationType(command.stationType());
        station.setParkId(command.parkId());
        station.setStationCode(command.stationCode().trim());
        station.setStationName(command.stationName().trim());
        station.setStationType(command.stationType());
        station.setCoordX(command.coordX());
        station.setCoordY(command.coordY());
        station.setCoordLng(command.coordLng());
        station.setCoordLat(command.coordLat());
        station.setArea(command.area());
        station.setSortOrder(command.sortOrder() != null ? command.sortOrder() : 0);
        station.setCapacityLimit(command.capacityLimit());
        station.setRemark(command.remark());
    }

    private void applyParkingSlotFields(ParkingSlotEntity slot, UpsertParkingSlotCommand command) {
        validateSlotType(command.slotType());
        slot.setParkId(command.parkId());
        slot.setSlotCode(command.slotCode().trim());
        slot.setSlotName(command.slotName().trim());
        slot.setSlotType(command.slotType() != null && !command.slotType().isBlank()
                ? command.slotType()
                : ParkingSlotType.STANDBY.name());
        slot.setCoordX(command.coordX());
        slot.setCoordY(command.coordY());
        slot.setSortOrder(command.sortOrder() != null ? command.sortOrder() : 0);
        slot.setRemark(command.remark());
    }

    private void applyChargingPileFields(ChargingPileEntity pile, UpsertChargingPileCommand command) {
        pile.setParkId(command.parkId());
        pile.setPileCode(command.pileCode().trim());
        pile.setPileName(command.pileName().trim());
        pile.setParkingSlotId(command.parkingSlotId());
        pile.setMaxPowerKw(command.maxPowerKw());
        pile.setSortOrder(command.sortOrder() != null ? command.sortOrder() : 0);
        pile.setRemark(command.remark());
    }

    private void applyBatterySwapCabinetFields(BatterySwapCabinetEntity cabinet,
                                               UpsertBatterySwapCabinetCommand command) {
        cabinet.setParkId(command.parkId());
        cabinet.setCabinetCode(command.cabinetCode().trim());
        cabinet.setCabinetName(command.cabinetName().trim());
        cabinet.setCoordX(command.coordX());
        cabinet.setCoordY(command.coordY());
        cabinet.setSlotCount(command.slotCount() != null ? command.slotCount() : 4);
        cabinet.setRemark(command.remark());
    }

    private void ensureUniqueStationCode(Long parkId, String stationCode, Long exceptId) {
        StationEntity existing = stationMapper.selectOne(new LambdaQueryWrapper<StationEntity>()
                .eq(StationEntity::getParkId, parkId)
                .eq(StationEntity::getStationCode, stationCode.trim())
                .eq(StationEntity::getDeleted, 0));
        if (existing != null && (exceptId == null || !exceptId.equals(existing.getId()))) {
            throw new BusinessException("STATION_CODE_EXISTS", "站点编码已存在");
        }
    }

    private void ensureUniqueSlotCode(Long parkId, String slotCode, Long exceptId) {
        ParkingSlotEntity existing = parkingSlotMapper.selectOne(new LambdaQueryWrapper<ParkingSlotEntity>()
                .eq(ParkingSlotEntity::getParkId, parkId)
                .eq(ParkingSlotEntity::getSlotCode, slotCode.trim())
                .eq(ParkingSlotEntity::getDeleted, 0));
        if (existing != null && (exceptId == null || !exceptId.equals(existing.getId()))) {
            throw new BusinessException("SLOT_CODE_EXISTS", "车位编码已存在");
        }
    }

    private void ensureUniquePileCode(Long parkId, String pileCode, Long exceptId) {
        ChargingPileEntity existing = chargingPileMapper.selectOne(new LambdaQueryWrapper<ChargingPileEntity>()
                .eq(ChargingPileEntity::getParkId, parkId)
                .eq(ChargingPileEntity::getPileCode, pileCode.trim())
                .eq(ChargingPileEntity::getDeleted, 0));
        if (existing != null && (exceptId == null || !exceptId.equals(existing.getId()))) {
            throw new BusinessException("PILE_CODE_EXISTS", "充电桩编码已存在");
        }
    }

    private void ensureSlotNotBound(Long parkingSlotId, Long exceptPileId) {
        ChargingPileEntity existing = chargingPileMapper.selectOne(new LambdaQueryWrapper<ChargingPileEntity>()
                .eq(ChargingPileEntity::getParkingSlotId, parkingSlotId)
                .eq(ChargingPileEntity::getDeleted, 0));
        if (existing != null && (exceptPileId == null || !exceptPileId.equals(existing.getId()))) {
            throw new BusinessException("SLOT_ALREADY_BOUND", "该车位已绑定其他充电桩");
        }
    }

    private void ensureUniqueCabinetCode(Long parkId, String cabinetCode, Long exceptId) {
        BatterySwapCabinetEntity existing = batterySwapCabinetMapper.selectOne(
                new LambdaQueryWrapper<BatterySwapCabinetEntity>()
                        .eq(BatterySwapCabinetEntity::getParkId, parkId)
                        .eq(BatterySwapCabinetEntity::getCabinetCode, cabinetCode.trim())
                        .eq(BatterySwapCabinetEntity::getDeleted, 0));
        if (existing != null && (exceptId == null || !exceptId.equals(existing.getId()))) {
            throw new BusinessException("SWAP_CABINET_CODE_EXISTS", "换电柜编码已存在");
        }
    }

    private StationEntity requireStation(Long stationId) {
        StationEntity station = stationMapper.selectById(stationId);
        if (station == null || station.getDeleted() != null && station.getDeleted() != 0) {
            throw new BusinessException("STATION_NOT_FOUND", "站点不存在");
        }
        return station;
    }

    private ParkingSlotEntity requireParkingSlot(Long slotId) {
        ParkingSlotEntity slot = parkingSlotMapper.selectById(slotId);
        if (slot == null || slot.getDeleted() != null && slot.getDeleted() != 0) {
            throw new BusinessException("SLOT_NOT_FOUND", "车位不存在");
        }
        return slot;
    }

    private ChargingPileEntity requireChargingPile(Long pileId) {
        ChargingPileEntity pile = chargingPileMapper.selectById(pileId);
        if (pile == null || pile.getDeleted() != null && pile.getDeleted() != 0) {
            throw new BusinessException("PILE_NOT_FOUND", "充电桩不存在");
        }
        return pile;
    }

    private BatterySwapCabinetEntity requireBatterySwapCabinet(Long cabinetId) {
        BatterySwapCabinetEntity cabinet = batterySwapCabinetMapper.selectById(cabinetId);
        if (cabinet == null || cabinet.getDeleted() != null && cabinet.getDeleted() != 0) {
            throw new BusinessException("SWAP_CABINET_NOT_FOUND", "换电柜不存在");
        }
        return cabinet;
    }

    private String resolveStationStatus(String status, String fallback) {
        if (status == null || status.isBlank()) {
            return fallback;
        }
        return "INACTIVE".equals(status) ? "INACTIVE" : "ACTIVE";
    }

    private String resolveSlotStatus(String status, String fallback) {
        if (status == null || status.isBlank()) {
            return fallback;
        }
        try {
            return ParkingSlotStatus.valueOf(status).name();
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("SLOT_STATUS_INVALID", "无效的车位/充电桩状态");
        }
    }

    private String resolveCabinetStatus(String status, String fallback) {
        if (status == null || status.isBlank()) {
            return fallback;
        }
        return status.trim().toUpperCase(Locale.ROOT);
    }

    private void validateStationType(String stationType) {
        try {
            StationType.valueOf(stationType);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("STATION_TYPE_INVALID", "无效的站点类型");
        }
    }

    private void validateSlotType(String slotType) {
        if (slotType == null || slotType.isBlank()) {
            return;
        }
        try {
            ParkingSlotType.valueOf(slotType);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("SLOT_TYPE_INVALID", "无效的车位类型");
        }
    }

    private StationView toStationView(StationEntity station, String parkName) {
        return new StationView(
                station.getId(),
                station.getParkId(),
                parkName,
                station.getStationCode(),
                station.getStationName(),
                station.getStationType(),
                station.getCoordX(),
                station.getCoordY(),
                station.getCoordLng(),
                station.getCoordLat(),
                station.getArea(),
                station.getStatus(),
                station.getSortOrder(),
                station.getCapacityLimit(),
                station.getAnchorNodeCode(),
                station.getServiceDirection(),
                station.getAllowedVehicleTypes(),
                station.getUnreachableReason(),
                station.getUnreachableUntil(),
                station.getRemark(),
                station.getCreatedAt(),
                station.getUpdatedAt());
    }

    private ParkingSlotView toParkingSlotView(ParkingSlotEntity slot, String parkName) {
        return new ParkingSlotView(
                slot.getId(),
                slot.getParkId(),
                parkName,
                slot.getSlotCode(),
                slot.getSlotName(),
                slot.getSlotType(),
                slot.getCoordX(),
                slot.getCoordY(),
                slot.getStatus(),
                slot.getOccupiedVehicleId(),
                slot.getSortOrder(),
                slot.getFacingDirection(),
                slot.getEntryNodeCode(),
                slot.getExitNodeCode(),
                slot.getBlockingMainRoad(),
                slot.getRemark(),
                slot.getCreatedAt(),
                slot.getUpdatedAt());
    }

    private ChargingPileView toChargingPileView(ChargingPileEntity pile,
                                                String parkName,
                                                ParkingSlotEntity slot) {
        return new ChargingPileView(
                pile.getId(),
                pile.getParkId(),
                parkName,
                pile.getPileCode(),
                pile.getPileName(),
                pile.getParkingSlotId(),
                slot != null ? slot.getSlotCode() : null,
                pile.getStatus(),
                pile.getOccupiedVehicleId(),
                pile.getMaxPowerKw(),
                pile.getSortOrder(),
                pile.getEntryNodeCode(),
                pile.getExitNodeCode(),
                pile.getPlugType(),
                pile.getReservationState(),
                pile.getEstimatedReleaseAt(),
                pile.getRemark(),
                pile.getCreatedAt(),
                pile.getUpdatedAt());
    }

    private BatterySwapCabinetView toBatterySwapCabinetView(BatterySwapCabinetEntity cabinet, String parkName) {
        return new BatterySwapCabinetView(
                cabinet.getId(),
                cabinet.getParkId(),
                parkName,
                cabinet.getCabinetCode(),
                cabinet.getCabinetName(),
                cabinet.getCoordX(),
                cabinet.getCoordY(),
                cabinet.getSlotCount(),
                cabinet.getStatus(),
                cabinet.getRemark(),
                cabinet.getCreatedAt(),
                cabinet.getUpdatedAt());
    }
}
