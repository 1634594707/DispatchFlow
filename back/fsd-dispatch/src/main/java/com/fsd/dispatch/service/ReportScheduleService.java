package com.fsd.dispatch.service;

import java.time.LocalDateTime;
import java.util.List;

public interface ReportScheduleService {

    List<ScheduleView> list(Long parkId);

    ScheduleView upsert(UpsertCommand command, Long scopeParkId);

    void delete(Long id, Long scopeParkId);

    List<ScheduleView> listEnabled();

    void markSent(Long id, LocalDateTime sentAt);

    record UpsertCommand(Long id,
                         Long parkId,
                         String cronExpression,
                         String recipients,
                         Boolean enabled) {
    }

    record ScheduleView(Long id,
                        Long parkId,
                        String cronExpression,
                        String recipients,
                        boolean enabled,
                        LocalDateTime lastSentAt) {
    }
}
