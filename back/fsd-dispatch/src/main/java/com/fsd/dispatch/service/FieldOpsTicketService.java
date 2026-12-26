package com.fsd.dispatch.service;

import java.time.LocalDateTime;
import java.util.List;

public interface FieldOpsTicketService {

    TicketView assignFromException(Long exceptionId, Long assigneeUserId,
                                   String notes, String operator, Long parkId);

    List<TicketView> listTickets(Long assigneeUserId, String status, Long parkId);

    TicketView updateStatus(Long ticketId, String status, String notes, Long parkId);

    record TicketView(Long id,
                      Long exceptionId,
                      Long assigneeUserId,
                      String assigneeName,
                      String status,
                      String notes,
                      String exceptionType,
                      String exceptionMsg,
                      LocalDateTime createdAt) {
    }
}
