package com.fsd.dispatch.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import org.mockito.stubbing.Answer;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.common.enums.DispatchTaskStatus;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.dto.DispatchTaskQueryRequest;
import com.fsd.dispatch.entity.DispatchExceptionRecordEntity;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.mapper.DispatchExceptionRecordMapper;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.dispatch.service.DispatchExceptionService;
import com.fsd.dispatch.service.DispatchTaskService;
import com.fsd.dispatch.vo.DispatchTaskDetailResponse;
import com.fsd.order.service.OrderQueryService;
import com.fsd.order.service.OrderQueryService.DispatchOrder;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DispatchAdminQueryServiceImplTest {

    @Mock
    private DispatchTaskMapper dispatchTaskMapper;
    @Mock
    private DispatchExceptionRecordMapper exceptionRecordMapper;
    @Mock
    private DispatchTaskService dispatchTaskService;
    @Mock
    private DispatchExceptionService dispatchExceptionService;
    @Mock
    private com.fsd.dispatch.service.ParkPilotService parkPilotService;
    @Mock
    private com.fsd.dispatch.fleet.service.FleetRuntimeService fleetRuntimeService;
    @Mock
    private com.fsd.dispatch.fleet.policy.FleetChargePolicy fleetChargePolicy;
    @Mock
    private OrderQueryService orderQueryService;
    @Mock
    private com.fsd.dispatch.service.DispatchRouteService dispatchRouteService;

    @InjectMocks
    private DispatchAdminQueryServiceImpl dispatchAdminQueryService;

    @Test
    void listTasksShouldAttachOpenExceptions() {
        DispatchTaskEntity task = buildTask(10L, "TSK-10", DispatchTaskStatus.MANUAL_PENDING.name());
        DispatchExceptionRecordEntity openException = buildOpenException(1L, 10L, "NO_VEHICLE");
        when(dispatchTaskMapper.selectTaskPage(any(), any(), any())).thenAnswer(fillPage(List.of(task), 1));
        when(exceptionRecordMapper.selectList(any())).thenReturn(List.of(openException));
        when(orderQueryService.findDispatchOrders(List.of(110L)))
                .thenReturn(Map.of(110L, new DispatchOrder(1L, "P1", 8L)));

        var tasks = dispatchAdminQueryService.listTasks();

        assertEquals(1, tasks.size());
        assertEquals("P1", tasks.getFirst().getOrderPriority());
        assertEquals(8L, tasks.getFirst().getRouteId());
        assertEquals(1, tasks.getFirst().getOpenExceptionCount());
        assertNotNull(tasks.getFirst().getPrimaryOpenException());
        assertEquals("NO_VEHICLE", tasks.getFirst().getPrimaryOpenException().getExceptionType());
    }

    @Test
    void getTaskDetailShouldAttachOpenExceptions() {
        DispatchExceptionRecordEntity openException = buildOpenException(2L, 10L, "LOW_SOC");
        when(dispatchTaskService.getTaskDetail(10L)).thenReturn(
                DispatchTaskDetailResponse.builder().taskId(10L).status(DispatchTaskStatus.MANUAL_PENDING.name()).build()
        );
        when(dispatchExceptionService.listOpenExceptionsByTaskId(10L)).thenReturn(List.of(openException));

        var detail = dispatchAdminQueryService.getTaskDetail(10L);

        assertEquals(1, detail.getOpenExceptionCount());
        assertEquals("LOW_SOC", detail.getOpenExceptions().getFirst().getExceptionType());
    }

    @Test
    void listExceptionsShouldAttachTaskSummary() {
        DispatchExceptionRecordEntity openException = buildOpenException(3L, 11L, "NO_VEHICLE");
        DispatchTaskEntity task = buildTask(11L, "TSK-11", DispatchTaskStatus.MANUAL_PENDING.name());

        when(exceptionRecordMapper.selectList(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(openException));
        when(dispatchTaskMapper.selectList(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(task));

        var exceptions = dispatchAdminQueryService.listExceptions();

        assertEquals("TSK-11", exceptions.getFirst().getTaskNo());
        assertEquals(DispatchTaskStatus.MANUAL_PENDING.name(), exceptions.getFirst().getTaskStatus());
    }

    @Test
    void exceptionListAndDetailShouldUseTheSameOrderScope() {
        var inPark = buildOpenException(1L, 10L, "NO_VEHICLE");
        inPark.setOrderId(110L);
        var outsidePark = buildOpenException(2L, 11L, "LOW_SOC");
        outsidePark.setOrderId(111L);
        var noOrder = buildOpenException(3L, 12L, "NO_VEHICLE");
        when(exceptionRecordMapper.selectList(any())).thenReturn(List.of(inPark, outsidePark, noOrder));
        var otherOrder = new DispatchOrder(2L, "P2", null);
        when(orderQueryService.findDispatchOrders(List.of(110L, 111L)))
                .thenReturn(Map.of(110L, new DispatchOrder(1L, "P1", null), 111L, otherOrder));

        var exceptions = dispatchAdminQueryService.listExceptions(1L);
        assertEquals(1, exceptions.size());
        assertEquals(1L, exceptions.getFirst().getId());
        verify(orderQueryService).findDispatchOrders(List.of(110L, 111L));

        when(exceptionRecordMapper.selectById(2L)).thenReturn(outsidePark);
        when(orderQueryService.findDispatchOrders(List.of(111L))).thenReturn(Map.of(111L, otherOrder));
        BusinessException denied = assertThrows(BusinessException.class,
                () -> dispatchAdminQueryService.getException(2L, 1L));
        assertEquals("PARK_SCOPE_DENIED", denied.getCode());
    }

    @Test
    void getInterventionQueueShouldReturnManualPendingAndOpenExceptions() {
        DispatchTaskEntity manualTask = buildTask(20L, "TSK-20", DispatchTaskStatus.MANUAL_PENDING.name());
        DispatchExceptionRecordEntity openException = buildOpenException(4L, 20L, "NO_VEHICLE");

        when(dispatchTaskMapper.countPoolTasks(null)).thenReturn(Map.of("manual_pending_count", 1L));
        when(dispatchTaskMapper.selectTaskPoolPage(any(), any(), any()))
                .thenAnswer(fillPage(List.of(), 0))
                .thenAnswer(fillPage(List.of(manualTask), 1));
        when(dispatchExceptionService.countOpenExceptions(null)).thenReturn(1L);
        when(dispatchExceptionService.listOpenExceptions(null, 20)).thenReturn(List.of(openException));
        when(exceptionRecordMapper.selectList(any())).thenReturn(List.of(openException));
        when(dispatchTaskMapper.selectList(any())).thenReturn(List.of(manualTask));
        when(dispatchTaskMapper.selectOne(any())).thenReturn(manualTask);

        var queue = dispatchAdminQueryService.getInterventionQueue();

        assertEquals(1, queue.getManualPendingCount());
        assertEquals(1, queue.getOpenExceptionCount());
        assertEquals(1, queue.getManualPendingTasks().getFirst().getOpenExceptionCount());
        assertEquals("TSK-20", queue.getOpenExceptions().getFirst().getTaskNo());
    }

    @Test
    void queryTasksShouldUseDatabasePagination() {
        DispatchTaskEntity task = buildTask(30L, "TSK-30", DispatchTaskStatus.PENDING.name());
        when(dispatchTaskMapper.selectTaskPoolPage(any(), any(), any())).thenAnswer(fillPage(List.of(task), 1));
        when(exceptionRecordMapper.selectList(any())).thenReturn(List.of());
        when(orderQueryService.findDispatchOrders(List.of(130L)))
                .thenReturn(Map.of(130L, new DispatchOrder(1L, "P2", null)));

        DispatchTaskQueryRequest request = new DispatchTaskQueryRequest();
        request.setPoolStatus("PENDING");
        request.setPageNo(1);
        request.setPageSize(20);

        var result = dispatchAdminQueryService.queryTasks(request);

        assertEquals(1, result.getTotal());
        assertEquals(1, result.getRecords().size());
        assertEquals("TSK-30", result.getRecords().getFirst().getTaskNo());
        verify(dispatchTaskMapper).selectTaskPoolPage(any(), any(), any());
    }

    @Test
    void getSummaryWithParkIdShouldUseScopedTaskCounts() {
        when(dispatchTaskMapper.countStatusSummary(7L)).thenReturn(java.util.Map.of(
                "pending_count", 1L,
                "assigning_count", 2L,
                "manual_pending_count", 3L,
                "executing_count", 4L,
                "failed_count", 5L));

        var summary = dispatchAdminQueryService.getSummary(7L);

        assertEquals(1L, summary.getPendingCount());
        assertEquals(2L, summary.getAssigningCount());
        assertEquals(3L, summary.getManualPendingCount());
        assertEquals(4L, summary.getExecutingCount());
        assertEquals(5L, summary.getFailedCount());
        verify(dispatchTaskMapper, org.mockito.Mockito.times(1)).countStatusSummary(7L);
    }

    @SuppressWarnings("unchecked")
    private static Answer<Page<DispatchTaskEntity>> fillPage(List<DispatchTaskEntity> records, long total) {
        return invocation -> {
            Page<DispatchTaskEntity> page = invocation.getArgument(0);
            page.setRecords(records);
            page.setTotal(total);
            return page;
        };
    }

    private DispatchTaskEntity buildTask(Long taskId, String taskNo, String status) {
        DispatchTaskEntity task = new DispatchTaskEntity();
        task.setId(taskId);
        task.setTaskNo(taskNo);
        task.setOrderId(taskId + 100);
        task.setStatus(status);
        task.setDeleted(0);
        return task;
    }

    private DispatchExceptionRecordEntity buildOpenException(Long exceptionId, Long taskId, String type) {
        DispatchExceptionRecordEntity exception = new DispatchExceptionRecordEntity();
        exception.setId(exceptionId);
        exception.setTaskId(taskId);
        exception.setExceptionType(type);
        exception.setExceptionStatus("OPEN");
        exception.setExceptionMsg("No vehicle available");
        exception.setSeverity("WARN");
        exception.setOccurTime(LocalDateTime.now());
        return exception;
    }
}
