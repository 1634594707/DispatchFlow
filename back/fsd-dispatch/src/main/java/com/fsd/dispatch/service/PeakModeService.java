package com.fsd.dispatch.service;

import java.time.LocalDateTime;
import java.util.List;

public interface PeakModeService {

    PeakModeStateView getState(Long parkId);

    boolean isPeakMode(Long parkId);

    PeakModeStateView setMode(Long parkId, String mode, String templateCode, String scheduleCron, String scheduleEndCron);

    List<PeakModeStateView> listStates();

    void stampPeakFired(Long parkId, LocalDateTime firedAt);

    void stampEndFired(Long parkId, LocalDateTime firedAt);

    record PeakModeStateView(Long id,
                             Long parkId,
                             String mode,
                             String templateCode,
                             String scheduleCron,
                             String scheduleEndCron,
                             LocalDateTime lastSchedulePeakAt,
                             LocalDateTime lastScheduleEndAt,
                             LocalDateTime enabledAt,
                             LocalDateTime updatedAt) {
    }
}
