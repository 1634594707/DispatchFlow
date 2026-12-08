package com.fsd.dispatch.geo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fsd.dispatch.config.ParkPilotProperties;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class ParkGeoTransformServiceTest {

    @Test
    void toGcj02_mapsParkCenterToAnchor() {
        ParkPilotProperties properties = new ParkPilotProperties();
        ParkGeoTransformService service = new ParkGeoTransformService(properties);

        var geo = service.toGcj02(new BigDecimal("600"), new BigDecimal("400"));

        assertTrue(geo.isPresent());
        assertEquals(new BigDecimal("121.080354"), geo.get().longitude());
        assertEquals(new BigDecimal("31.961977"), geo.get().latitude());
    }

    @Test
    void fromGcj02_roundTripsParkCoordinates() {
        ParkPilotProperties properties = new ParkPilotProperties();
        ParkGeoTransformService service = new ParkGeoTransformService(properties);

        var park = service.fromGcj02(new BigDecimal("121.080354"), new BigDecimal("31.961977"));

        assertTrue(park.isPresent());
        assertEquals(0, park.get().x().compareTo(new BigDecimal("600.000000")));
        assertEquals(0, park.get().y().compareTo(new BigDecimal("400.000000")));
    }

    @Test
    void affineTransformMapsSeedRoadNodeInBothDirections() {
        ParkPilotProperties properties = new ParkPilotProperties();
        properties.getGeo().setReferencePoints(List.of(
                reference(40, 40, "121.0532242", "31.9769738"),
                reference(1560, 40, "121.1332486", "31.9769738"),
                reference(40, 1814, "121.0532242", "31.8977147"),
                reference(1560, 1814, "121.1332486", "31.8977147")));
        ParkGeoTransformService service = new ParkGeoTransformService(properties);

        var park = service.fromGcj02(new BigDecimal("121.0742864"), new BigDecimal("31.9596394")).orElseThrow();
        assertEquals(440.0598, park.x().doubleValue(), 0.02);
        assertEquals(427.9833, park.y().doubleValue(), 0.02);

        var geo = service.toGcj02(new BigDecimal("440.0598"), new BigDecimal("427.9833")).orElseThrow();
        assertEquals(121.0742864, geo.longitude().doubleValue(), 0.000001);
        assertEquals(31.9596394, geo.latitude().doubleValue(), 0.000001);
    }

    private static ParkPilotProperties.GeoReferencePoint reference(int x, int y, String lng, String lat) {
        var point = new ParkPilotProperties.GeoReferencePoint();
        point.setX(BigDecimal.valueOf(x));
        point.setY(BigDecimal.valueOf(y));
        point.setLng(new BigDecimal(lng));
        point.setLat(new BigDecimal(lat));
        return point;
    }

}
