package com.fsd.dispatch.service;

public interface AlertSettingsService {

    String getRules(Long userId);

    String saveRules(Long userId, String rulesJson);
}
