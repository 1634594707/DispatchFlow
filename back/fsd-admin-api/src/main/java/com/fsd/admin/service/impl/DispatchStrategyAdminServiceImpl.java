package com.fsd.admin.service.impl;

import com.fsd.admin.dto.AdminDispatchStrategyUpsertRequest;
import com.fsd.admin.service.DispatchStrategyAdminService;
import com.fsd.admin.vo.AdminDispatchStrategyResponse;
import com.fsd.admin.vo.AdminStrategyChangeLogResponse;
import com.fsd.dispatch.service.DispatchStrategyManagementService;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class DispatchStrategyAdminServiceImpl implements DispatchStrategyAdminService {

    private final DispatchStrategyManagementService strategyManagementService;

    public DispatchStrategyAdminServiceImpl(DispatchStrategyManagementService strategyManagementService) {
        this.strategyManagementService = strategyManagementService;
    }

    @Override
    public List<AdminDispatchStrategyResponse> listProfiles() {
        return listProfiles(null);
    }

    /** 路线图 2.1：按园区过滤，同时保留全局模板（park_id IS NULL）。 */
    @Override
    public List<AdminDispatchStrategyResponse> listProfiles(Long parkId) {
        return strategyManagementService.listProfiles(parkId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Override
    public List<AdminStrategyChangeLogResponse> listChangeLogs() {
        return strategyManagementService.listChangeLogs().stream()
                .map(log -> AdminStrategyChangeLogResponse.builder()
                        .id(log.id())
                        .profileId(log.profileId())
                        .profileName(log.profileName())
                        .changeType(log.changeType())
                        .operatorName(log.operatorName())
                        .changeSummary(log.changeSummary())
                        .createdAt(log.createdAt())
                        .build())
                .toList();
    }

    @Override
    public AdminDispatchStrategyResponse create(AdminDispatchStrategyUpsertRequest request, String operatorName) {
        return toResponse(strategyManagementService.create(toCommand(request), operatorName));
    }

    @Override
    public AdminDispatchStrategyResponse update(Long id, AdminDispatchStrategyUpsertRequest request, String operatorName) {
        return toResponse(strategyManagementService.update(id, toCommand(request), operatorName));
    }

    @Override
    public void activate(Long id, String operatorName) {
        strategyManagementService.activate(id, operatorName);
    }

    private DispatchStrategyManagementService.UpsertCommand toCommand(AdminDispatchStrategyUpsertRequest request) {
        return new DispatchStrategyManagementService.UpsertCommand(
                request.getProfileName(),
                request.getProfileType(),
                request.getGrayPercent(),
                request.getParkId(),
                request.getWeightDistance(),
                request.getWeightSocMargin(),
                request.getWeightPluggedStandbyBonus(),
                request.getMinAssignableSoc(),
                request.getFullSoc(),
                request.getEnergyRecoveryMode(),
                request.getRemark());
    }

    private AdminDispatchStrategyResponse toResponse(DispatchStrategyManagementService.ProfileView entity) {
        return AdminDispatchStrategyResponse.builder()
                .id(entity.id())
                .profileName(entity.profileName())
                .profileType(entity.profileType())
                .active(entity.active())
                .grayPercent(entity.grayPercent())
                .parkId(entity.parkId())
                .weightDistance(entity.weightDistance())
                .weightSocMargin(entity.weightSocMargin())
                .weightPluggedStandbyBonus(entity.weightPluggedStandbyBonus())
                .minAssignableSoc(entity.minAssignableSoc())
                .fullSoc(entity.fullSoc())
                .energyRecoveryMode(entity.energyRecoveryMode())
                .remark(entity.remark())
                .updatedAt(entity.updatedAt())
                .build();
    }
}
