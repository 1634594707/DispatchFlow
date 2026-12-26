package com.fsd.dispatch.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fsd.common.enums.DispatchAssignFailReason;
import com.fsd.common.enums.DispatchTaskStatus;
import com.fsd.dispatch.dispatch.DispatchAssignResult;
import com.fsd.dispatch.dispatch.DispatchVehicleAssignService;
import com.fsd.dispatch.dto.DispatchTaskCreateRequest;
import com.fsd.dispatch.dto.DispatchTaskManualAssignRequest;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.event.DispatchEventPublisher;
import com.fsd.dispatch.infra.DispatchLockService;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.dispatch.service.DispatchExceptionService;
import com.fsd.dispatch.service.DispatchTaskOperateLogService;
import com.fsd.dispatch.service.DispatchTaskStateService;
import com.fsd.dispatch.service.DispatchPauseControlService;
import com.fsd.dispatch.service.ParkingFacilityService;
import com.fsd.dispatch.service.VehicleCommandService;
import com.fsd.dispatch.vo.DispatchTaskAssignResponse;
import com.fsd.dispatch.vo.DispatchTaskCreateResponse;
import com.fsd.order.dto.OrderSnapshot;
import com.fsd.order.service.OrderQueryService;
import com.fsd.order.service.OrderStateService;
import com.fsd.vehicle.dto.FleetVehicle;
import com.fsd.vehicle.service.VehicleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DispatchTaskServiceImplTest {

    @Mock
    private DispatchTaskMapper dispatchTaskMapper;
    @Mock
    private DispatchTaskStateService dispatchTaskStateService;
    @Mock
    private DispatchTaskOperateLogService operateLogService;
    @Mock
    private DispatchExceptionService dispatchExceptionService;
    @Mock
    private OrderQueryService orderQueryService;
    @Mock
    private OrderStateService orderStateService;
    @Mock
    private VehicleService vehicleService;
    @Mock
    private DispatchVehicleAssignService dispatchVehicleAssignService;
    @Mock
    private ParkingFacilityService parkingFacilityService;
    @Mock
    private DispatchLockService dispatchLockService;
    @Mock
    private DispatchEventPublisher eventPublisher;
    @Mock
    private VehicleCommandService vehicleCommandService;
    @Mock
    private DispatchPauseControlService dispatchPauseControlService;

    private DispatchTaskServiceImpl dispatchTaskService;

    @BeforeEach
    void setUp() {
        dispatchTaskService = new DispatchTaskServiceImpl(
                dispatchTaskMapper,
                dispatchTaskStateService,
                operateLogService,
                dispatchExceptionService,
                orderQueryService,
                orderStateService,
                vehicleService,
                dispatchVehicleAssignService,
                parkingFacilityService,
                dispatchLockService,
                eventPublisher,
                vehicleCommandService,
                dispatchPauseControlService);
    }

    @Test
    void createTaskShouldPersistPendingTask() {
        DispatchTaskCreateRequest request = new DispatchTaskCreateRequest();
        request.setOrderId(1001L);
        request.setDispatchType("AUTO");
        request.setRemark("new task");

        OrderSnapshot orderSnapshot = new OrderSnapshot();
        orderSnapshot.setId(1001L);
        orderSnapshot.setStatus("WAITING_DISPATCH");
        when(orderQueryService.getOrder(1001L)).thenReturn(orderSnapshot);
        doNothing().when(dispatchTaskStateService).assertCanCreateTask(1001L);
        when(dispatchTaskMapper.insert(any(DispatchTaskEntity.class))).thenAnswer(invocation -> {
            DispatchTaskEntity entity = invocation.getArgument(0);
            entity.setId(2001L);
            return 1;
        });

        DispatchTaskCreateResponse response = dispatchTaskService.createTask(request);

        assertEquals(2001L, response.getTaskId());
        assertEquals(DispatchTaskStatus.PENDING.name(), response.getStatus());
        verify(operateLogService).record(eq(2001L), eq("CREATE_TASK"), eq(null),
                eq(DispatchTaskStatus.PENDING.name()), eq("SYSTEM"), eq("system"), eq("system"), eq("new task"));
    }

    /**
     * 回归闸门（压测实测）：两台并发订单抢同一台车时，自动派单**不能**走会抛异常的那条 occupyVehicle ——
     * 异常一跨过 @Transactional 边界就把下单事务标成 rollback-only，客户端拿到 500、订单连带回滚。
     * 抢不到车只能是"转人工"这一条正常出口。
     */
    @Test
    void autoAssignMustNotThrowWhenVehicleIsTakenBySomeoneElse() {
        DispatchTaskEntity taskEntity = new DispatchTaskEntity();
        taskEntity.setId(3002L);
        taskEntity.setTaskNo("TSK-3002");
        taskEntity.setOrderId(1002L);
        taskEntity.setStatus(DispatchTaskStatus.PENDING.name());

        OrderSnapshot orderSnapshot = new OrderSnapshot();
        orderSnapshot.setId(1002L);

        FleetVehicle fleetVehicle = new FleetVehicle();
        fleetVehicle.setId(9002L);
        fleetVehicle.setVehicleCode("PARK-02");
        fleetVehicle.setBatteryLevel(75);

        when(dispatchTaskStateService.getTask(3002L)).thenReturn(taskEntity);
        doNothing().when(dispatchTaskStateService).assertCanAutoAssign(taskEntity);
        when(orderQueryService.getOrder(1002L)).thenReturn(orderSnapshot);
        when(dispatchVehicleAssignService.selectBestVehicleForTask(orderSnapshot, taskEntity.getId()))
                .thenReturn(DispatchAssignResult.success(fleetVehicle, "scored", 120.0, 100.0, 3.0, 75.0));
        when(dispatchLockService.acquireTaskLock(3002L)).thenReturn("lock-2");
        when(vehicleService.tryOccupyVehicle(9002L, 3002L, 1002L)).thenReturn(false);

        DispatchTaskAssignResponse response = dispatchTaskService.autoAssignTask(3002L);

        assertEquals(DispatchTaskStatus.MANUAL_PENDING.name(), response.getStatus());
        assertEquals("CONFLICT", response.getFailReasonCode());
        verify(vehicleService).tryOccupyVehicle(9002L, 3002L, 1002L);
        // 会抛异常的那条只许留给"人工指定车辆"的调用方：那里失败本来就该让整个请求回滚。
        verify(vehicleService, never()).occupyVehicle(any(), any(), any());
    }

    @Test
    void autoAssignShouldAssignScoredVehicle() {
        DispatchTaskEntity taskEntity = new DispatchTaskEntity();
        taskEntity.setId(3001L);
        taskEntity.setOrderId(1001L);
        taskEntity.setStatus(DispatchTaskStatus.PENDING.name());

        OrderSnapshot orderSnapshot = new OrderSnapshot();
        orderSnapshot.setId(1001L);
        orderSnapshot.setPickupPointId(501L);

        FleetVehicle fleetVehicle = new FleetVehicle();
        fleetVehicle.setId(9001L);
        fleetVehicle.setVehicleCode("PARK-01");
        fleetVehicle.setBatteryLevel(80);

        when(dispatchTaskStateService.getTask(3001L)).thenReturn(taskEntity);
        doNothing().when(dispatchTaskStateService).assertCanAutoAssign(taskEntity);
        when(orderQueryService.getOrder(1001L)).thenReturn(orderSnapshot);
        when(dispatchVehicleAssignService.selectBestVehicleForTask(orderSnapshot, taskEntity.getId()))
                .thenReturn(DispatchAssignResult.success(fleetVehicle, "scored", 120.0, 100.0, 3.0, 80.0));
        when(dispatchLockService.acquireTaskLock(3001L)).thenReturn("lock-1");
        when(vehicleService.tryOccupyVehicle(9001L, 3001L, 1001L)).thenReturn(true);

        DispatchTaskAssignResponse response = dispatchTaskService.autoAssignTask(3001L);

        assertEquals(DispatchTaskStatus.ASSIGNED.name(), response.getStatus());
        assertEquals(9001L, response.getVehicleId());
        assertEquals("PARK-01", response.getSelectedVehicleCode());
        verify(vehicleService).tryOccupyVehicle(9001L, 3001L, 1001L);
        verify(parkingFacilityService).releaseByVehicle(9001L);
        verify(dispatchExceptionService, never()).recordException(any(), any(), any(), any(), any());
    }

    @Test
    void autoAssignShouldMoveToManualPendingWhenNoVehicleExists() {
        DispatchTaskEntity taskEntity = new DispatchTaskEntity();
        taskEntity.setId(3002L);
        taskEntity.setOrderId(1002L);
        taskEntity.setStatus(DispatchTaskStatus.PENDING.name());
        taskEntity.setRetryCount(0);

        OrderSnapshot orderSnapshot = new OrderSnapshot();
        orderSnapshot.setId(1002L);

        when(dispatchTaskStateService.getTask(3002L)).thenReturn(taskEntity);
        doNothing().when(dispatchTaskStateService).assertCanAutoAssign(taskEntity);
        when(orderQueryService.getOrder(1002L)).thenReturn(orderSnapshot);
        when(dispatchVehicleAssignService.selectBestVehicleForTask(orderSnapshot, taskEntity.getId()))
                .thenReturn(DispatchAssignResult.failure(DispatchAssignFailReason.NO_VEHICLE, "no vehicle"));
        when(dispatchLockService.acquireTaskLock(3002L)).thenReturn("lock-2");

        DispatchTaskAssignResponse response = dispatchTaskService.autoAssignTask(3002L);

        assertEquals(DispatchTaskStatus.MANUAL_PENDING.name(), response.getStatus());
        assertNull(response.getVehicleId());
        verify(dispatchExceptionService).recordException(3002L, 1002L, null,
                "NO_VEHICLE", "no vehicle", "WARN");
    }

    @Test
    void autoAssignShouldMoveToManualPendingWhenUnreachable() {
        DispatchTaskEntity taskEntity = new DispatchTaskEntity();
        taskEntity.setId(3004L);
        taskEntity.setOrderId(1004L);
        taskEntity.setStatus(DispatchTaskStatus.PENDING.name());

        OrderSnapshot orderSnapshot = new OrderSnapshot();
        orderSnapshot.setId(1004L);

        when(dispatchTaskStateService.getTask(3004L)).thenReturn(taskEntity);
        doNothing().when(dispatchTaskStateService).assertCanAutoAssign(taskEntity);
        when(orderQueryService.getOrder(1004L)).thenReturn(orderSnapshot);
        when(dispatchVehicleAssignService.selectBestVehicleForTask(orderSnapshot, taskEntity.getId()))
                .thenReturn(DispatchAssignResult.failure(DispatchAssignFailReason.UNREACHABLE, "unreachable"));
        when(dispatchLockService.acquireTaskLock(3004L)).thenReturn("lock-4");

        DispatchTaskAssignResponse response = dispatchTaskService.autoAssignTask(3004L);

        assertEquals(DispatchTaskStatus.MANUAL_PENDING.name(), response.getStatus());
        verify(dispatchExceptionService).recordException(3004L, 1004L, null,
                "UNREACHABLE", "unreachable", "WARN");
    }

    @Test
    void manualAssignShouldBindSpecifiedVehicle() {
        DispatchTaskEntity taskEntity = new DispatchTaskEntity();
        taskEntity.setId(3003L);
        taskEntity.setOrderId(1003L);
        taskEntity.setStatus(DispatchTaskStatus.MANUAL_PENDING.name());

        DispatchTaskManualAssignRequest request = new DispatchTaskManualAssignRequest();
        request.setVehicleId(9002L);
        request.setOperatorId("u1");
        request.setOperatorName("dispatcher");

        when(dispatchTaskStateService.getTask(3003L)).thenReturn(taskEntity);
        doNothing().when(dispatchTaskStateService).assertCanManualAssign(taskEntity);
        when(dispatchLockService.acquireTaskLock(3003L)).thenReturn("lock-3");

        DispatchTaskAssignResponse response = dispatchTaskService.manualAssignTask(3003L, request);

        assertEquals(DispatchTaskStatus.ASSIGNED.name(), response.getStatus());
        assertEquals(9002L, response.getVehicleId());
        verify(parkingFacilityService).releaseByVehicle(9002L);
    }
}
