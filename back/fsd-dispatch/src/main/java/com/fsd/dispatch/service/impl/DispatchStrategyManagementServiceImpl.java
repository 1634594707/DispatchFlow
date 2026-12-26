package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.DispatchStrategyChangeLogEntity;
import com.fsd.dispatch.entity.DispatchStrategyProfileEntity;
import com.fsd.dispatch.mapper.DispatchStrategyChangeLogMapper;
import com.fsd.dispatch.mapper.DispatchStrategyProfileMapper;
import com.fsd.dispatch.service.DispatchStrategyManagementService;
import com.fsd.dispatch.service.DispatchStrategyRuntimeService;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DispatchStrategyManagementServiceImpl implements DispatchStrategyManagementService {

    private final DispatchStrategyProfileMapper profileMapper;
    private final DispatchStrategyChangeLogMapper changeLogMapper;
    private final DispatchStrategyRuntimeService runtimeService;

    public DispatchStrategyManagementServiceImpl(DispatchStrategyProfileMapper profileMapper,
                                                 DispatchStrategyChangeLogMapper changeLogMapper,
                                                 DispatchStrategyRuntimeService runtimeService) {
        this.profileMapper = profileMapper;
        this.changeLogMapper = changeLogMapper;
        this.runtimeService = runtimeService;
    }

    @Override
    public List<ProfileView> listProfiles(Long parkId) {
        LambdaQueryWrapper<DispatchStrategyProfileEntity> query =
                new LambdaQueryWrapper<DispatchStrategyProfileEntity>()
                        .eq(DispatchStrategyProfileEntity::getDeleted, 0);
        if (parkId != null) {
            query.and(wrapper -> wrapper
                    .eq(DispatchStrategyProfileEntity::getParkId, parkId)
                    .or()
                    .isNull(DispatchStrategyProfileEntity::getParkId));
        }
        query.orderByDesc(DispatchStrategyProfileEntity::getActiveFlag)
                .orderByAsc(DispatchStrategyProfileEntity::getId);
        return profileMapper.selectList(query).stream().map(this::toView).toList();
    }

    @Override
    public List<ChangeLogView> listChangeLogs() {
        Page<DispatchStrategyChangeLogEntity> page = changeLogMapper.selectPage(
                new Page<>(1, 100, false),
                new LambdaQueryWrapper<DispatchStrategyChangeLogEntity>()
                        .orderByDesc(DispatchStrategyChangeLogEntity::getCreatedAt));
        return page.getRecords().stream()
                .map(log -> new ChangeLogView(
                        log.getId(),
                        log.getProfileId(),
                        log.getProfileName(),
                        log.getChangeType(),
                        log.getOperatorName(),
                        log.getChangeSummary(),
                        log.getCreatedAt()))
                .toList();
    }

    @Override
    @Transactional
    public ProfileView create(UpsertCommand command, String operatorName) {
        DispatchStrategyProfileEntity entity = new DispatchStrategyProfileEntity();
        apply(entity, command);
        entity.setActiveFlag(0);
        entity.setDeleted(0);
        profileMapper.insert(entity);
        appendLog(entity, "CREATE", operatorName, "新建策略配置");
        runtimeService.refreshCache();
        return toView(entity);
    }

    @Override
    @Transactional
    public ProfileView update(Long id, UpsertCommand command, String operatorName) {
        DispatchStrategyProfileEntity entity = require(id);
        apply(entity, command);
        profileMapper.updateById(entity);
        appendLog(entity, "UPDATE", operatorName, "更新策略参数");
        runtimeService.refreshCache();
        return toView(entity);
    }

    @Override
    @Transactional
    public void activate(Long id, String operatorName) {
        DispatchStrategyProfileEntity target = require(id);
        List<DispatchStrategyProfileEntity> sameType = profileMapper.selectList(
                new LambdaQueryWrapper<DispatchStrategyProfileEntity>()
                        .eq(DispatchStrategyProfileEntity::getDeleted, 0)
                        .eq(DispatchStrategyProfileEntity::getProfileType, target.getProfileType()));
        for (DispatchStrategyProfileEntity profile : sameType) {
            if (Objects.equals(profile.getParkId(), target.getParkId())) {
                profile.setActiveFlag(profile.getId().equals(id) ? 1 : 0);
                profileMapper.updateById(profile);
            }
        }
        appendLog(target, "ACTIVATE", operatorName, "激活策略 " + target.getProfileName());
        runtimeService.refreshCache();
    }

    private void apply(DispatchStrategyProfileEntity entity, UpsertCommand command) {
        entity.setProfileName(command.profileName());
        entity.setProfileType(command.profileType());
        entity.setGrayPercent(Objects.requireNonNullElse(command.grayPercent(), 0));
        entity.setParkId(command.parkId());
        entity.setWeightDistance(command.weightDistance());
        entity.setWeightSocMargin(command.weightSocMargin());
        entity.setWeightPluggedStandbyBonus(command.weightPluggedStandbyBonus());
        entity.setMinAssignableSoc(command.minAssignableSoc());
        entity.setFullSoc(command.fullSoc());
        entity.setEnergyRecoveryMode(
                command.energyRecoveryMode() == null ? "CHARGE" : command.energyRecoveryMode());
        entity.setRemark(command.remark());
    }

    private void appendLog(DispatchStrategyProfileEntity entity, String type, String operator, String summary) {
        DispatchStrategyChangeLogEntity log = new DispatchStrategyChangeLogEntity();
        log.setProfileId(entity.getId());
        log.setProfileName(entity.getProfileName());
        log.setChangeType(type);
        log.setOperatorName(operator);
        log.setChangeSummary(summary);
        changeLogMapper.insert(log);
    }

    private DispatchStrategyProfileEntity require(Long id) {
        DispatchStrategyProfileEntity entity = profileMapper.selectById(id);
        if (entity == null || entity.getDeleted() != null && entity.getDeleted() != 0) {
            throw new BusinessException("STRATEGY_NOT_FOUND", "策略不存在");
        }
        return entity;
    }

    private ProfileView toView(DispatchStrategyProfileEntity entity) {
        return new ProfileView(
                entity.getId(),
                entity.getProfileName(),
                entity.getProfileType(),
                entity.getActiveFlag() != null && entity.getActiveFlag() == 1,
                entity.getGrayPercent(),
                entity.getParkId(),
                entity.getWeightDistance(),
                entity.getWeightSocMargin(),
                entity.getWeightPluggedStandbyBonus(),
                entity.getMinAssignableSoc(),
                entity.getFullSoc(),
                entity.getEnergyRecoveryMode(),
                entity.getRemark(),
                entity.getUpdatedAt());
    }
}
