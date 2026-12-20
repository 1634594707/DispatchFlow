package com.fsd.admin.vo;

import lombok.Builder;
import lombok.Data;
import java.util.List;

@Data
@Builder
public class RoadRouteHealthResponse {

    private boolean amapDriving;
    private boolean localGraph;
    private long amapSuccessCount;
    private long fallbackCount;
    private int localGraphSegments;
    private String detail;

    /** 全部已注册路线 provider 的健康快照；旧契约字段保持原样不动。 */
    @Builder.Default
    private List<RouteProviderHealthVO> providers = List.of();
}
