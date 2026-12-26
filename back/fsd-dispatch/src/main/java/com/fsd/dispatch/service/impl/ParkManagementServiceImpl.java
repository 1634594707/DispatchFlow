package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.common.enums.ParkStatus;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.ParkEntity;
import com.fsd.dispatch.mapper.ParkMapper;
import com.fsd.dispatch.service.ParkManagementService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ParkManagementServiceImpl implements ParkManagementService {

    private final ParkMapper parkMapper;

    public ParkManagementServiceImpl(ParkMapper parkMapper) {
        this.parkMapper = parkMapper;
    }

    @Override
    public List<ParkView> listParks() {
        return parkMapper.selectList(new LambdaQueryWrapper<ParkEntity>()
                        .eq(ParkEntity::getDeleted, 0)
                        .orderByDesc(ParkEntity::getDefaultFlag)
                        .orderByAsc(ParkEntity::getId))
                .stream()
                .map(this::toParkView)
                .toList();
    }

    @Override
    public Map<Long, String> parkNames() {
        Map<Long, String> names = new HashMap<>();
        parkMapper.selectList(new LambdaQueryWrapper<ParkEntity>()
                        .select(ParkEntity::getId, ParkEntity::getParkName)
                        .eq(ParkEntity::getDeleted, 0))
                .forEach(park -> names.put(park.getId(), park.getParkName()));
        return names;
    }

    @Override
    public ParkView requirePark(Long parkId) {
        return toParkView(requireParkEntity(parkId));
    }

    @Override
    @Transactional
    public ParkView createPark(UpsertParkCommand command) {
        ensureUniqueParkCode(command.parkCode(), null);
        ParkEntity park = new ParkEntity();
        applyParkFields(park, command);
        park.setStatus(resolveParkStatus(command.status(), ParkStatus.ACTIVE.name()));
        park.setDefaultFlag(Boolean.TRUE.equals(command.defaultPark()) ? 1 : 0);
        park.setDeleted(0);
        if (park.getDefaultFlag() != null && park.getDefaultFlag() == 1) {
            clearDefaultParkFlag(null);
        }
        parkMapper.insert(park);
        return toParkView(park);
    }

    @Override
    @Transactional
    public ParkView updatePark(Long parkId, UpsertParkCommand command) {
        ParkEntity park = requireParkEntity(parkId);
        ensureUniqueParkCode(command.parkCode(), parkId);
        applyParkFields(park, command);
        if (command.status() != null && !command.status().isBlank()) {
            park.setStatus(resolveParkStatus(command.status(), park.getStatus()));
        }
        if (command.defaultPark() != null) {
            if (command.defaultPark()) {
                clearDefaultParkFlag(parkId);
                park.setDefaultFlag(1);
            } else if (park.getDefaultFlag() != null && park.getDefaultFlag() == 1) {
                throw new BusinessException("PARK_DEFAULT_REQUIRED", "至少保留一个默认园区");
            }
        }
        parkMapper.updateById(park);
        return toParkView(park);
    }

    @Override
    @Transactional
    public ParkView toggleParkStatus(Long parkId) {
        ParkEntity park = requireParkEntity(parkId);
        if (park.getDefaultFlag() != null && park.getDefaultFlag() == 1
                && ParkStatus.ACTIVE.name().equals(park.getStatus())) {
            throw new BusinessException("PARK_DEFAULT_DISABLE", "默认园区不能停用");
        }
        park.setStatus(ParkStatus.ACTIVE.name().equals(park.getStatus())
                ? ParkStatus.INACTIVE.name()
                : ParkStatus.ACTIVE.name());
        parkMapper.updateById(park);
        return toParkView(park);
    }

    private void clearDefaultParkFlag(Long exceptParkId) {
        List<ParkEntity> defaults = parkMapper.selectList(new LambdaQueryWrapper<ParkEntity>()
                .eq(ParkEntity::getDeleted, 0)
                .eq(ParkEntity::getDefaultFlag, 1));
        for (ParkEntity entity : defaults) {
            if (exceptParkId == null || !exceptParkId.equals(entity.getId())) {
                entity.setDefaultFlag(0);
                parkMapper.updateById(entity);
            }
        }
    }

    private void applyParkFields(ParkEntity park, UpsertParkCommand command) {
        park.setParkCode(command.parkCode().trim());
        park.setParkName(command.parkName().trim());
        park.setMapWidth(command.mapWidth());
        park.setMapHeight(command.mapHeight());
        park.setMinZoom(command.minZoom());
        park.setMaxZoom(command.maxZoom());
        park.setVehicleSpeedPxPerSecond(command.vehicleSpeedPxPerSecond());
        park.setRemark(command.remark());
    }

    private void ensureUniqueParkCode(String parkCode, Long exceptId) {
        ParkEntity existing = parkMapper.selectOne(new LambdaQueryWrapper<ParkEntity>()
                .eq(ParkEntity::getParkCode, parkCode.trim())
                .eq(ParkEntity::getDeleted, 0));
        if (existing != null && (exceptId == null || !exceptId.equals(existing.getId()))) {
            throw new BusinessException("PARK_CODE_EXISTS", "园区编码已存在");
        }
    }

    private ParkEntity requireParkEntity(Long parkId) {
        ParkEntity park = parkMapper.selectById(parkId);
        if (park == null || park.getDeleted() != null && park.getDeleted() != 0) {
            throw new BusinessException("PARK_NOT_FOUND", "园区不存在");
        }
        return park;
    }

    private String resolveParkStatus(String status, String fallback) {
        if (status == null || status.isBlank()) {
            return fallback;
        }
        try {
            return ParkStatus.valueOf(status).name();
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("PARK_STATUS_INVALID", "无效的园区状态");
        }
    }

    private ParkView toParkView(ParkEntity park) {
        return new ParkView(
                park.getId(),
                park.getParkCode(),
                park.getParkName(),
                park.getMapWidth(),
                park.getMapHeight(),
                park.getMinZoom(),
                park.getMaxZoom(),
                park.getVehicleSpeedPxPerSecond(),
                park.getStatus(),
                park.getDefaultFlag() != null && park.getDefaultFlag() == 1,
                park.getRemark(),
                park.getCreatedAt(),
                park.getUpdatedAt());
    }
}
