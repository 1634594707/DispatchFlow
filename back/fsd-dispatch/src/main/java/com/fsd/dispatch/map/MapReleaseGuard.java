package com.fsd.dispatch.map;

import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.config.ParkPilotProperties;
import com.fsd.dispatch.service.MapReleaseService;
import com.fsd.dispatch.service.MapReleaseService.MapReleaseState;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 受理前的"地图发布"闸门（P1-01）：园区没有生效的发布版本时暂停该园区受理，并给出原因。
 *
 * <p><b>为什么默认关闭</b>：现网库里还没有任何发布记录。若一上来就强制，等于把全部园区
 * 一起停掉 —— 这不是"保护"，是事故。开关 {@code fsd.park.map-release.enforce} 让运营
 * 先发布首版、确认工作台能看到版本号，再打开；打开后仍可随时关掉回滚。
 *
 * <p><b>为什么闸门放在受理而不是派车</b>：受理是唯一能"不产生订单"的环节。放到派车，
 * 用户已经填完地址点了确认，才告诉他"地图没发布"，那是把系统问题转成用户投诉。
 */
@Slf4j
@Component
public class MapReleaseGuard {

    private final MapReleaseService mapReleaseService;
    private final ParkPilotProperties properties;

    public MapReleaseGuard(MapReleaseService mapReleaseService, ParkPilotProperties properties) {
        this.mapReleaseService = mapReleaseService;
        this.properties = properties;
    }

    /** 开关打开时校验；关闭时直接放行（默认）。 */
    public void ensureAcceptable(Long parkId) {
        ParkPilotProperties.MapReleaseConfig config = properties.getMapRelease();
        if (config == null || !config.isEnforce()) {
            return;
        }
        MapReleaseState state = mapReleaseService.state(parkId);
        if (!state.published()) {
            log.warn("受理被地图发布闸门拦下：park={} reason={}", parkId, state.reasonCode());
            throw new BusinessException(state.reasonCode(), state.reasonMessage());
        }
    }

    /** 工作台/健康检查用：返回当前园区是否可受理及原因，不做拦截。 */
    public MapReleaseState inspect(Long parkId) {
        return mapReleaseService.state(parkId);
    }
}
