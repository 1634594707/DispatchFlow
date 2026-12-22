package com.fsd.dispatch.fleet.real;

import com.fsd.common.enums.VehicleLinkMode;
import com.fsd.dispatch.dto.VehicleTelemetryRequest;
import com.fsd.dispatch.fleet.FleetAdapter;
import com.fsd.dispatch.fleet.model.FleetRuntime;
import com.fsd.dispatch.fleet.model.FleetTrajectoryPoint;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.geo.FleetGeoResolver;
import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import com.fsd.dispatch.geo.RoadRouteResult;
import com.fsd.dispatch.geo.RoadRouteService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.dispatch.service.FleetTelemetryPersistenceService;
import com.fsd.dispatch.service.GeofenceBreachService;
import com.fsd.vehicle.entity.VehicleEntity;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class RealFleetAdapter implements FleetAdapter {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(RealFleetAdapter.class);

    private final FleetRuntimeService fleetRuntimeService;
    private final FleetTelemetryPersistenceService telemetryPersistenceService;
    private final RealFleetSwapCoordinator swapCoordinator;
    private final FleetGeoResolver fleetGeoResolver;
    private final GeofenceBreachService geofenceBreachService;
    private final ParkStationService parkStationService;
    private final RoadRouteService roadRouteService;

    @org.springframework.beans.factory.annotation.Value("${fsd.automation.default-park-id:1}")
    private Long defaultParkId;

    @org.springframework.beans.factory.annotation.Autowired
    public RealFleetAdapter(FleetRuntimeService fleetRuntimeService,
                            FleetTelemetryPersistenceService telemetryPersistenceService,
                            RealFleetSwapCoordinator swapCoordinator,
                            FleetGeoResolver fleetGeoResolver,
                            GeofenceBreachService geofenceBreachService,
                            ParkStationService parkStationService,
                            RoadRouteService roadRouteService) {
        this.fleetRuntimeService = fleetRuntimeService;
        this.telemetryPersistenceService = telemetryPersistenceService;
        this.swapCoordinator = swapCoordinator;
        this.fleetGeoResolver = fleetGeoResolver;
        this.geofenceBreachService = geofenceBreachService;
        this.parkStationService = parkStationService;
        this.roadRouteService = roadRouteService;
    }

    /** Compatibility constructor for adapter unit tests that do not exercise route preview. */
    public RealFleetAdapter(FleetRuntimeService fleetRuntimeService,
                            FleetTelemetryPersistenceService telemetryPersistenceService,
                            RealFleetSwapCoordinator swapCoordinator,
                            FleetGeoResolver fleetGeoResolver,
                            GeofenceBreachService geofenceBreachService) {
        this(fleetRuntimeService, telemetryPersistenceService, swapCoordinator, fleetGeoResolver,
                geofenceBreachService, null, null);
    }

    @Override
    public VehicleLinkMode supportedLinkMode() {
        return VehicleLinkMode.REAL;
    }

    public boolean ingestTelemetry(VehicleEntity vehicle, VehicleTelemetryRequest request) {
        FleetRuntime existing = fleetRuntimeService.get(vehicle.getId()).orElse(null);
        if (isDelayed(existing, request)) {
            return false;
        }
        swapCoordinator.onTelemetry(vehicle, request, existing);
        List<FleetTrajectoryPoint> trajectory = appendTrajectory(existing, request);
        GeoPoint geo = fleetGeoResolver.resolve(request).orElse(null);
        List<FleetTrajectoryPoint> geoTrajectory = appendGeoTrajectory(existing, geo, request);
        Double heading = resolveHeading(request.getHeading(), existing, geo);
        RouteSnapshot route = resolvePlannedRoute(vehicle, request, existing, geo);
        FleetRuntime runtime = FleetRuntime.builder()
                .vehicleId(vehicle.getId())
                .runtimeStage(request.getRuntimeStage())
                .pluggedIn(request.getPluggedIn())
                .targetCode(request.getTargetCode())
                .targetType(request.getTargetType())
                .soc(request.getSoc())
                .x(request.getX())
                .y(request.getY())
                .longitude(geo != null ? geo.longitude() : null)
                .latitude(geo != null ? geo.latitude() : null)
                .heading(heading)
                .lastTelemetryAt(request.getReportTime())
                .lastEventSeq(request.getEventSeq())
                .trajectory(trajectory)
                .geoTrajectory(geoTrajectory)
                .plannedRouteGeo(route.points())
                .routeSource(route.source())
                .routeInvalid(route.invalid())
                .build();
        fleetRuntimeService.save(runtime);
        if (geo != null) {
            geofenceBreachService.evaluateVehiclePosition(defaultParkId, vehicle, geo.longitude(), geo.latitude());
        }
        if (request.getX() != null && request.getY() != null) {
            telemetryPersistenceService.persistPoint(
                    vehicle.getId(),
                    null,
                    request.getX(),
                    request.getY(),
                    request.getSoc(),
                    request.getReportTime());
        }
        return true;
    }

    private RouteSnapshot resolvePlannedRoute(VehicleEntity vehicle, VehicleTelemetryRequest request,
                                              FleetRuntime existing, GeoPoint current) {
        String targetCode = request.getTargetCode();
        if (current == null || targetCode == null || targetCode.isBlank()
                || "STANDBY".equalsIgnoreCase(request.getTargetType())) {
            return new RouteSnapshot(List.of(), "NO_ROUTE", false);
        }
        if (parkStationService == null || roadRouteService == null) {
            return new RouteSnapshot(List.of(), "NO_ROUTE", false);
        }
        boolean targetChanged = existing == null || !targetCode.equals(existing.getTargetCode());
        List<FleetTrajectoryPoint> prior = existing == null ? List.of() : existing.getPlannedRouteGeo();
        if (!targetChanged && existing != null && Boolean.TRUE.equals(existing.getRouteInvalid())
                && (prior == null || prior.isEmpty())) {
            return new RouteSnapshot(List.of(), existing.getRouteSource(), true);
        }
        if (!targetChanged && prior != null && !prior.isEmpty() && !Boolean.TRUE.equals(existing.getRouteInvalid())) {
            List<FleetTrajectoryPoint> remaining = advancePlannedRoute(prior, current);
            if (remaining != null) {
                return new RouteSnapshot(remaining, existing.getRouteSource(), false);
            }
        }
        try {
            ParkStationResponse destination = parkStationService.listStations(vehicle.getParkId()).stream()
                    .filter(station -> targetCode.equalsIgnoreCase(station.getStationCode()))
                    .filter(station -> station.getCoordLng() != null && station.getCoordLat() != null)
                    .findFirst().orElse(null);
            if (destination == null) {
                return new RouteSnapshot(List.of(), "NO_ROUTE", true);
            }
            RoadRouteResult planned = roadRouteService.planDrivingRoute(current,
                    new GeoPoint(destination.getCoordLng(), destination.getCoordLat()));
            if (planned == null || planned.isForbiddenFallback() || planned.invalid() || planned.polyline().size() < 3) {
                return new RouteSnapshot(List.of(), planned == null ? "NO_ROUTE" : planned.source().name(), true);
            }
            List<FleetTrajectoryPoint> points = planned.polyline().stream()
                    .map(point -> FleetTrajectoryPoint.builder()
                            .longitude(point.longitude())
                            .latitude(point.latitude())
                            .build())
                    .toList();
            return new RouteSnapshot(points, planned.source().name(), false);
        } catch (RuntimeException ex) {
            log.warn("Could not calculate display route for real vehicle {} to {}: {}",
                    vehicle.getVehicleCode(), targetCode, ex.getMessage());
            return new RouteSnapshot(List.of(), "NO_ROUTE", true);
        }
    }

    /** Keep only the untraveled polyline tail, anchoring it to the latest measured position. */
    private static List<FleetTrajectoryPoint> advancePlannedRoute(List<FleetTrajectoryPoint> route, GeoPoint current) {
        int nearestIndex = -1;
        double nearestMeters = 120D;
        for (int index = 0; index < route.size(); index++) {
            FleetTrajectoryPoint point = route.get(index);
            if (point.getLongitude() == null || point.getLatitude() == null) {
                continue;
            }
            double distance = distanceMeters(current, point.getLongitude(), point.getLatitude());
            if (distance < nearestMeters) {
                nearestMeters = distance;
                nearestIndex = index;
            }
        }
        if (nearestIndex < 0) {
            return null;
        }
        List<FleetTrajectoryPoint> remaining = new ArrayList<>(route.subList(nearestIndex, route.size()));
        FleetTrajectoryPoint first = remaining.getFirst();
        if (distanceMeters(current, first.getLongitude(), first.getLatitude()) > 1D) {
            remaining.add(0, FleetTrajectoryPoint.builder().longitude(current.longitude()).latitude(current.latitude()).build());
        }
        return remaining.isEmpty() ? null : List.copyOf(remaining);
    }

    private static double distanceMeters(GeoPoint point, java.math.BigDecimal longitude, java.math.BigDecimal latitude) {
        double lat1 = Math.toRadians(point.latitude().doubleValue());
        double lat2 = Math.toRadians(latitude.doubleValue());
        double dLat = lat2 - lat1;
        double dLng = Math.toRadians(longitude.doubleValue() - point.longitude().doubleValue());
        double h = Math.sin(dLat / 2D) * Math.sin(dLat / 2D)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2D) * Math.sin(dLng / 2D);
        return 2D * 6_371_000D * Math.asin(Math.sqrt(Math.min(1D, h)));
    }

    private record RouteSnapshot(List<FleetTrajectoryPoint> points, String source, boolean invalid) {}

    private static Double resolveHeading(Double reportedHeading, FleetRuntime existing, GeoPoint current) {
        if (reportedHeading != null && Double.isFinite(reportedHeading)) {
            return (reportedHeading % 360D + 360D) % 360D;
        }
        if (current == null || existing == null || existing.getGeoTrajectory() == null
                || existing.getGeoTrajectory().isEmpty()) {
            return existing == null ? null : existing.getHeading();
        }
        FleetTrajectoryPoint previous = existing.getGeoTrajectory().get(existing.getGeoTrajectory().size() - 1);
        if (previous.getLongitude() == null || previous.getLatitude() == null) {
            return existing.getHeading();
        }
        double latitudeDelta = current.latitude().doubleValue() - previous.getLatitude().doubleValue();
        double longitudeDelta = current.longitude().doubleValue() - previous.getLongitude().doubleValue();
        if (Math.hypot(latitudeDelta, longitudeDelta) < 1e-7) {
            return existing.getHeading();
        }
        double bearing = Math.toDegrees(Math.atan2(longitudeDelta * Math.cos(Math.toRadians(current.latitude().doubleValue())),
                latitudeDelta));
        return (bearing + 360D) % 360D;
    }

    private boolean isDelayed(FleetRuntime existing, VehicleTelemetryRequest request) {
        if (existing == null || existing.getLastTelemetryAt() == null) {
            return false;
        }
        int timeOrder = request.getReportTime().compareTo(existing.getLastTelemetryAt());
        if (timeOrder < 0) {
            return true;
        }
        return timeOrder == 0
                && existing.getLastEventSeq() != null
                && request.getEventSeq() <= existing.getLastEventSeq();
    }

    private List<FleetTrajectoryPoint> appendTrajectory(FleetRuntime existing, VehicleTelemetryRequest request) {
        List<FleetTrajectoryPoint> trajectory = existing != null && existing.getTrajectory() != null
                ? new ArrayList<>(existing.getTrajectory())
                : new ArrayList<>();
        String pointCode = Optional.ofNullable(request.getTargetCode()).orElse(request.getRuntimeStage());
        FleetTrajectoryPoint latest = trajectory.isEmpty() ? null : trajectory.get(trajectory.size() - 1);
        if (latest == null
                || latest.getX() == null
                || latest.getY() == null
                || latest.getX().compareTo(request.getX()) != 0
                || latest.getY().compareTo(request.getY()) != 0) {
            trajectory.add(FleetTrajectoryPoint.builder()
                    .code(pointCode)
                    .x(request.getX())
                    .y(request.getY())
                    .build());
        }
        int maxTrail = 30;
        if (trajectory.size() > maxTrail) {
            return new ArrayList<>(trajectory.subList(trajectory.size() - maxTrail, trajectory.size()));
        }
        return trajectory;
    }

    private List<FleetTrajectoryPoint> appendGeoTrajectory(FleetRuntime existing,
                                                            GeoPoint geo,
                                                            VehicleTelemetryRequest request) {
        List<FleetTrajectoryPoint> points = existing != null && existing.getGeoTrajectory() != null
                ? new ArrayList<>(existing.getGeoTrajectory())
                : new ArrayList<>();
        if (geo == null) {
            return points;
        }
        FleetTrajectoryPoint latest = points.isEmpty() ? null : points.get(points.size() - 1);
        if (latest == null
                || latest.getLongitude() == null
                || latest.getLatitude() == null
                || latest.getLongitude().compareTo(geo.longitude()) != 0
                || latest.getLatitude().compareTo(geo.latitude()) != 0) {
            points.add(FleetTrajectoryPoint.builder()
                    .code(Optional.ofNullable(request.getTargetCode()).orElse(request.getRuntimeStage()))
                    .longitude(geo.longitude())
                    .latitude(geo.latitude())
                    .build());
        }
        int maxTrail = 30;
        if (points.size() > maxTrail) {
            return new ArrayList<>(points.subList(points.size() - maxTrail, points.size()));
        }
        return points;
    }
}
