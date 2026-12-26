package com.fsd.admin.service.impl;

import com.fsd.admin.service.FieldOpsTicketAdminService;
import com.fsd.admin.vo.AdminFieldOpsTicketResponse;
import com.fsd.dispatch.service.FieldOpsTicketService;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class FieldOpsTicketAdminServiceImpl implements FieldOpsTicketAdminService {

    private final FieldOpsTicketService fieldOpsTicketService;

    public FieldOpsTicketAdminServiceImpl(FieldOpsTicketService fieldOpsTicketService) {
        this.fieldOpsTicketService = fieldOpsTicketService;
    }

    @Override
    public AdminFieldOpsTicketResponse assignFromException(Long exceptionId, Long assigneeUserId,
                                                           String notes, String operator) {
        return assignFromException(exceptionId, assigneeUserId, notes, operator, null);
    }

    @Override
    public AdminFieldOpsTicketResponse assignFromException(Long exceptionId, Long assigneeUserId,
                                                           String notes, String operator, Long parkId) {
        return toResponse(fieldOpsTicketService.assignFromException(
                exceptionId, assigneeUserId, notes, operator, parkId));
    }

    @Override
    public List<AdminFieldOpsTicketResponse> listTickets(Long assigneeUserId, String status) {
        return listTickets(assigneeUserId, status, null);
    }

    @Override
    public List<AdminFieldOpsTicketResponse> listTickets(Long assigneeUserId, String status, Long parkId) {
        return fieldOpsTicketService.listTickets(assigneeUserId, status, parkId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Override
    public AdminFieldOpsTicketResponse updateStatus(Long ticketId, String status, String notes) {
        return updateStatus(ticketId, status, notes, null);
    }

    @Override
    public AdminFieldOpsTicketResponse updateStatus(Long ticketId, String status, String notes, Long parkId) {
        return toResponse(fieldOpsTicketService.updateStatus(ticketId, status, notes, parkId));
    }

    private AdminFieldOpsTicketResponse toResponse(FieldOpsTicketService.TicketView ticket) {
        return AdminFieldOpsTicketResponse.builder()
                .id(ticket.id())
                .exceptionId(ticket.exceptionId())
                .assigneeUserId(ticket.assigneeUserId())
                .assigneeName(ticket.assigneeName())
                .status(ticket.status())
                .notes(ticket.notes())
                .exceptionType(ticket.exceptionType())
                .exceptionMsg(ticket.exceptionMsg())
                .createdAt(ticket.createdAt())
                .build();
    }
}
