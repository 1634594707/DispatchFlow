package com.fsd.admin.service.impl;

import com.fsd.admin.entity.AdminUserEntity;
import com.fsd.admin.mapper.AdminUserMapper;
import com.fsd.dispatch.service.FieldOpsAssigneeDirectory;
import org.springframework.stereotype.Service;

@Service
public class AdminFieldOpsAssigneeDirectory implements FieldOpsAssigneeDirectory {

    private final AdminUserMapper adminUserMapper;

    public AdminFieldOpsAssigneeDirectory(AdminUserMapper adminUserMapper) {
        this.adminUserMapper = adminUserMapper;
    }

    @Override
    public boolean exists(Long userId) {
        AdminUserEntity user = userId == null ? null : adminUserMapper.selectById(userId);
        return user != null && (user.getDeleted() == null || user.getDeleted() == 0);
    }

    @Override
    public String displayName(Long userId) {
        AdminUserEntity user = userId == null ? null : adminUserMapper.selectById(userId);
        return user == null ? null : user.getDisplayName();
    }
}
