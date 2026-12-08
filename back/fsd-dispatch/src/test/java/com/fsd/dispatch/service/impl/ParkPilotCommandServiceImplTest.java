package com.fsd.dispatch.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fsd.dispatch.dto.ParkOrderCreateRequest;
import com.fsd.dispatch.entity.ParkEntity;
import com.fsd.dispatch.geo.OrderEndpointResolver;
import com.fsd.dispatch.service.DispatchPauseControlService;
import com.fsd.dispatch.service.DispatchRouteService;
import com.fsd.dispatch.service.DispatchTaskService;
import com.fsd.dispatch.service.ParkOrderIdempotencyService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.vo.DispatchTaskCreateResponse;
import com.fsd.dispatch.vo.ParkOrderCreateResponse;
import com.fsd.order.dto.OrderCreateRequest;
import com.fsd.order.service.OrderService;
import com.fsd.order.vo.OrderCreateResponse;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * P1-04：受理与派车必须分属两个事务边界。
 *
 * <p>派车阶段抛运行时异常时，订单与任务已经提交（幂等快照也写了"已受理"），API 仍返回可恢复的
 * 待派结果，而不是 500 + 整单回滚。</p>
 */
class ParkPilotCommandServiceImplTest {

    private OrderService orderService;
    private DispatchTaskService dispatchTaskService;
    private ParkStationService parkStationService;
    private DispatchPauseControlService pauseControlService;
    private DispatchRouteService routeService;
    private ParkOrderIdempotencyService idempotencyService;
    private ParkPilotCommandServiceImpl service;

    @BeforeEach
    void setUp() {
        orderService = mock(OrderService.class);
        dispatchTaskService = mock(DispatchTaskService.class);
        parkStationService = mock(ParkStationService.class);
        pauseControlService = mock(DispatchPauseControlService.class);
        routeService = mock(DispatchRouteService.class);
        idempotencyService = mock(ParkOrderIdempotencyService.class);
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new ParkPilotCommandServiceImpl(
                orderService,
                dispatchTaskService,
                parkStationService,
                pauseControlService,
                routeService,
                idempotencyService,
                mock(OrderEndpointResolver.class),
                new TransactionTemplate(txManager));
    }

    private ParkOrderCreateRequest request() {
        ParkOrderCreateRequest request = new ParkOrderCreateRequest();
        request.setIdempotencyKey("order-key-0001");
        request.setParkId(1L);
        request.setPickupStationId(504L);
        request.setDropoffStationId(506L);
        return request;
    }

    @Test
    void dispatchFailureAfterAcceptanceShouldKeepOrderAndReturnPendingTask() {
        ParkEntity park = new ParkEntity();
        park.setId(1L);
        when(parkStationService.requirePark(1L)).thenReturn(park);
        when(pauseControlService.isDispatchPaused(1L)).thenReturn(false);
        when(routeService.matchRouteByStations(1L, 504L, 506L)).thenReturn(Optional.empty());
        when(orderService.createOrder(any(OrderCreateRequest.class), any())).thenReturn(
                OrderCreateResponse.builder().orderId(7001L).orderNo("MO-7001").status("WAITING_DISPATCH").build());
        when(dispatchTaskService.createTask(any())).thenReturn(
                DispatchTaskCreateResponse.builder().taskId(8001L).taskNo("TK-8001").status("PENDING").build());
        // 派车阶段的基础设施故障：事务外抛出，不应回滚受理结果
        when(dispatchTaskService.autoAssignTask(8001L)).thenThrow(new RuntimeException("mq unavailable"));

        ParkOrderCreateResponse response = service.createParkOrder(request());

        assertEquals(7001L, response.getOrderId());
        assertEquals(8001L, response.getTaskId());
        assertEquals("PENDING", response.getTaskStatus());
        assertNull(response.getVehicleId());
        assertTrue(response.getMessage().contains("自动派车暂未完成"));

        // 受理快照先写、派车调用在后：两者不能处在同一个回滚单元里
        InOrder order = inOrder(idempotencyService, dispatchTaskService);
        order.verify(idempotencyService).completeReservation(any(), any());
        order.verify(dispatchTaskService).autoAssignTask(8001L);
        // 派车结果（这里是"未完成"）再补写一次快照
        verify(idempotencyService, times(2)).completeReservation(any(), any());
    }

    @Test
    void replayedSubmissionShouldNotCreateOrderAgain() {
        ParkOrderCreateResponse replay = ParkOrderCreateResponse.builder()
                .orderId(7001L).orderNo("MO-7001").taskId(8001L).replayed(true).build();
        when(idempotencyService.tryReserve(any(), anyLong())).thenReturn(replay);
        ParkEntity park = new ParkEntity();
        park.setId(1L);
        when(parkStationService.requirePark(1L)).thenReturn(park);

        ParkOrderCreateResponse response = service.createParkOrder(request());

        assertTrue(response.getReplayed());
        assertEquals(7001L, response.getOrderId());
        verify(orderService, never()).createOrder(any(), any());
        verify(dispatchTaskService, never()).createTask(any());

        ArgumentCaptor<ParkOrderCreateRequest> captor = ArgumentCaptor.forClass(ParkOrderCreateRequest.class);
        verify(idempotencyService).tryReserve(captor.capture(), anyLong());
        assertEquals("order-key-0001", captor.getValue().getIdempotencyKey());
    }
}
