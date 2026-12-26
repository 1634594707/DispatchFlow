package com.fsd.dispatch.service;

import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.config.DispatchPolicyProperties;
import com.fsd.dispatch.core.RankedCandidate;
import com.fsd.dispatch.dispatch.DispatchBatchAssignService;
import com.fsd.dispatch.dispatch.DispatchVehicleAssignService;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.order.dto.OrderSnapshot;
import com.fsd.order.service.OrderQueryService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DispatchPlanningServiceTest {
    private final OrderQueryService orders = mock(OrderQueryService.class);
    private final DispatchVehicleAssignService assignment = mock(DispatchVehicleAssignService.class);
    private final DispatchTaskMapper tasks = mock(DispatchTaskMapper.class);
    private final DispatchBatchAssignService batch = mock(DispatchBatchAssignService.class);
    private final DispatchPolicyProperties policy = new DispatchPolicyProperties();
    private final DispatchPlanningService service = new DispatchPlanningService(tasks, orders, batch, policy, assignment);

    @Test
    void disabledMatchingKeepsSubmissionOrder() {
        assertEquals(List.of(1L, 2L), service.orderForMatching(List.of(1L, 2L)));
        verifyNoInteractions(batch);
    }

    @Test
    void enabledMatchingMapsOrderPlanBackToTasks() {
        policy.setBatchEnabled(true);
        stubTaskOrder(1L, 11L);
        stubTaskOrder(2L, 12L);
        Map<Long, String> plan = new LinkedHashMap<>();
        plan.put(12L, "PARK-AV-01");
        plan.put(11L, "PARK-AV-02");
        when(batch.assignOrders(any())).thenReturn(new DispatchBatchAssignService.BatchAssignOutcome(
                "HUNGARIAN", 2, 2, 2, 215D, 500D, 285D, plan));

        assertEquals(List.of(2L, 1L), service.orderForMatching(List.of(1L, 2L)));
    }

    @Test
    void matchingFailureFallsBackToSubmissionOrder() {
        policy.setBatchEnabled(true);
        stubTaskOrder(1L, 11L);
        stubTaskOrder(2L, 12L);
        when(batch.assignOrders(any())).thenThrow(new IllegalStateException("matrix blew up"));

        assertEquals(List.of(1L, 2L), service.orderForMatching(List.of(1L, 2L)));
        verify(batch).assignOrders(any());
    }

    private void stubTaskOrder(long taskId, long orderId) {
        DispatchTaskEntity task = new DispatchTaskEntity();
        task.setOrderId(orderId);
        when(tasks.selectById(taskId)).thenReturn(task);
        OrderSnapshot order = new OrderSnapshot();
        order.setId(orderId);
        when(orders.getOrder(orderId)).thenReturn(order);
    }

    @Test
    void previewUsesReadOnlyScoring() {
        OrderSnapshot order = new OrderSnapshot();
        when(orders.getOrder(1L)).thenReturn(order);
        when(assignment.rankCandidatesForBatch(order)).thenReturn(List.of(
                new RankedCandidate(2L, "AV-02", 1D, 2D, 0D, 0D, 1D, 3D)));

        var preview = service.previewOrder(1L);

        assertTrue(preview.success());
        assertEquals(3D, preview.totalScore());
        verify(assignment).rankCandidatesForBatch(order);
        verifyNoMoreInteractions(assignment);
    }

    @Test
    void previewSkipsMissingOrdersAndPropagatesOtherFailures() {
        when(orders.getOrder(1L)).thenThrow(new BusinessException("ORDER_NOT_FOUND", "missing"));
        assertNull(service.previewOrder(1L));
        verifyNoInteractions(assignment);

        when(orders.getOrder(2L)).thenThrow(new BusinessException("STORE_UNAVAILABLE", "unavailable"));
        assertThrows(BusinessException.class, () -> service.previewOrder(2L));
    }

    @Test
    void previewReportsUnavailableCandidates() {
        OrderSnapshot order = new OrderSnapshot();
        when(orders.getOrder(1L)).thenReturn(order);
        when(assignment.rankCandidatesForBatch(order)).thenReturn(List.of());

        assertFalse(service.previewOrder(1L).success());
        verifyNoMoreInteractionsAfterScoring(order);
    }

    private void verifyNoMoreInteractionsAfterScoring(OrderSnapshot order) {
        verify(assignment).rankCandidatesForBatch(order);
        verifyNoMoreInteractions(assignment);
    }
}
