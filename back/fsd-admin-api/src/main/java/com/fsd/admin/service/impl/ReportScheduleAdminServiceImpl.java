package com.fsd.admin.service.impl;

import com.fsd.admin.dto.AdminReportScheduleUpsertRequest;
import com.fsd.admin.service.ReportScheduleAdminService;
import com.fsd.admin.vo.AdminReportScheduleResponse;
import com.fsd.dispatch.service.ReportScheduleService;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ReportScheduleAdminServiceImpl implements ReportScheduleAdminService {

    private final ReportScheduleService reportScheduleService;

    public ReportScheduleAdminServiceImpl(ReportScheduleService reportScheduleService) {
        this.reportScheduleService = reportScheduleService;
    }

    @Override
    public List<AdminReportScheduleResponse> list() {
        return list(null);
    }

    @Override
    public List<AdminReportScheduleResponse> list(Long parkId) {
        return reportScheduleService.list(parkId).stream().map(this::toResponse).toList();
    }

    @Override
    public AdminReportScheduleResponse upsert(AdminReportScheduleUpsertRequest request) {
        return upsert(request, null);
    }

    @Override
    public AdminReportScheduleResponse upsert(AdminReportScheduleUpsertRequest request, Long scopeParkId) {
        ReportScheduleService.UpsertCommand command = new ReportScheduleService.UpsertCommand(
                request.getId(),
                request.getParkId(),
                request.getCronExpression(),
                request.getRecipients(),
                request.getEnabled());
        return toResponse(reportScheduleService.upsert(command, scopeParkId));
    }

    @Override
    public void delete(Long id) {
        reportScheduleService.delete(id, null);
    }

    @Override
    public void delete(Long id, Long scopeParkId) {
        reportScheduleService.delete(id, scopeParkId);
    }

    private AdminReportScheduleResponse toResponse(ReportScheduleService.ScheduleView entity) {
        return AdminReportScheduleResponse.builder()
                .id(entity.id())
                .parkId(entity.parkId())
                .cronExpression(entity.cronExpression())
                .recipients(entity.recipients())
                .enabled(entity.enabled())
                .lastSentAt(entity.lastSentAt())
                .build();
    }
}
