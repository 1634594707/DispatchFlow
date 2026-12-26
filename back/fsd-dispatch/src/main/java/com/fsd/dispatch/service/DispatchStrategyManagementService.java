package com.fsd.dispatch.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public interface DispatchStrategyManagementService {

    List<ProfileView> listProfiles(Long parkId);

    List<ChangeLogView> listChangeLogs();

    ProfileView create(UpsertCommand command, String operatorName);

    ProfileView update(Long id, UpsertCommand command, String operatorName);

    void activate(Long id, String operatorName);

    record UpsertCommand(String profileName,
                         String profileType,
                         Integer grayPercent,
                         Long parkId,
                         BigDecimal weightDistance,
                         BigDecimal weightSocMargin,
                         BigDecimal weightPluggedStandbyBonus,
                         Integer minAssignableSoc,
                         Integer fullSoc,
                         String energyRecoveryMode,
                         String remark) {
    }

    record ProfileView(Long id,
                       String profileName,
                       String profileType,
                       boolean active,
                       Integer grayPercent,
                       Long parkId,
                       BigDecimal weightDistance,
                       BigDecimal weightSocMargin,
                       BigDecimal weightPluggedStandbyBonus,
                       Integer minAssignableSoc,
                       Integer fullSoc,
                       String energyRecoveryMode,
                       String remark,
                       LocalDateTime updatedAt) {
    }

    record ChangeLogView(Long id,
                         Long profileId,
                         String profileName,
                         String changeType,
                         String operatorName,
                         String changeSummary,
                         LocalDateTime createdAt) {
    }
}
