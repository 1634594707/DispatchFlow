package com.fsd.dispatch.service;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

public interface DispatchRouteManagementService {

    List<RouteView> listRouteDetails(Long parkId);

    RouteView createRoute(RouteCommand command);

    RouteView updateRoute(Long routeId, RouteCommand command);

    RouteView toggleRouteStatus(Long routeId);

    record RouteCommand(Long parkId, String routeCode, String routeName, String status,
                        LocalTime serviceStartTime, LocalTime serviceEndTime, String requiredVehicleType,
                        Integer maxConcurrentTasks, List<Long> stationIds, String remark) {}

    record RouteView(Long id, Long parkId, String routeCode, String routeName, String status,
                     LocalTime serviceStartTime, LocalTime serviceEndTime, String requiredVehicleType,
                     Integer maxConcurrentTasks, int activeTaskCount, List<StopView> stations,
                     String remark, LocalDateTime updatedAt) {}

    record StopView(Long stationId, String stationCode, String stationName, String stationType, Integer sequenceNo) {}
}
