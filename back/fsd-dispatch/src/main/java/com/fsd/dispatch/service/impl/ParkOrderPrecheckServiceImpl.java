package com.fsd.dispatch.service.impl;

import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.dispatch.geo.OrderEndpointResolver;
import com.fsd.dispatch.service.DispatchPauseControlService;
import com.fsd.dispatch.service.MapReleaseService;
import com.fsd.dispatch.service.ParkOrderPrecheckService;
import com.fsd.dispatch.service.ParkRoutePlannerService;
import com.fsd.dispatch.service.ParkStationService;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * P1-03：统一预检。见 {@link ParkOrderPrecheckService} 接口注释里的口径说明。
 */
@Slf4j
@Service
public class ParkOrderPrecheckServiceImpl implements ParkOrderPrecheckService {

    private final OrderEndpointResolver endpointResolver;
    private final ParkStationService stationService;
    private final ParkRoutePlannerService routePlannerService;
    private final MapReleaseService mapReleaseService;
    private final DispatchPauseControlService dispatchPauseControlService;

    public ParkOrderPrecheckServiceImpl(OrderEndpointResolver endpointResolver,
                                        ParkStationService stationService,
                                        ParkRoutePlannerService routePlannerService,
                                        MapReleaseService mapReleaseService,
                                        DispatchPauseControlService dispatchPauseControlService) {
        this.endpointResolver = endpointResolver;
        this.stationService = stationService;
        this.routePlannerService = routePlannerService;
        this.mapReleaseService = mapReleaseService;
        this.dispatchPauseControlService = dispatchPauseControlService;
    }

    @Override
    public PrecheckResult precheck(PrecheckCommand command) {
        if (command.parkId() == null) {
            return PrecheckResult.rejected("PARK_REQUIRED", "缺少园区标识", null);
        }
        String mapVersion = mapReleaseService.versionString(command.parkId());
        boolean paused = dispatchPauseControlService.isDispatchPaused(command.parkId());
        String pauseReason = paused ? dispatchPauseControlService.pauseState(command.parkId()).reason() : null;
        try {
            PrecheckResult result;
            // 两端都是登记站点时 resolver 返回 null（老路径），这里补一次同判据的有向可达检查。
            if (command.pickupStationId() != null && command.dropoffStationId() != null) {
                result = precheckRegisteredStations(command, mapVersion);
            } else {
                OrderEndpointResolver.Accepted accepted = endpointResolver.resolveForAcceptance(
                        command.parkId(),
                        command.pickupStationId(), command.pickupLng(), command.pickupLat(),
                        command.dropoffStationId(), command.dropoffLng(), command.dropoffLat(),
                        true);
                if (accepted == null) {
                    result = PrecheckResult.rejected("ORDER_ENDPOINT_MISSING",
                            "请提供取货与送货的完整地址或已登记站点", mapVersion);
                } else {
                    result = new PrecheckResult(
                            true,
                            doorOf(accepted.pickup()),
                            doorOf(accepted.dropoff()),
                            nameOf(accepted.pickup()),
                            nameOf(accepted.dropoff()),
                            "以园区已发布时段为准（自动落点未现场核验）",
                            mapVersion,
                            null, null,
                            snapOf(accepted.pickup()),
                            snapOf(accepted.dropoff()),
                            false, null);
                }
            }
            return result.withPauseState(paused, pauseReason);
        } catch (BusinessException ex) {
            // 直接透传受理侧的原因码：预检和提交给出同一个码，用户看到的理由才不会前后不一。
            log.info("预检未通过：park={} reason={} message={}", command.parkId(), ex.getCode(), ex.getMessage());
            return PrecheckResult.rejected(ex.getCode(), ex.getMessage(), mapVersion)
                    .withPauseState(paused, pauseReason);
        }
    }

    @Override
    public void verifySubmission(Long parkId,
                                 String pickupDoor, String dropoffDoor, String mapVersion,
                                 String precheckPickupDoor, String precheckDropoffDoor, String precheckMapVersion) {
        // 客户端没走预检就按老路径放行；给了才严格核对。
        if (precheckPickupDoor == null && precheckDropoffDoor == null && precheckMapVersion == null) {
            return;
        }
        boolean pickupChanged = precheckPickupDoor != null && !Objects.equals(precheckPickupDoor, pickupDoor);
        boolean dropoffChanged = precheckDropoffDoor != null && !Objects.equals(precheckDropoffDoor, dropoffDoor);
        boolean mapChanged = precheckMapVersion != null && !Objects.equals(precheckMapVersion, mapVersion);
        if (!pickupChanged && !dropoffChanged && !mapChanged) {
            return;
        }
        String detail = (pickupChanged ? "取货交接点" : "")
                + (dropoffChanged ? (pickupChanged ? "、" : "") + "送货交接点" : "")
                + (mapChanged ? (pickupChanged || dropoffChanged ? "、" : "") + "地图版本" : "");
        log.warn("提交复核不通过：park={} changed={} pre({}/{}/{}) now({}/{}/{})",
                parkId, detail, precheckPickupDoor, precheckDropoffDoor, precheckMapVersion,
                pickupDoor, dropoffDoor, mapVersion);
        throw new BusinessException("ORDER_ENDPOINT_CHANGED_RECONFIRM",
                detail + "在预检后发生变化，请回到下单页重新确认交接点后再提交");
    }

    // ---------------------------------------------------------------- 内部

    private PrecheckResult precheckRegisteredStations(PrecheckCommand command, String mapVersion) {
        stationService.assertStationInPark(command.pickupStationId(), command.parkId());
        stationService.assertStationInPark(command.dropoffStationId(), command.parkId());
        stationService.assertStationWithinServiceArea(command.pickupStationId(), command.parkId());
        stationService.assertStationWithinServiceArea(command.dropoffStationId(), command.parkId());
        ParkStationResponse pickup = stationService.requireStation(command.pickupStationId());
        ParkStationResponse dropoff = stationService.requireStation(command.dropoffStationId());
        boolean reachable = routePlannerService.isReachable(
                command.parkId(), pickup.getX(), pickup.getY(), dropoff.getX(), dropoff.getY());
        if (!reachable) {
            return PrecheckResult.rejected("ORDER_ENDPOINT_UNREACHABLE",
                    String.format("登记站点 %s → %s 在当前地图上连不通（有向路网判据）",
                            pickup.getStationName(), dropoff.getStationName()), mapVersion);
        }
        return new PrecheckResult(true,
                "STATION-" + command.pickupStationId(),
                "STATION-" + command.dropoffStationId(),
                pickup.getStationName(), dropoff.getStationName(),
                pickup.getServiceHours(),
                mapVersion, null, null, null, null, false, null);
    }

    private static String doorOf(OrderEndpointResolver.Anchor anchor) {
        return anchor.stationId() != null
                ? "STATION-" + anchor.stationId()
                : "GEO-" + anchor.nodeCode();
    }

    private static String nameOf(OrderEndpointResolver.Anchor anchor) {
        return anchor.stationId() != null
                ? "已登记站点 " + anchor.stationId()
                : "路网节点 " + anchor.nodeCode() + "（现场停靠点待核验）";
    }

    private static Double snapOf(OrderEndpointResolver.Anchor anchor) {
        return anchor.snapMeters() == null ? null : anchor.snapMeters().doubleValue();
    }
}
