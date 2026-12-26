package com.fsd.dispatch.vo;

import java.util.List;
import java.util.Map;
import lombok.Builder;
import lombok.Data;

/**
 * 移动端「我的订单」分页返回包：服务端先按状态/关键词/日期/园区筛选再分页，
 * 并附带各状态档的完整数量，让标签、页尾与导出行数保持同一口径。
 */
@Data
@Builder
public class ParkOrderHistoryResponse {

    private long total;
    private long pageNo;
    private long pageSize;
    private List<ParkOrderSnapshotResponse> records;
    private Map<String, Long> counts;
}
