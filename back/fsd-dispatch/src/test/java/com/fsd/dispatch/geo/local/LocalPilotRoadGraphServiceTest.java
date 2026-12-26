package com.fsd.dispatch.geo.local;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fsd.dispatch.geo.ParkGeoTransformService.GeoPoint;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class LocalPilotRoadGraphServiceTest {

    private final OsmPilotGeoRepository repository = mock(OsmPilotGeoRepository.class);

    @Test
    void missingRoadDataLeavesRouteUnavailable() {
        when(repository.isLoaded()).thenReturn(false);
        LocalPilotRoadGraphService service = new LocalPilotRoadGraphService(repository);
        GeoPoint base = point(121.080681, 31.960337);
        GeoPoint pickup = point(121.074453, 31.960396);

        var route = service.planDrivingRoute(base, pickup);

        assertTrue(route.polyline().isEmpty());
        assertTrue(route.isForbiddenFallback());
        assertFalse(service.isAvailable());
    }

    @Test
    void disconnectedActiveGraphCannotUseAnOsmOrManualCorridor() {
        when(repository.isLoaded()).thenReturn(true);
        DbRoadGraphRouteService dbGraph = mock(DbRoadGraphRouteService.class);
        when(dbGraph.isEnabled()).thenReturn(true);
        when(dbGraph.plan(any(), any())).thenReturn(null);
        LocalPilotRoadGraphService service = new LocalPilotRoadGraphService(repository);
        service.setDbRoadGraphRouteService(dbGraph);

        var route = service.planDrivingRoute(point(121.080681, 31.960337), point(121.074453, 31.960396));

        assertTrue(route.polyline().isEmpty());
        assertTrue(route.isForbiddenFallback());
        assertTrue(service.allRoadSegments().isEmpty());
        assertFalse(service.isAvailable());
    }

    @Test
    void roadHealthAndSnappingUseTheActiveGraphGeometry() {
        DbRoadGraphRouteService dbGraph = mock(DbRoadGraphRouteService.class);
        when(dbGraph.isEnabled()).thenReturn(true);
        when(dbGraph.roadSegments()).thenReturn(List.of(List.of(
                point(121.080, 31.960), point(121.090, 31.960))));
        LocalPilotRoadGraphService service = new LocalPilotRoadGraphService(repository);
        service.setDbRoadGraphRouteService(dbGraph);

        assertTrue(service.isAvailable());
        assertEquals(1, service.segmentCount());
        assertEquals(point(121.085, 31.960), service.snapToRoad(point(121.085, 31.9601)).orElseThrow());
        assertTrue(service.snapToRoad(point(121.085, 31.970)).isEmpty());
    }

    @Test
    void idleAnchorMatchesThePhysicalBase() {
        LocalPilotRoadGraphService service = new LocalPilotRoadGraphService(repository);

        assertEquals(point(121.080681, 31.960337), service.getStationAnchors().get("IDLE01"));
    }

    private static GeoPoint point(double longitude, double latitude) {
        return new GeoPoint(BigDecimal.valueOf(longitude).setScale(6),
                BigDecimal.valueOf(latitude).setScale(6));
    }
}
