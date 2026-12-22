package com.fsd.dispatch.service;

import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.config.DispatchPolicyProperties;
import com.fsd.dispatch.core.RankedCandidate;
import com.fsd.dispatch.dispatch.DispatchBatchAssignService;
import com.fsd.dispatch.dispatch.DispatchVehicleAssignService;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.order.entity.OrderEntity;
import com.fsd.order.service.OrderStateService;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DispatchPlanningServiceTest {
    private final OrderStateService orders = mock(OrderStateService.class);
    private final DispatchVehicleAssignService assignment = mock(DispatchVehicleAssignService.class);
    private final DispatchPlanningService service = new DispatchPlanningService(
            mock(DispatchTaskMapper.class), orders, mock(DispatchBatchAssignService.class),
            new DispatchPolicyProperties(), assignment);

    @Test
    void previewUsesReadOnlyScoring() {
        OrderEntity order = new OrderEntity();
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
        OrderEntity order = new OrderEntity();
        when(orders.getOrder(1L)).thenReturn(order);
        when(assignment.rankCandidatesForBatch(order)).thenReturn(List.of());

        assertFalse(service.previewOrder(1L).success());
        verifyNoMoreInteractionsAfterScoring(order);
    }

    private void verifyNoMoreInteractionsAfterScoring(OrderEntity order) {
        verify(assignment).rankCandidatesForBatch(order);
        verifyNoMoreInteractions(assignment);
    }
}
