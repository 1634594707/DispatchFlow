package com.fsd.order.dto;

import com.fsd.common.enums.OrderStatus;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Set;
import lombok.Data;

/** 派车、任务跟踪和仿真共用的订单快照。 */
@Data
public class OrderSnapshot {

    public static final Set<String> TERMINAL_STATUSES = Set.of(
            OrderStatus.COMPLETED.name(), OrderStatus.FAILED.name(), OrderStatus.CANCELLED.name());

    private Long id;
    private String orderNo;
    private Long parkId;
    private Long routeId;
    private Long pickupPointId;
    private Long dropoffPointId;
    private String priority;
    private BigDecimal weight;
    private String status;
    private Long dispatchTaskId;
    private LocalDateTime updatedAt;

    public boolean isTerminal() {
        return TERMINAL_STATUSES.contains(status);
    }
}
