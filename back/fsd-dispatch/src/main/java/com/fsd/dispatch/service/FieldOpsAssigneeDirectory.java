package com.fsd.dispatch.service;

/**
 * 管理端用户目录端口，由管理模块适配 AdminUserMapper。
 */
public interface FieldOpsAssigneeDirectory {

    boolean exists(Long userId);

    String displayName(Long userId);
}
