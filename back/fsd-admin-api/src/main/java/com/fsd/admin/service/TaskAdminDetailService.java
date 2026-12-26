package com.fsd.admin.service;

import com.fsd.dispatch.service.DispatchAdminQueryService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.vo.DispatchTaskDetailResponse;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.order.service.OrderQueryService;
import com.fsd.order.vo.OrderDetailResponse;
import org.springframework.stereotype.Service;

@Service
public class TaskAdminDetailService {

    private final DispatchAdminQueryService dispatchAdminQueryService;
    private final OrderQueryService orderQueryService;
    private final ParkStationService parkStationService;

    public TaskAdminDetailService(DispatchAdminQueryService dispatchAdminQueryService,
                                  OrderQueryService orderQueryService,
                                  ParkStationService parkStationService) {
        this.dispatchAdminQueryService = dispatchAdminQueryService;
        this.orderQueryService = orderQueryService;
        this.parkStationService = parkStationService;
    }

    public DispatchTaskDetailResponse getEnrichedDetail(Long taskId) {
        DispatchTaskDetailResponse detail = dispatchAdminQueryService.getTaskDetail(taskId);
        if (detail.getOrderId() == null) {
            return detail;
        }
        OrderDetailResponse order = orderQueryService.findOrderDetail(detail.getOrderId());
        if (order == null) {
            return detail;
        }
        detail.setWeight(order.getWeight());
        enrichStation(detail, order.getPickupPointId(), true);
        enrichStation(detail, order.getDropoffPointId(), false);
        return detail;
    }

    private void enrichStation(DispatchTaskDetailResponse detail, Long stationId, boolean pickup) {
        if (stationId == null) {
            return;
        }
        try {
            ParkStationResponse station = parkStationService.requireStation(stationId);
            if (pickup) {
                detail.setPickupPointName(station.getStationName());
                detail.setPickupStationCode(station.getStationCode());
            } else {
                detail.setDropoffPointName(station.getStationName());
                detail.setDropoffStationCode(station.getStationCode());
            }
        } catch (RuntimeException ignored) {
            // station may have been removed
        }
    }
}
