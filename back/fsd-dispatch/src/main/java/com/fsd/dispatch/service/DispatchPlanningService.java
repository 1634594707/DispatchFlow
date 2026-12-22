package com.fsd.dispatch.service;

import com.fsd.dispatch.config.DispatchPolicyProperties;
import com.fsd.dispatch.dispatch.DispatchBatchAssignService;
import com.fsd.dispatch.dispatch.DispatchVehicleAssignService;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.dispatch.vo.DispatchTaskListItemResponse;
import com.fsd.order.entity.OrderEntity;
import com.fsd.order.service.OrderStateService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Application boundary for planning operations. Actual assignment stays in DispatchTaskService. */
@Service
public class DispatchPlanningService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(DispatchPlanningService.class);
    private final DispatchTaskMapper dispatchTaskMapper;
    private final OrderStateService orderStateService;
    private final DispatchBatchAssignService batchAssignService;
    private final DispatchPolicyProperties policyProperties;
    private final DispatchVehicleAssignService vehicleAssignService;

    public DispatchPlanningService(DispatchTaskMapper dispatchTaskMapper, OrderStateService orderStateService,
                                   DispatchBatchAssignService batchAssignService, DispatchPolicyProperties policyProperties,
                                   DispatchVehicleAssignService vehicleAssignService) {
        this.dispatchTaskMapper = dispatchTaskMapper;
        this.orderStateService = orderStateService;
        this.batchAssignService = batchAssignService;
        this.policyProperties = policyProperties;
        this.vehicleAssignService = vehicleAssignService;
    }

    public DispatchTaskListItemResponse findTask(Long taskId) {
        if (taskId == null) {
            return null;
        }
        DispatchTaskEntity task = dispatchTaskMapper.selectById(taskId);
        if (task == null || Integer.valueOf(1).equals(task.getDeleted())) {
            return null;
        }
        return DispatchTaskListItemResponse.builder()
                .taskId(task.getId()).taskNo(task.getTaskNo()).orderId(task.getOrderId())
                .vehicleId(task.getVehicleId()).status(task.getStatus()).build();
    }

    /** Candidate scoring performs no route reservations or assignment writes. Missing orders are skipped. */
    public OrderPreview previewOrder(Long orderId) {
        OrderEntity order;
        try {
            order = orderStateService.getOrder(orderId);
        } catch (com.fsd.common.exception.BusinessException ex) {
            if ("ORDER_NOT_FOUND".equals(ex.getCode())) {
                return null;
            }
            throw ex;
        }
        if (order == null || Integer.valueOf(1).equals(order.getDeleted())) {
            return null;
        }
        var candidates = vehicleAssignService.rankCandidatesForBatch(order);
        return candidates.isEmpty() ? new OrderPreview(false, 0D)
                : new OrderPreview(true, candidates.get(0).totalScore());
    }

    public record OrderPreview(boolean success, double totalScore) {}

    /**
     * 矩阵给出的提交顺序：撮合配上的单按分数升序排在前面，未配上的保持原序跟在后面。
     *
     * <p>撮合本身失败（订单已被派走、矩阵为空、求解异常）绝不允许把"批量自动派车"这个按钮打死，
     * 所以这里任何异常都退成原顺序并留一条 WARN。
     */
    public List<Long> orderForMatching(List<Long> taskIds) {
        if (!policyProperties.isBatchEnabled() || taskIds == null || taskIds.size() < 2) {
            return taskIds;
        }
        try {
            Map<Long, Long> orderIdByTaskId = new LinkedHashMap<>();
            List<OrderEntity> pool = new ArrayList<>();
            for (Long taskId : taskIds) {
                DispatchTaskEntity task = dispatchTaskMapper.selectById(taskId);
                if (task == null || task.getOrderId() == null) {
                    continue;
                }
                OrderEntity order = orderStateService.getOrder(task.getOrderId());
                if (order == null) {
                    continue;
                }
                orderIdByTaskId.put(order.getId(), taskId);
                pool.add(order);
            }
            if (pool.size() < 2) {
                return taskIds;
            }
            DispatchBatchAssignService.BatchAssignOutcome outcome = batchAssignService.assignOrders(pool);
            List<Long> ordered = new ArrayList<>(taskIds.size());
            outcome.planInOrder().keySet().forEach(orderId -> {
                Long taskId = orderIdByTaskId.get(orderId);
                if (taskId != null) {
                    ordered.add(taskId);
                }
            });
            taskIds.stream().filter(taskId -> !ordered.contains(taskId)).forEach(ordered::add);
            log.info("batch matching applied: algorithm={} matched={}/{} greedy={}/{} savings={}",
                    outcome.algorithm(), outcome.matched(), outcome.orders(),
                    outcome.greedyMatched(), outcome.orders(), outcome.savings());
            return ordered;
        } catch (RuntimeException ex) {
            log.warn("batch matching skipped, keeping submission order: {}", ex.toString());
            return taskIds;
        }
    }

}
