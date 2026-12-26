package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.dto.DispatchExceptionResolveRequest;
import com.fsd.dispatch.entity.DispatchExceptionRecordEntity;
import com.fsd.dispatch.entity.FieldOpsTicketEntity;
import com.fsd.dispatch.mapper.DispatchExceptionRecordMapper;
import com.fsd.dispatch.mapper.FieldOpsTicketMapper;
import com.fsd.dispatch.service.DispatchExceptionService;
import com.fsd.dispatch.service.FieldOpsAssigneeDirectory;
import com.fsd.dispatch.service.FieldOpsTicketService;
import com.fsd.order.service.OrderQueryService;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FieldOpsTicketServiceImpl implements FieldOpsTicketService {

    private final FieldOpsTicketMapper ticketMapper;
    private final DispatchExceptionRecordMapper exceptionRecordMapper;
    private final FieldOpsAssigneeDirectory assigneeDirectory;
    private final DispatchExceptionService dispatchExceptionService;
    private final OrderQueryService orderQueryService;

    public FieldOpsTicketServiceImpl(FieldOpsTicketMapper ticketMapper,
                                     DispatchExceptionRecordMapper exceptionRecordMapper,
                                     FieldOpsAssigneeDirectory assigneeDirectory,
                                     DispatchExceptionService dispatchExceptionService,
                                     OrderQueryService orderQueryService) {
        this.ticketMapper = ticketMapper;
        this.exceptionRecordMapper = exceptionRecordMapper;
        this.assigneeDirectory = assigneeDirectory;
        this.dispatchExceptionService = dispatchExceptionService;
        this.orderQueryService = orderQueryService;
    }

    @Override
    @Transactional
    public TicketView assignFromException(Long exceptionId, Long assigneeUserId,
                                          String notes, String operator, Long parkId) {
        DispatchExceptionRecordEntity exception = exceptionRecordMapper.selectById(exceptionId);
        if (exception == null) {
            throw new BusinessException("EXCEPTION_NOT_FOUND", "异常记录不存在");
        }
        ensureExceptionPark(exception, parkId);
        if (!assigneeDirectory.exists(assigneeUserId)) {
            throw new BusinessException("ASSIGNEE_NOT_FOUND", "指派用户不存在");
        }
        FieldOpsTicketEntity ticket = new FieldOpsTicketEntity();
        ticket.setExceptionId(exceptionId);
        ticket.setAssigneeUserId(assigneeUserId);
        ticket.setStatus("OPEN");
        ticket.setNotes(notes);
        ticket.setCreatedBy(operator);
        ticket.setCreatedAt(LocalDateTime.now());
        ticket.setUpdatedAt(LocalDateTime.now());
        ticketMapper.insert(ticket);
        return toView(ticket, exception);
    }

    @Override
    public List<TicketView> listTickets(Long assigneeUserId, String status, Long parkId) {
        LambdaQueryWrapper<FieldOpsTicketEntity> query = new LambdaQueryWrapper<FieldOpsTicketEntity>()
                .orderByDesc(FieldOpsTicketEntity::getCreatedAt);
        if (assigneeUserId != null) {
            query.eq(FieldOpsTicketEntity::getAssigneeUserId, assigneeUserId);
        }
        if (status != null && !status.isBlank()) {
            query.eq(FieldOpsTicketEntity::getStatus, status);
        }
        return ticketMapper.selectList(query).stream()
                .filter(ticket -> matchesTicketPark(ticket, parkId))
                .map(ticket -> toView(ticket, exceptionRecordMapper.selectById(ticket.getExceptionId())))
                .toList();
    }

    @Override
    @Transactional
    public TicketView updateStatus(Long ticketId, String status, String notes, Long parkId) {
        FieldOpsTicketEntity ticket = ticketMapper.selectById(ticketId);
        if (ticket == null) {
            throw new BusinessException("TICKET_NOT_FOUND", "工单不存在");
        }
        DispatchExceptionRecordEntity currentException =
                exceptionRecordMapper.selectById(ticket.getExceptionId());
        ensureExceptionPark(currentException, parkId);
        if (status != null && !status.isBlank()) {
            validateStatusTransition(ticket.getStatus(), status);
            ticket.setStatus(status);
        }
        if (notes != null) {
            ticket.setNotes(notes);
        }
        ticket.setUpdatedAt(LocalDateTime.now());
        ticketMapper.updateById(ticket);
        if ("DONE".equalsIgnoreCase(ticket.getStatus()) && ticket.getExceptionId() != null) {
            resolveLinkedException(ticket.getExceptionId(), notes);
        }
        DispatchExceptionRecordEntity exception =
                exceptionRecordMapper.selectById(ticket.getExceptionId());
        return toView(ticket, exception);
    }

    private void validateStatusTransition(String current, String next) {
        if (current == null || current.equalsIgnoreCase(next)) {
            return;
        }
        if ("DONE".equalsIgnoreCase(current)) {
            throw new BusinessException("TICKET_ALREADY_DONE", "工单已完成");
        }
        if ("OPEN".equalsIgnoreCase(current)
                && !"IN_PROGRESS".equalsIgnoreCase(next)
                && !"DONE".equalsIgnoreCase(next)) {
            throw new BusinessException("TICKET_STATUS_INVALID", "OPEN 工单只能转为 IN_PROGRESS 或 DONE");
        }
        if ("IN_PROGRESS".equalsIgnoreCase(current) && !"DONE".equalsIgnoreCase(next)) {
            throw new BusinessException("TICKET_STATUS_INVALID", "处理中工单只能标记为 DONE");
        }
    }

    private void resolveLinkedException(Long exceptionId, String remark) {
        DispatchExceptionRecordEntity exception = exceptionRecordMapper.selectById(exceptionId);
        if (exception == null || "RESOLVED".equalsIgnoreCase(exception.getExceptionStatus())) {
            return;
        }
        DispatchExceptionResolveRequest request = new DispatchExceptionResolveRequest();
        request.setAction("CLOSE");
        request.setRemark(remark == null ? "现场工单已完成" : remark);
        request.setResolverId("FIELD_OPS");
        request.setResolverName("FIELD_OPS");
        dispatchExceptionService.resolveException(exceptionId, request);
    }

    private void ensureExceptionPark(DispatchExceptionRecordEntity exception, Long parkId) {
        if (parkId == null) {
            return;
        }
        if (exception == null || exception.getOrderId() == null) {
            throw new BusinessException("PARK_SCOPE_DENIED", "异常记录没有可验证的园区");
        }
        if (!parkId.equals(orderQueryService.findParkId(exception.getOrderId()))) {
            throw new BusinessException("PARK_SCOPE_DENIED", "记录不属于当前园区");
        }
    }

    private boolean matchesTicketPark(FieldOpsTicketEntity ticket, Long parkId) {
        if (parkId == null) {
            return true;
        }
        DispatchExceptionRecordEntity exception =
                exceptionRecordMapper.selectById(ticket.getExceptionId());
        if (exception == null || exception.getOrderId() == null) {
            return false;
        }
        return parkId.equals(orderQueryService.findParkId(exception.getOrderId()));
    }

    private TicketView toView(FieldOpsTicketEntity ticket,
                              DispatchExceptionRecordEntity exception) {
        return new TicketView(
                ticket.getId(),
                ticket.getExceptionId(),
                ticket.getAssigneeUserId(),
                assigneeDirectory.displayName(ticket.getAssigneeUserId()),
                ticket.getStatus(),
                ticket.getNotes(),
                exception == null ? null : exception.getExceptionType(),
                exception == null ? null : exception.getExceptionMsg(),
                ticket.getCreatedAt());
    }
}
