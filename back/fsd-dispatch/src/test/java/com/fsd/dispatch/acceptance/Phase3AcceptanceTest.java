package com.fsd.dispatch.acceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fsd.common.enums.VehicleLinkMode;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.dto.VehicleTelemetryRequest;
import com.fsd.dispatch.fleet.model.FleetRuntime;
import com.fsd.dispatch.fleet.FleetAdapterRegistry;
import com.fsd.dispatch.fleet.real.RealFleetAdapter;
import com.fsd.dispatch.fleet.real.RealFleetSwapCoordinator;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.geo.FleetGeoResolver;
import com.fsd.dispatch.geo.ParkGeoTransformService;
import com.fsd.dispatch.geo.RoadRouteResult;
import com.fsd.dispatch.geo.RoadRouteSource;
import com.fsd.dispatch.config.ParkPilotProperties;
import com.fsd.dispatch.service.GeofenceBreachService;
import com.fsd.dispatch.infra.VehicleTelemetryIdempotencyService;
import com.fsd.dispatch.fleet.policy.FleetChargePolicy;
import com.fsd.dispatch.mapper.BatterySwapCabinetMapper;
import com.fsd.dispatch.service.BatterySwapSessionService;
import com.fsd.dispatch.service.DispatchStrategyRuntimeService;
import com.fsd.dispatch.service.FleetTelemetryPersistenceService;
import com.fsd.dispatch.service.impl.VehicleGatewayServiceImpl;
import com.fsd.vehicle.entity.VehicleEntity;
import com.fsd.vehicle.service.VehicleReportService;
import com.fsd.vehicle.service.VehicleService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class Phase3AcceptanceTest {

    private final FleetGeoResolver fleetGeoResolver =
            new FleetGeoResolver(new ParkGeoTransformService(new ParkPilotProperties()));

    private RealFleetSwapCoordinator noopSwapCoordinator() {
        RealFleetSwapCoordinator coordinator = new RealFleetSwapCoordinator(
                mock(BatterySwapSessionService.class),
                mock(BatterySwapCabinetMapper.class),
                mock(FleetChargePolicy.class),
                mock(DispatchStrategyRuntimeService.class));
        ReflectionTestUtils.setField(coordinator, "defaultParkId", 1L);
        return coordinator;
    }

    @Test
    void realFleetAdapterShouldPersistTelemetry() {
        FleetRuntimeService fleetRuntimeService = mock(FleetRuntimeService.class);
        when(fleetRuntimeService.get(1L)).thenReturn(Optional.empty());

        RealFleetAdapter adapter = new RealFleetAdapter(
                fleetRuntimeService, mock(FleetTelemetryPersistenceService.class), noopSwapCoordinator(), fleetGeoResolver,
                mock(GeofenceBreachService.class));
        VehicleTelemetryRequest request = telemetryRequest(1001L);
        request.setLongitude(new BigDecimal("121.080354"));
        request.setLatitude(new BigDecimal("31.961977"));
        adapter.ingestTelemetry(realVehicle(), request);

        ArgumentCaptor<FleetRuntime> captor = ArgumentCaptor.forClass(FleetRuntime.class);
        verify(fleetRuntimeService).save(captor.capture());
        assertEquals("STANDBY", captor.getValue().getRuntimeStage());
        assertEquals(95, captor.getValue().getSoc());
        assertEquals(new BigDecimal("121.080354"), captor.getValue().getLongitude());
        assertEquals(new BigDecimal("31.961977"), captor.getValue().getLatitude());
    }

    @Test
    void realVehicleHeadingUsesDeviceValueAndNormalizesDegrees() {
        FleetRuntimeService fleetRuntimeService = mock(FleetRuntimeService.class);
        when(fleetRuntimeService.get(1L)).thenReturn(Optional.empty());
        RealFleetAdapter adapter = new RealFleetAdapter(
                fleetRuntimeService, mock(FleetTelemetryPersistenceService.class), noopSwapCoordinator(), fleetGeoResolver,
                mock(GeofenceBreachService.class));
        VehicleTelemetryRequest request = telemetryRequest(1002L);
        request.setLongitude(new BigDecimal("121.080354"));
        request.setLatitude(new BigDecimal("31.961977"));
        request.setHeading(370D);

        adapter.ingestTelemetry(realVehicle(), request);

        ArgumentCaptor<FleetRuntime> captor = ArgumentCaptor.forClass(FleetRuntime.class);
        verify(fleetRuntimeService).save(captor.capture());
        assertEquals(10D, captor.getValue().getHeading());
    }

    @Test
    void realVehicleHeadingFallsBackToRecentGpsBearing() {
        FleetRuntimeService fleetRuntimeService = mock(FleetRuntimeService.class);
        FleetRuntime previous = FleetRuntime.builder()
                .geoTrajectory(java.util.List.of(com.fsd.dispatch.fleet.model.FleetTrajectoryPoint.builder()
                        .longitude(new BigDecimal("121.080354"))
                        .latitude(new BigDecimal("31.961977"))
                        .build()))
                .heading(90D)
                .build();
        when(fleetRuntimeService.get(1L)).thenReturn(Optional.of(previous));
        RealFleetAdapter adapter = new RealFleetAdapter(
                fleetRuntimeService, mock(FleetTelemetryPersistenceService.class), noopSwapCoordinator(), fleetGeoResolver,
                mock(GeofenceBreachService.class));
        VehicleTelemetryRequest request = telemetryRequest(1003L);
        request.setLongitude(new BigDecimal("121.080354"));
        request.setLatitude(new BigDecimal("31.962177"));

        adapter.ingestTelemetry(realVehicle(), request);

        ArgumentCaptor<FleetRuntime> captor = ArgumentCaptor.forClass(FleetRuntime.class);
        verify(fleetRuntimeService).save(captor.capture());
        assertEquals(0D, captor.getValue().getHeading(), 0.01D);
    }

    @Test
    void realVehicleSnapshotCarriesRoadRouteToItsCurrentTarget() {
        FleetRuntimeService runtimeService = mock(FleetRuntimeService.class);
        com.fsd.dispatch.service.ParkStationService stationService = mock(com.fsd.dispatch.service.ParkStationService.class);
        com.fsd.dispatch.geo.RoadRouteService routeService = mock(com.fsd.dispatch.geo.RoadRouteService.class);
        when(runtimeService.get(1L)).thenReturn(Optional.empty());
        when(stationService.listStations(null)).thenReturn(java.util.List.of(
                com.fsd.dispatch.vo.ParkStationResponse.builder()
                        .stationCode("DROP01")
                        .coordLng(new BigDecimal("121.081000"))
                        .coordLat(new BigDecimal("31.963000"))
                        .build()));
        when(routeService.planDrivingRoute(any(), any())).thenReturn(new RoadRouteResult(java.util.List.of(
                new ParkGeoTransformService.GeoPoint(new BigDecimal("121.080354"), new BigDecimal("31.961977")),
                new ParkGeoTransformService.GeoPoint(new BigDecimal("121.080500"), new BigDecimal("31.962400")),
                new ParkGeoTransformService.GeoPoint(new BigDecimal("121.081000"), new BigDecimal("31.963000"))),
                120D, RoadRouteSource.LOCAL_GRAPH));
        RealFleetAdapter adapter = new RealFleetAdapter(runtimeService, mock(FleetTelemetryPersistenceService.class),
                noopSwapCoordinator(), fleetGeoResolver, mock(GeofenceBreachService.class), stationService, routeService);
        VehicleTelemetryRequest request = telemetryRequest(1004L);
        request.setLongitude(new BigDecimal("121.080354"));
        request.setLatitude(new BigDecimal("31.961977"));
        request.setTargetType("DROPOFF");
        request.setTargetCode("DROP01");

        adapter.ingestTelemetry(realVehicle(), request);

        ArgumentCaptor<FleetRuntime> captor = ArgumentCaptor.forClass(FleetRuntime.class);
        verify(runtimeService).save(captor.capture());
        assertEquals("LOCAL_GRAPH", captor.getValue().getRouteSource());
        assertFalse(captor.getValue().getRouteInvalid());
        assertEquals(3, captor.getValue().getPlannedRouteGeo().size());
        assertEquals(new BigDecimal("121.081000"), captor.getValue().getPlannedRouteGeo().getLast().getLongitude());
    }

    @Test
    void realVehicleRoadFallbackIsMarkedInvalidInsteadOfDrawingStraightLine() {
        FleetRuntimeService runtimeService = mock(FleetRuntimeService.class);
        com.fsd.dispatch.service.ParkStationService stationService = mock(com.fsd.dispatch.service.ParkStationService.class);
        com.fsd.dispatch.geo.RoadRouteService routeService = mock(com.fsd.dispatch.geo.RoadRouteService.class);
        when(runtimeService.get(1L)).thenReturn(Optional.empty());
        when(stationService.listStations(null)).thenReturn(java.util.List.of(
                com.fsd.dispatch.vo.ParkStationResponse.builder().stationCode("DROP01")
                        .coordLng(new BigDecimal("121.081000")).coordLat(new BigDecimal("31.963000")).build()));
        when(routeService.planDrivingRoute(any(), any())).thenReturn(new RoadRouteResult(java.util.List.of(),
                0D, RoadRouteSource.STRAIGHT_LINE));
        RealFleetAdapter adapter = new RealFleetAdapter(runtimeService, mock(FleetTelemetryPersistenceService.class),
                noopSwapCoordinator(), fleetGeoResolver, mock(GeofenceBreachService.class), stationService, routeService);
        VehicleTelemetryRequest request = telemetryRequest(1005L);
        request.setLongitude(new BigDecimal("121.080354"));
        request.setLatitude(new BigDecimal("31.961977"));
        request.setTargetType("DROPOFF");
        request.setTargetCode("DROP01");

        adapter.ingestTelemetry(realVehicle(), request);

        ArgumentCaptor<FleetRuntime> captor = ArgumentCaptor.forClass(FleetRuntime.class);
        verify(runtimeService).save(captor.capture());
        assertTrue(captor.getValue().getRouteInvalid());
        assertTrue(captor.getValue().getPlannedRouteGeo().isEmpty());
    }

    @Test
    void realVehicleTelemetryShouldBeIdempotent() {
        VehicleService vehicleService = mock(VehicleService.class);
        VehicleReportService vehicleReportService = mock(VehicleReportService.class);
        FleetRuntimeService fleetRuntimeService = mock(FleetRuntimeService.class);
        VehicleTelemetryIdempotencyService idempotencyService = mock(VehicleTelemetryIdempotencyService.class);
        RealFleetAdapter realFleetAdapter = new RealFleetAdapter(
                fleetRuntimeService, mock(FleetTelemetryPersistenceService.class), noopSwapCoordinator(), fleetGeoResolver,
                mock(GeofenceBreachService.class));
        FleetAdapterRegistry registry = new FleetAdapterRegistry(java.util.List.of(realFleetAdapter));

        VehicleGatewayServiceImpl gatewayService = new VehicleGatewayServiceImpl(
                vehicleService, vehicleReportService, registry, idempotencyService,
                new com.fsd.dispatch.geo.ParkGeoTransformService(new com.fsd.dispatch.config.ParkPilotProperties()));

        VehicleEntity vehicle = realVehicle();
        VehicleTelemetryRequest request = telemetryRequest(2002L);
        when(idempotencyService.markIfFirstTelemetry(request)).thenReturn(true, false);
        when(vehicleService.getByVehicleCode("REAL-001")).thenReturn(vehicle);
        when(vehicleService.updateSnapshot(any())).thenReturn(vehicle);
        when(fleetRuntimeService.get(1L)).thenReturn(Optional.empty());

        gatewayService.ingestTelemetry(request);
        gatewayService.ingestTelemetry(request);

        verify(fleetRuntimeService, times(1)).save(any(FleetRuntime.class));
    }

    @Test
    void delayedTelemetryShouldNotOverwriteLatestRuntime() {
        FleetRuntimeService fleetRuntimeService = mock(FleetRuntimeService.class);
        LocalDateTime latestTime = LocalDateTime.now();
        FleetRuntime latest = FleetRuntime.builder()
                .vehicleId(1L)
                .lastTelemetryAt(latestTime)
                .lastEventSeq(20L)
                .build();
        when(fleetRuntimeService.get(1L)).thenReturn(Optional.of(latest));

        RealFleetAdapter adapter = new RealFleetAdapter(
                fleetRuntimeService, mock(FleetTelemetryPersistenceService.class), noopSwapCoordinator(), fleetGeoResolver,
                mock(GeofenceBreachService.class));
        VehicleTelemetryRequest delayed = telemetryRequest(19L);
        delayed.setReportTime(latestTime.minusSeconds(2));

        assertFalse(adapter.ingestTelemetry(realVehicle(), delayed));
        verify(fleetRuntimeService, never()).save(any(FleetRuntime.class));
    }

    @Test
    void simVehicleShouldBeRejectedByGateway() {
        VehicleService vehicleService = mock(VehicleService.class);
        VehicleTelemetryIdempotencyService idempotencyService = mock(VehicleTelemetryIdempotencyService.class);
        RealFleetAdapter realFleetAdapter = new RealFleetAdapter(
                mock(FleetRuntimeService.class),
                mock(FleetTelemetryPersistenceService.class),
                noopSwapCoordinator(),
                fleetGeoResolver,
                mock(GeofenceBreachService.class));
        FleetAdapterRegistry registry = new FleetAdapterRegistry(java.util.List.of(realFleetAdapter));
        VehicleGatewayServiceImpl gatewayService = new VehicleGatewayServiceImpl(
                vehicleService,
                mock(VehicleReportService.class),
                registry,
                idempotencyService,
                new com.fsd.dispatch.geo.ParkGeoTransformService(new com.fsd.dispatch.config.ParkPilotProperties()));

        VehicleEntity vehicle = realVehicle();
        vehicle.setLinkMode(VehicleLinkMode.SIM.name());
        when(idempotencyService.markIfFirstTelemetry(any())).thenReturn(true);
        when(vehicleService.getByVehicleCode("REAL-001")).thenReturn(vehicle);

        assertThrows(BusinessException.class, () -> gatewayService.ingestTelemetry(telemetryRequest(3003L)));
    }

    private VehicleEntity realVehicle() {
        VehicleEntity vehicle = new VehicleEntity();
        vehicle.setId(1L);
        vehicle.setVehicleCode("REAL-001");
        vehicle.setLinkMode(VehicleLinkMode.REAL.name());
        vehicle.setOnlineStatus("ONLINE");
        vehicle.setDispatchStatus("IDLE");
        return vehicle;
    }

    private VehicleTelemetryRequest telemetryRequest(long eventSeq) {
        VehicleTelemetryRequest request = new VehicleTelemetryRequest();
        request.setVehicleCode("REAL-001");
        request.setRuntimeStage("STANDBY");
        request.setPluggedIn(false);
        request.setSoc(95);
        request.setX(BigDecimal.valueOf(600));
        request.setY(BigDecimal.valueOf(400));
        request.setLongitude(new BigDecimal("121.080354"));
        request.setLatitude(new BigDecimal("31.961977"));
        request.setReportTime(LocalDateTime.now());
        request.setEventSeq(eventSeq);
        return request;
    }
}
