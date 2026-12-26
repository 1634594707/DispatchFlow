package com.fsd.admin.service;

import com.fsd.dispatch.vo.DispatchTaskListItemResponse;
import com.fsd.dispatch.service.DispatchPlanningService;
import com.fsd.dispatch.service.ParkPilotService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.vo.ParkOrderSnapshotResponse;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.order.service.OrderQueryService;
import com.fsd.order.vo.OrderDetailResponse;
import com.fsd.vehicle.vo.VehicleAdminListItemResponse;
import com.fsd.vehicle.service.VehicleAdminQueryService;
import org.springframework.stereotype.Service;

@Service
public class OrderAdminDetailService {

    private final OrderQueryService orderQueryService;
    private final ParkStationService parkStationService;
    private final DispatchPlanningService planningService;
    private final VehicleAdminQueryService vehicleQueryService;
    private final ParkPilotService parkPilotService;

    public OrderAdminDetailService(OrderQueryService orderQueryService,
                                   ParkStationService parkStationService,
                                   DispatchPlanningService planningService,
                                   VehicleAdminQueryService vehicleQueryService,
                                   ParkPilotService parkPilotService) {
        this.orderQueryService = orderQueryService;
        this.parkStationService = parkStationService;
        this.planningService = planningService;
        this.vehicleQueryService = vehicleQueryService;
        this.parkPilotService = parkPilotService;
    }

    public OrderDetailResponse getEnrichedDetail(Long orderId) {
        OrderDetailResponse detail = orderQueryService.getOrderDetail(orderId);
        enrichStations(detail);
        enrichTaskAndVehicle(detail);
        enrichRuntimeStage(detail);
        return detail;
    }

    private void enrichStations(OrderDetailResponse detail) {
        if (detail.getPickupPointId() != null) {
            try {
                ParkStationResponse pickup = parkStationService.requireStation(detail.getPickupPointId());
                detail.setPickupPointName(pickup.getStationName());
                detail.setPickupStationCode(pickup.getStationCode());
            } catch (RuntimeException ignored) {
                // station may have been removed
            }
        }
        if (detail.getDropoffPointId() != null) {
            try {
                ParkStationResponse dropoff = parkStationService.requireStation(detail.getDropoffPointId());
                detail.setDropoffPointName(dropoff.getStationName());
                detail.setDropoffStationCode(dropoff.getStationCode());
            } catch (RuntimeException ignored) {
                // station may have been removed
            }
        }
    }

    private void enrichTaskAndVehicle(OrderDetailResponse detail) {
        if (detail.getDispatchTaskId() == null) {
            return;
        }
        DispatchTaskListItemResponse task = planningService.findTask(detail.getDispatchTaskId());
        if (task == null) {
            return;
        }
        if (task.getVehicleId() == null) {
            return;
        }
        detail.setVehicleId(task.getVehicleId());
        VehicleAdminListItemResponse vehicle = vehicleQueryService.findVehicle(task.getVehicleId());
        if (vehicle != null) {
            detail.setVehicleCode(vehicle.getVehicleCode());
        }
    }

    private void enrichRuntimeStage(OrderDetailResponse detail) {
        parkPilotService.listOrderSnapshots().getItems().stream()
                .filter(snapshot -> detail.getOrderId().equals(snapshot.getOrderId()))
                .findFirst()
                .map(ParkOrderSnapshotResponse::getRuntimeStage)
                .ifPresent(detail::setRuntimeStage);
    }
}
