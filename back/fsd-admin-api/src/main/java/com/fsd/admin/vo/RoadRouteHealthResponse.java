package com.fsd.admin.vo;

import lombok.Builder;
import lombok.Data;
import java.util.List;

@Data
@Builder
public class RoadRouteHealthResponse {

    private boolean localGraph;
    private long fallbackCount;
    private int localGraphSegments;
    private String detail;

    /** 全部已注册路线 provider 的健康快照；用于运行诊断。 */
    @Builder.Default
    private List<RouteProviderHealthVO> providers = List.of();
}
