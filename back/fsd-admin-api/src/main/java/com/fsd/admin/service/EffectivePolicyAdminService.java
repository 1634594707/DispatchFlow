package com.fsd.admin.service;

import com.fsd.admin.vo.AdminEffectivePolicyResponse;

/** 工作台展示当前园区实际生效的派车/补能阈值（P1-05）。 */
public interface EffectivePolicyAdminService {

    AdminEffectivePolicyResponse getEffectivePolicy(Long parkId);
}
