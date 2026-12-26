package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.dispatch.entity.UserAlertSettingEntity;
import com.fsd.dispatch.mapper.UserAlertSettingMapper;
import com.fsd.dispatch.service.AlertSettingsService;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AlertSettingsServiceImpl implements AlertSettingsService {

    static final String DEFAULT_RULES =
            "{\"soundEnabled\":true,\"browserNotifyEnabled\":true,\"severityFilter\":[\"HIGH\",\"MEDIUM\"]}";

    private final UserAlertSettingMapper userAlertSettingMapper;

    public AlertSettingsServiceImpl(UserAlertSettingMapper userAlertSettingMapper) {
        this.userAlertSettingMapper = userAlertSettingMapper;
    }

    @Override
    public String getRules(Long userId) {
        UserAlertSettingEntity entity = userAlertSettingMapper.selectOne(
                new LambdaQueryWrapper<UserAlertSettingEntity>().eq(UserAlertSettingEntity::getUserId, userId));
        return entity == null ? DEFAULT_RULES : entity.getRulesJson();
    }

    @Override
    @Transactional
    public String saveRules(Long userId, String rulesJson) {
        UserAlertSettingEntity entity = userAlertSettingMapper.selectOne(
                new LambdaQueryWrapper<UserAlertSettingEntity>().eq(UserAlertSettingEntity::getUserId, userId));
        if (entity == null) {
            entity = new UserAlertSettingEntity();
            entity.setUserId(userId);
            entity.setRulesJson(rulesJson);
            entity.setUpdatedAt(LocalDateTime.now());
            userAlertSettingMapper.insert(entity);
        } else {
            entity.setRulesJson(rulesJson);
            entity.setUpdatedAt(LocalDateTime.now());
            userAlertSettingMapper.updateById(entity);
        }
        return rulesJson;
    }
}
