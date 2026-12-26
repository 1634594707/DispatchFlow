package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.fsd.dispatch.entity.PeakModeStateEntity;
import com.fsd.dispatch.mapper.PeakModeStateMapper;
import com.fsd.dispatch.service.PeakModeService;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PeakModeServiceImpl implements PeakModeService {

    private final PeakModeStateMapper peakModeStateMapper;

    public PeakModeServiceImpl(PeakModeStateMapper peakModeStateMapper) {
        this.peakModeStateMapper = peakModeStateMapper;
    }

    @Override
    public PeakModeStateView getState(Long parkId) {
        return toView(loadOrCreate(parkId));
    }

    private PeakModeStateEntity loadOrCreate(Long parkId) {
        PeakModeStateEntity state = peakModeStateMapper.selectOne(new LambdaQueryWrapper<PeakModeStateEntity>()
                .eq(PeakModeStateEntity::getParkId, parkId));
        if (state != null) {
            return state;
        }
        PeakModeStateEntity created = new PeakModeStateEntity();
        created.setParkId(parkId);
        created.setMode("NORMAL");
        created.setTemplateCode("DAILY");
        created.setUpdatedAt(LocalDateTime.now());
        peakModeStateMapper.insert(created);
        return created;
    }

    @Override
    public boolean isPeakMode(Long parkId) {
        if (parkId == null) {
            return false;
        }
        PeakModeStateEntity state = loadOrCreate(parkId);
        return "PEAK".equalsIgnoreCase(state.getMode());
    }

    @Override
    @Transactional
    public PeakModeStateView setMode(Long parkId, String mode, String templateCode,
                                       String scheduleCron, String scheduleEndCron) {
        PeakModeStateEntity state = loadOrCreate(parkId);
        state.setMode(mode == null || mode.isBlank() ? "NORMAL" : mode.toUpperCase(Locale.ROOT));
        if (templateCode != null && !templateCode.isBlank()) {
            state.setTemplateCode(templateCode);
        }
        if (scheduleCron != null) {
            state.setScheduleCron(scheduleCron.isBlank() ? null : scheduleCron);
        }
        if (scheduleEndCron != null) {
            state.setScheduleEndCron(scheduleEndCron.isBlank() ? null : scheduleEndCron);
        }
        state.setEnabledAt(LocalDateTime.now());
        state.setUpdatedAt(LocalDateTime.now());
        if (state.getId() == null) {
            peakModeStateMapper.insert(state);
        } else {
            peakModeStateMapper.updateById(state);
        }
        return toView(state);
    }

    @Override
    public List<PeakModeStateView> listStates() {
        return peakModeStateMapper.selectList(new LambdaQueryWrapper<PeakModeStateEntity>())
                .stream()
                .map(this::toView)
                .toList();
    }

    private PeakModeStateView toView(PeakModeStateEntity state) {
        return new PeakModeStateView(
                state.getId(), state.getParkId(), state.getMode(), state.getTemplateCode(),
                state.getScheduleCron(), state.getScheduleEndCron(),
                state.getLastSchedulePeakAt(), state.getLastScheduleEndAt(),
                state.getEnabledAt(), state.getUpdatedAt());
    }

    @Override
    public void stampPeakFired(Long parkId, LocalDateTime firedAt) {
        peakModeStateMapper.update(null, new UpdateWrapper<PeakModeStateEntity>()
                .eq("park_id", parkId)
                .set("last_schedule_peak_at", firedAt));
    }

    @Override
    public void stampEndFired(Long parkId, LocalDateTime firedAt) {
        peakModeStateMapper.update(null, new UpdateWrapper<PeakModeStateEntity>()
                .eq("park_id", parkId)
                .set("last_schedule_end_at", firedAt));
    }
}
