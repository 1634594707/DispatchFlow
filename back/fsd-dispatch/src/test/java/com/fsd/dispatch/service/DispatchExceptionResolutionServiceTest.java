package com.fsd.dispatch.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.dto.DispatchExceptionResolveRequest;
import com.fsd.dispatch.dto.DispatchTaskManualAssignRequest;
import com.fsd.dispatch.entity.DispatchExceptionRecordEntity;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class DispatchExceptionResolutionServiceTest {

    private final DispatchExceptionService exceptions = mock(DispatchExceptionService.class);
    private final DispatchTaskService tasks = mock(DispatchTaskService.class);
    private final DispatchExceptionResolutionService service = new DispatchExceptionResolutionService(exceptions, tasks);

    @Test
    void reassignBeforeResolvingWithTheSameOperator() {
        var exception = new DispatchExceptionRecordEntity();
        exception.setTaskId(10L);
        exception.setExceptionStatus("OPEN");
        when(exceptions.getException(1L)).thenReturn(exception);
        var request = new DispatchExceptionResolveRequest();
        request.setAction("REASSIGN");
        request.setVehicleId(2L);
        request.setResolverId("u1");
        request.setResolverName("dispatcher");
        request.setRemark("done");

        service.resolveException(1L, request);

        var calls = inOrder(tasks, exceptions);
        var assignment = ArgumentCaptor.forClass(DispatchTaskManualAssignRequest.class);
        calls.verify(tasks).reassignTask(eq(10L), assignment.capture());
        calls.verify(exceptions).resolveException(1L, request);
        assertEquals(request.getVehicleId(), assignment.getValue().getVehicleId());
        assertEquals(request.getResolverId(), assignment.getValue().getOperatorId());
        assertEquals(request.getResolverName(), assignment.getValue().getOperatorName());
        assertEquals(request.getRemark(), assignment.getValue().getRemark());
    }

    @Test
    void invalidReassignmentMustStopBeforeEitherWrite() {
        var exception = new DispatchExceptionRecordEntity();
        when(exceptions.getException(1L)).thenReturn(exception);
        var request = new DispatchExceptionResolveRequest();
        request.setAction("REASSIGN");
        exception.setExceptionStatus("RESOLVED");
        var resolved = assertThrows(BusinessException.class, () -> service.resolveException(1L, request));
        assertEquals("DISPATCH_EXCEPTION_ALREADY_RESOLVED", resolved.getCode());

        exception.setExceptionStatus("OPEN");
        var missing = assertThrows(BusinessException.class, () -> service.resolveException(1L, request));
        assertEquals("DISPATCH_EXCEPTION_VEHICLE_REQUIRED", missing.getCode());
        verifyNoInteractions(tasks);
        verify(exceptions, never()).resolveException(any(), any());
    }
}
