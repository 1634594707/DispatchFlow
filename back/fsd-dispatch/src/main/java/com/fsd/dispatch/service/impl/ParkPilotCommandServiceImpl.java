package com.fsd.dispatch.service.impl;

import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.dto.DispatchTaskCreateRequest;
import com.fsd.dispatch.dto.ParkOrderCreateRequest;
import com.fsd.dispatch.service.DispatchTaskService;
import com.fsd.dispatch.entity.ParkEntity;
import com.fsd.dispatch.geo.OrderEndpointResolver;
import com.fsd.dispatch.service.DispatchRouteService;
import com.fsd.dispatch.service.ParkPilotCommandService;
import com.fsd.dispatch.service.DispatchPauseControlService;
import com.fsd.dispatch.service.ParkOrderIdempotencyService;
import com.fsd.dispatch.service.ParkOrderPrecheckService;
import com.fsd.dispatch.service.ParkOrderPrecheckService.PrecheckCommand;
import com.fsd.dispatch.service.ParkOrderPrecheckService.PrecheckResult;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.vo.DispatchTaskAssignResponse;
import com.fsd.dispatch.vo.DispatchTaskCreateResponse;
import com.fsd.dispatch.vo.ParkOrderCreateResponse;
import com.fsd.order.dto.OrderCreateRequest;
import com.fsd.order.service.OrderService;
import com.fsd.order.vo.OrderCreateResponse;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ParkPilotCommandServiceImpl implements ParkPilotCommandService {

    private static final Logger log = LoggerFactory.getLogger(ParkPilotCommandServiceImpl.class);

    private static final DateTimeFormatter EXTERNAL_ORDER_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final OrderService orderService;
    private final DispatchTaskService dispatchTaskService;
    private final ParkStationService parkStationService;
    private final DispatchPauseControlService dispatchPauseControlService;
    private final DispatchRouteService dispatchRouteService;
    private final ParkOrderIdempotencyService parkOrderIdempotencyService;
    private final com.fsd.dispatch.geo.OrderEndpointResolver orderEndpointResolver;
    /** P1-04：受理（订单+任务）先独立提交，派车在事务外执行，派车故障不得回滚已受理订单。 */
    private final TransactionTemplate transactionTemplate;

    public ParkPilotCommandServiceImpl(OrderService orderService,
                                       DispatchTaskService dispatchTaskService,
                                       ParkStationService parkStationService,
                                       DispatchPauseControlService dispatchPauseControlService,
                                       DispatchRouteService dispatchRouteService,
                                       ParkOrderIdempotencyService parkOrderIdempotencyService,
                                       com.fsd.dispatch.geo.OrderEndpointResolver orderEndpointResolver,
                                       TransactionTemplate transactionTemplate) {
        this.orderService = orderService;
        this.dispatchTaskService = dispatchTaskService;
        this.parkStationService = parkStationService;
        this.dispatchPauseControlService = dispatchPauseControlService;
        this.dispatchRouteService = dispatchRouteService;
        this.parkOrderIdempotencyService = parkOrderIdempotencyService;
        this.orderEndpointResolver = orderEndpointResolver;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * P1-03：提交时复核预检结果。setter 注入而非构造器参数 —— 这个类被大量测试手工 new 出来，
     * 未注入时就是"没有预检可复核"，与旧行为一致。
     */
    private ParkOrderPrecheckService precheckService;

    @Autowired(required = false)
    public void setPrecheckService(ParkOrderPrecheckService precheckService) {
        this.precheckService = precheckService;
    }

    private static boolean hasGeo(java.math.BigDecimal lng, java.math.BigDecimal lat) {
        return lng != null && lat != null;
    }

    /**
     * P1-04：受理与派车拆成两个事务边界。
     *
     * <p>订单与调度任务是"受理结果"，先在自己的事务里提交并写幂等快照；自动派车在事务外执行。
     * 派车阶段抛出的运行时异常（依赖超时、事件/命令侧故障）只让本次响应变成"待派车"，
     * 不会再回滚已经满足受理条件的订单 —— 这也是"派车故障可从待派或人工处置入口恢复"的前提。</p>
     */
    @Override
    public ParkOrderCreateResponse createParkOrder(ParkOrderCreateRequest request) {
        long startedNanos = System.nanoTime();
        AcceptedOrder accepted = transactionTemplate.execute(status -> acceptOrder(request));
        long acceptedNanos = System.nanoTime();
        if (accepted == null) {
            throw new IllegalStateException("Order acceptance transaction returned no result");
        }
        if (accepted.replayed() != null) {
            return accepted.replayed();
        }

        DispatchTaskAssignResponse assignResponse;
        try {
            assignResponse = dispatchTaskService.autoAssignTask(accepted.taskId());
        } catch (RuntimeException ex) {
            // 订单已提交：保留任务（PENDING/ASSIGNING），由工作台待派或人工处置入口恢复。
            log.error("订单已受理但自动派车异常，保留待派任务 orderId={} taskId={}",
                    accepted.orderId(), accepted.taskId(), ex);
            assignResponse = null;
        }
        // P1-04：受理与派车分开计时，便于对照派车依赖异常时的两段耗时。
        log.info("订单受理/派车耗时 orderId={} taskId={} acceptanceMs={} dispatchMs={} dispatchStatus={}",
                accepted.orderId(), accepted.taskId(),
                (acceptedNanos - startedNanos) / 1_000_000,
                (System.nanoTime() - acceptedNanos) / 1_000_000,
                assignResponse == null ? "EXCEPTION" : assignResponse.getStatus());

        ParkOrderCreateResponse response = ParkOrderCreateResponse.builder()
                .orderId(accepted.orderId())
                .orderNo(accepted.orderNo())
                .orderStatus(accepted.orderStatus())
                .taskId(accepted.taskId())
                .taskNo(accepted.taskNo())
                .taskStatus(assignResponse == null ? accepted.taskStatus() : assignResponse.getStatus())
                .vehicleId(assignResponse == null ? null : assignResponse.getVehicleId())
                .message(assignResponse == null
                        ? "订单已受理，自动派车暂未完成，请在工作台待派任务中重试"
                        : assignResponse.getMessage())
                .replayed(false)
                .build();
        try {
            transactionTemplate.executeWithoutResult(status ->
                    parkOrderIdempotencyService.completeReservation(request, response));
        } catch (RuntimeException ex) {
            // 派车结果只是幂等快照的补充；写失败不能把已完成的受理/派车反过来报成失败。
            log.warn("更新订单幂等快照失败 orderId={} taskId={} —— {}",
                    accepted.orderId(), accepted.taskId(), ex.getMessage());
        }
        return response;
    }

    /** 受理事务：校验、建单、建任务并写入"已受理"幂等快照。 */
    private AcceptedOrder acceptOrder(ParkOrderCreateRequest request) {
        ParkEntity park = request.getParkId() == null
                ? parkStationService.requireDefaultPark()
                : parkStationService.requirePark(request.getParkId());

        // 幂等占位：重复提交直接重放原订单结果，不再创建新资源（路线图 3.3）。
        ParkOrderCreateResponse replayed = parkOrderIdempotencyService.tryReserve(request, park.getId());
        if (replayed != null) {
            return AcceptedOrder.replayOnly(replayed);
        }

        if (dispatchPauseControlService.isDispatchPaused(park.getId())) {
            throw new BusinessException("DISPATCH_PAUSED", "当前园区已暂停新派单，暂不接受移动下单");
        }
        if (request.getPickupStationId() == null && !hasGeo(request.getPickupLng(), request.getPickupLat())) {
            throw new BusinessException("ORDER_ENDPOINT_MISSING", "取货端要给 pickupStationId 或 GCJ-02 坐标");
        }
        if (request.getDropoffStationId() == null && !hasGeo(request.getDropoffLng(), request.getDropoffLat())) {
            throw new BusinessException("ORDER_ENDPOINT_MISSING", "送货端要给 dropoffStationId 或 GCJ-02 坐标");
        }
        if (request.getPickupStationId() != null) {
            parkStationService.assertStationInPark(request.getPickupStationId(), park.getId());
            parkStationService.assertStationWithinServiceArea(request.getPickupStationId(), park.getId());
        }
        if (request.getDropoffStationId() != null) {
            parkStationService.assertStationInPark(request.getDropoffStationId(), park.getId());
            parkStationService.assertStationWithinServiceArea(request.getDropoffStationId(), park.getId());
        }
        if (request.getPickupStationId() != null && request.getDropoffStationId() != null) {
            parkStationService.assertStationsBelongToSamePark(request.getPickupStationId(), request.getDropoffStationId());
            if (Objects.equals(request.getPickupStationId(), request.getDropoffStationId())) {
                throw new BusinessException("PARK_ORDER_STATION_INVALID", "Pickup and dropoff station cannot be the same");
            }
        }

        // 受理判据（范围内 / 吸附得到 / 两端连得通）全部在这里跑完才落库，
        // 否则会出现"接单成功但永远派不出去"的死单。坐标端会被登记成一条可派单点。
        OrderEndpointResolver.Accepted accepted = orderEndpointResolver.resolveForAcceptance(
                park.getId(),
                request.getPickupStationId(), request.getPickupLng(), request.getPickupLat(),
                request.getDropoffStationId(), request.getDropoffLng(), request.getDropoffLat());
        Long pickupStationId = accepted == null ? request.getPickupStationId() : accepted.pickupStationId();
        Long dropoffStationId = accepted == null ? request.getDropoffStationId() : accepted.dropoffStationId();

        // P1-03：提交前用同一套判据再跑一次只读预检，复核地图版本与两端交接点。
        // 客户端没带预检结果时不改变旧行为；带了就必须一致，否则要求用户重新确认。
        if (precheckService != null) {
            PrecheckResult fresh = precheckService.precheck(new PrecheckCommand(
                    park.getId(), request.getPickupStationId(), request.getPickupLng(), request.getPickupLat(),
                    request.getDropoffStationId(), request.getDropoffLng(), request.getDropoffLat()));
            if (!fresh.accepted()) {
                throw new BusinessException(fresh.reasonCode(), fresh.reasonMessage());
            }
            precheckService.verifySubmission(park.getId(),
                    fresh.pickupDoor(), fresh.dropoffDoor(), fresh.mapVersion(),
                    request.getPrecheckPickupDoor(), request.getPrecheckDropoffDoor(),
                    request.getPrecheckMapVersion());
        }

        OrderCreateRequest orderRequest = new OrderCreateRequest();
        orderRequest.setExternalOrderNo(resolveExternalOrderNo(request.getExternalOrderNo()));
        orderRequest.setSourceType("PARK");
        orderRequest.setBizType("DELIVERY");
        orderRequest.setParkId(park.getId());
        orderRequest.setClientId(request.getClientId());
        Long routeId = request.getRouteId();
        if (routeId == null && pickupStationId != null && dropoffStationId != null) {
            routeId = dispatchRouteService.matchRouteByStations(park.getId(), pickupStationId, dropoffStationId)
                    .map(route -> route.getId())
                    .orElse(null);
        }
        orderRequest.setRouteId(routeId);
        orderRequest.setPickupPointId(pickupStationId);
        orderRequest.setDropoffPointId(dropoffStationId);
        orderRequest.setPickupLng(request.getPickupLng());
        orderRequest.setPickupLat(request.getPickupLat());
        orderRequest.setDropoffLng(request.getDropoffLng());
        orderRequest.setDropoffLat(request.getDropoffLat());
        orderRequest.setPriority(request.getPriority() == null || request.getPriority().isBlank() ? "P2" : request.getPriority());
        orderRequest.setWeight(request.getWeight());
        orderRequest.setRemark(request.getRemark());

        OrderCreateResponse orderResponse = orderService.createOrder(orderRequest,
                accepted == null ? null : accepted.auditResolution());

        DispatchTaskCreateRequest taskRequest = new DispatchTaskCreateRequest();
        taskRequest.setOrderId(orderResponse.getOrderId());
        taskRequest.setDispatchType("AUTO");
        taskRequest.setRemark(request.getRemark());
        DispatchTaskCreateResponse taskResponse = dispatchTaskService.createTask(taskRequest);

        // 先落"已受理"快照：即使进程在派车前退出，重复提交也能按原键拿回这张订单与任务。
        ParkOrderCreateResponse acceptedResponse = ParkOrderCreateResponse.builder()
                .orderId(orderResponse.getOrderId())
                .orderNo(orderResponse.getOrderNo())
                .orderStatus(orderResponse.getStatus())
                .taskId(taskResponse.getTaskId())
                .taskNo(taskResponse.getTaskNo())
                .taskStatus(taskResponse.getStatus())
                .vehicleId(null)
                .message("订单已受理，等待自动派车")
                .replayed(false)
                .build();
        parkOrderIdempotencyService.completeReservation(request, acceptedResponse);
        return new AcceptedOrder(null,
                orderResponse.getOrderId(), orderResponse.getOrderNo(), orderResponse.getStatus(),
                taskResponse.getTaskId(), taskResponse.getTaskNo(), taskResponse.getStatus(),
                acceptedResponse.getMessage());
    }

    private record AcceptedOrder(ParkOrderCreateResponse replayed,
                                 Long orderId,
                                 String orderNo,
                                 String orderStatus,
                                 Long taskId,
                                 String taskNo,
                                 String taskStatus,
                                 String message) {
        static AcceptedOrder replayOnly(ParkOrderCreateResponse response) {
            return new AcceptedOrder(response, null, null, null, null, null, null, null);
        }
    }

    private String resolveExternalOrderNo(String externalOrderNo) {
        if (externalOrderNo != null && !externalOrderNo.isBlank()) {
            return externalOrderNo;
        }
        return "PARK-" + LocalDateTime.now().format(EXTERNAL_ORDER_FORMATTER)
                + ThreadLocalRandom.current().nextInt(1000, 9999);
    }
}
