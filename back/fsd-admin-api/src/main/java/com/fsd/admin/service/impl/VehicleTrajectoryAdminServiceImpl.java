package com.fsd.admin.service.impl;

import com.fsd.admin.service.VehicleTrajectoryAdminService;
import com.fsd.admin.vo.AdminTrajectoryDwellResponse;
import com.fsd.admin.vo.AdminTrajectoryPointResponse;
import com.fsd.admin.util.TrajectoryDwellDetector;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.fleet.model.FleetRuntime;
import com.fsd.dispatch.fleet.model.FleetTrajectoryPoint;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.geo.ParkGeoTransformService.ParkPoint;
import com.fsd.dispatch.geo.VehiclePositionResolver;
import com.fsd.dispatch.service.FleetTelemetryPersistenceService;
import com.fsd.vehicle.dto.FleetVehicle;
import com.fsd.vehicle.service.FleetVehicleQueryService;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;

@Service
public class VehicleTrajectoryAdminServiceImpl implements VehicleTrajectoryAdminService {

    private final FleetVehicleQueryService fleetQueryService;
    private final FleetRuntimeService fleetRuntimeService;
    private final FleetTelemetryPersistenceService telemetryService;
    private final VehiclePositionResolver vehiclePositionResolver;

    public VehicleTrajectoryAdminServiceImpl(FleetVehicleQueryService fleetQueryService,
                                             FleetRuntimeService fleetRuntimeService,
                                             FleetTelemetryPersistenceService telemetryService,
                                             VehiclePositionResolver vehiclePositionResolver) {
        this.fleetQueryService = fleetQueryService;
        this.fleetRuntimeService = fleetRuntimeService;
        this.telemetryService = telemetryService;
        this.vehiclePositionResolver = vehiclePositionResolver;
    }

    @Override
    public List<AdminTrajectoryPointResponse> getTrajectory(Long vehicleId, LocalDateTime from,
                                                            LocalDateTime to, String source) {
        FleetVehicle vehicle = fleetQueryService.findMonitored(vehicleId);
        if (vehicle == null) {
            throw new BusinessException("VEHICLE_NOT_FOUND", "车辆不存在");
        }
        boolean history = "history".equalsIgnoreCase(source) || from != null || to != null;
        if (history) {
            return loadHistory(vehicleId, from, to);
        }
        return loadRealtime(vehicle);
    }

    private List<AdminTrajectoryPointResponse> loadHistory(Long vehicleId, LocalDateTime from, LocalDateTime to) {
        LocalDateTime end = to == null ? LocalDateTime.now() : to;
        LocalDateTime start = from == null ? end.minusHours(24) : from;
        List<AdminTrajectoryPointResponse> points = new ArrayList<>();
        for (var row : telemetryService.history(vehicleId, start, end)) {
            points.add(AdminTrajectoryPointResponse.builder()
                    .ts(row.recordedAt())
                    .x(row.x() == null ? null : row.x().doubleValue())
                    .y(row.y() == null ? null : row.y().doubleValue())
                    .soc(row.soc())
                    .build());
        }
        return points;
    }

    @Override
    public List<AdminTrajectoryDwellResponse> getDwellPoints(Long vehicleId, LocalDateTime from, LocalDateTime to) {
        return TrajectoryDwellDetector.detect(getTrajectory(vehicleId, from, to, "history"));
    }

    private List<AdminTrajectoryPointResponse> loadRealtime(FleetVehicle vehicle) {
        List<AdminTrajectoryPointResponse> points = new ArrayList<>();
        FleetRuntime runtime = fleetRuntimeService.get(vehicle.getId()).orElse(null);
        if (runtime != null && runtime.getTrajectory() != null) {
            for (FleetTrajectoryPoint point : runtime.getTrajectory()) {
                points.add(AdminTrajectoryPointResponse.builder()
                        .x(point.getX() == null ? null : point.getX().doubleValue())
                        .y(point.getY() == null ? null : point.getY().doubleValue())
                        .build());
            }
        }
        Optional<ParkPoint> parkPoint = vehiclePositionResolver.toPark(vehicle);
        if (parkPoint.isPresent()) {
            points.add(AdminTrajectoryPointResponse.builder()
                    .ts(vehicle.getLastReportTime())
                    .x(parkPoint.get().x().doubleValue())
                    .y(parkPoint.get().y().doubleValue())
                    .soc(vehicle.getBatteryLevel())
                    .build());
        }
        return points;
    }
}
