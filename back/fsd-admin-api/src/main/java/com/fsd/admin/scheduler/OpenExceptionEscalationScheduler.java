package com.fsd.admin.scheduler;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.admin.entity.AdminUserEntity;
import com.fsd.admin.mapper.AdminUserMapper;
import com.fsd.common.enums.AdminRole;
import com.fsd.dispatch.event.DispatchEventType;
import com.fsd.dispatch.service.DispatchExceptionService;
import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class OpenExceptionEscalationScheduler {

    public static final String EVENT_ESCALATED = DispatchEventType.EXCEPTION_ESCALATED;

    private final DispatchExceptionService dispatchExceptionService;
    private final AdminUserMapper adminUserMapper;

    @Value("${fsd.alert.open-timeout-minutes:30}")
    private int openTimeoutMinutes;

    public OpenExceptionEscalationScheduler(DispatchExceptionService dispatchExceptionService,
                                            AdminUserMapper adminUserMapper) {
        this.dispatchExceptionService = dispatchExceptionService;
        this.adminUserMapper = adminUserMapper;
    }

    @Scheduled(fixedDelayString = "${fsd.alert.escalation-check-ms:60000}")
    public void escalateStaleOpenExceptions() {
        LocalDateTime threshold = LocalDateTime.now().minusMinutes(openTimeoutMinutes);
        long adminCount = adminUserMapper.selectCount(new LambdaQueryWrapper<AdminUserEntity>()
                .eq(AdminUserEntity::getDeleted, 0)
                .eq(AdminUserEntity::getStatus, "ACTIVE")
                .eq(AdminUserEntity::getRole, AdminRole.ADMIN.name()));
        dispatchExceptionService.escalateStaleOpenExceptions(threshold, Math.toIntExact(adminCount));
    }
}
