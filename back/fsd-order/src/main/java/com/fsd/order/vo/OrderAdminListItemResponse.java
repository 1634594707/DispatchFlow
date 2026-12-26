package com.fsd.order.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class OrderAdminListItemResponse {

    private Long orderId;

    private BigDecimal weight;

    private String orderNo;

    private String externalOrderNo;

    private String status;

    private String priority;

    private Long dispatchTaskId;

    private Long parkId;

    private Long pickupPointId;

    private Long dropoffPointId;

    private String pickupNodeCode;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
