package com.fsd.admin.service.impl;

import com.fsd.admin.dto.AdminAlertSettingsUpsertRequest;
import com.fsd.admin.service.AlertSettingsAdminService;
import com.fsd.admin.vo.AdminAlertSettingsResponse;
import com.fsd.dispatch.service.AlertSettingsService;
import org.springframework.stereotype.Service;

@Service
public class AlertSettingsAdminServiceImpl implements AlertSettingsAdminService {

    private final AlertSettingsService alertSettingsService;

    public AlertSettingsAdminServiceImpl(AlertSettingsService alertSettingsService) {
        this.alertSettingsService = alertSettingsService;
    }

    @Override
    public AdminAlertSettingsResponse getSettings(Long userId) {
        return AdminAlertSettingsResponse.builder()
                .rulesJson(alertSettingsService.getRules(userId))
                .build();
    }

    @Override
    public AdminAlertSettingsResponse saveSettings(Long userId, AdminAlertSettingsUpsertRequest request) {
        return AdminAlertSettingsResponse.builder()
                .rulesJson(alertSettingsService.saveRules(userId, request.getRulesJson()))
                .build();
    }
}
