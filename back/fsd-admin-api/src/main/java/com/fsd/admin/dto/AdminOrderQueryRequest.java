package com.fsd.admin.dto;

import lombok.Data;

@Data
public class AdminOrderQueryRequest {

    private String orderNo;

    private String externalOrderNo;

    private String status;

    private String priority;

    private Long parkId;

    /** 按创建日期筛选（yyyy-MM-dd），用于趋势图钻取与筛选导出同口径。 */
    private String date;

    private Integer pageNo = 1;

    private Integer pageSize = 20;
}
