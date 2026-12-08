package com.fsd.dispatch.map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fsd.dispatch.entity.ChargingPileEntity;
import com.fsd.dispatch.entity.ParkGeofenceEntity;
import com.fsd.dispatch.entity.RoadNodeEntity;
import com.fsd.dispatch.entity.RoadSegmentEntity;
import com.fsd.dispatch.entity.StationEntity;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 地图内容摘要（P1-01）。这组测试盯的是"改了方向却还是同一版"那个缺陷：
 * 摘要必须对方向、坐标、状态、时段这些**用户能感知的字段**敏感，对主键与时间戳不敏感。
 */
class MapContentDigestTest {

    private static RoadNodeEntity node(String code, String lng, String lat) {
        RoadNodeEntity n = new RoadNodeEntity();
        n.setId(1L);
        n.setNodeCode(code);
        n.setCoordLng(new BigDecimal(lng));
        n.setCoordLat(new BigDecimal(lat));
        n.setStatus("ACTIVE");
        return n;
    }

    private static RoadSegmentEntity seg(String from, String to, String direction) {
        RoadSegmentEntity s = new RoadSegmentEntity();
        s.setFromNodeCode(from);
        s.setToNodeCode(to);
        s.setDirection(direction);
        s.setStatus("ACTIVE");
        s.setSpeedLimitKmh(20);
        s.setRoadClass("PARK_ROAD");
        s.setAccessState("DRIVABLE");
        return s;
    }

    private static StationEntity station(String code, String lng, String lat, String hours) {
        StationEntity t = new StationEntity();
        t.setStationCode(code);
        t.setStationType("DROPOFF");
        t.setStatus("ACTIVE");
        t.setCoordLng(new BigDecimal(lng));
        t.setCoordLat(new BigDecimal(lat));
        t.setServiceHours(hours);
        return t;
    }

    private static ParkGeofenceEntity fence(String code, String polygon) {
        ParkGeofenceEntity g = new ParkGeofenceEntity();
        g.setFenceCode(code);
        g.setFenceType("BOUNDARY");
        g.setStatus("ACTIVE");
        g.setPolygonJson(polygon);
        return g;
    }

    private static List<RoadNodeEntity> nodes() {
        return List.of(node("OSM0017", "121.080681", "31.960337"), node("OSM0018", "121.082150", "31.959850"));
    }

    private static List<RoadSegmentEntity> segments() {
        return List.of(seg("OSM0017", "OSM0018", "BIDIRECTIONAL"));
    }

    private static List<StationEntity> stations() {
        return List.of(station("PARK-IDLE-01", "121.080681", "31.960337", "24h"));
    }

    private static List<ParkGeofenceEntity> fences() {
        return List.of(fence("PARK-ZONE-SVC-01", "[[121.08,31.96],[121.09,31.96],[121.09,31.97]]"));
    }

    private MapContentDigest.Result digest(List<RoadNodeEntity> n,
                                           List<RoadSegmentEntity> s,
                                           List<StationEntity> t,
                                           List<ParkGeofenceEntity> g) {
        return MapContentDigest.of(n, s, g, t, List.of());
    }

    @Test
    void sameContentGivesSameDigest() {
        assertEquals(digest(nodes(), segments(), stations(), fences()).sha256(),
                digest(nodes(), segments(), stations(), fences()).sha256());
    }

    @Test
    void inputOrderDoesNotMatter() {
        List<RoadNodeEntity> shuffled = new ArrayList<>(nodes());
        Collections.reverse(shuffled);
        assertEquals(digest(nodes(), segments(), stations(), fences()).sha256(),
                digest(shuffled, segments(), stations(), fences()).sha256(),
                "摘要必须按业务键排序后计算，否则换个查询顺序就变成新版本");
    }

    @Test
    void changingRoadDirectionChangesDigest() {
        List<RoadSegmentEntity> oneWay = List.of(seg("OSM0017", "OSM0018", "FORWARD"));
        assertNotEquals(digest(nodes(), segments(), stations(), fences()).sha256(),
                digest(nodes(), oneWay, stations(), fences()).sha256(),
                "把双向改单向必须产生不同摘要 —— 这正是旧版本串 nodes=,edges= 抓不到的那一类改动");
    }

    @Test
    void movingADoorCoordinateChangesDigest() {
        List<StationEntity> moved = List.of(station("PARK-IDLE-01", "121.080690", "31.960337", "24h"));
        assertNotEquals(digest(nodes(), segments(), stations(), fences()).sha256(),
                digest(nodes(), segments(), moved, fences()).sha256());
    }

    @Test
    void changingServiceHoursChangesDigest() {
        List<StationEntity> other = List.of(station("PARK-IDLE-01", "121.080681", "31.960337", "06:00-22:00"));
        assertNotEquals(digest(nodes(), segments(), stations(), fences()).sha256(),
                digest(nodes(), segments(), other, fences()).sha256());
    }

    @Test
    void changingGeofenceGeometryChangesDigest() {
        List<ParkGeofenceEntity> wider = List.of(
                fence("PARK-ZONE-SVC-01", "[[121.08,31.96],[121.10,31.96],[121.10,31.97]]"));
        assertNotEquals(digest(nodes(), segments(), stations(), fences()).sha256(),
                digest(nodes(), segments(), stations(), wider).sha256());
    }

    @Test
    void trailingZerosAreNotAContentChange() {
        // 同一个点写成 121.0806810 不该产生新版本：库里 numeric 列读回来的 scale 会变。
        List<RoadNodeEntity> scaled = List.of(
                node("OSM0017", "121.0806810", "31.96033700"),
                node("OSM0018", "121.0821500", "31.9598500"));
        assertEquals(digest(nodes(), segments(), stations(), fences()).sha256(),
                digest(scaled, segments(), stations(), fences()).sha256());
    }

    @Test
    void countsAreReportedAlongsideTheDigest() {
        MapContentDigest.Result r = digest(nodes(), segments(), stations(), fences());
        assertEquals(2, r.nodeCount());
        assertEquals(1, r.segmentCount());
        assertEquals(1, r.stationCount());
        assertEquals(1, r.geofenceCount());
        assertEquals(0, r.buildingCount());
        assertEquals(0, r.chargingPileCount());
        assertEquals(0, r.swapCabinetCount());
        assertEquals(12, r.shortDigest().length());
        assertTrue(r.sha256().matches("[0-9a-f]{64}"));
    }

    private static ChargingPileEntity pile(String status, Long occupied) {
        ChargingPileEntity p = new ChargingPileEntity();
        p.setPileCode("PARK-CHG-01-P1");
        p.setStatus(status);
        p.setOccupiedVehicleId(occupied);
        p.setMaxPowerKw(new BigDecimal("60.0"));
        p.setEntryNodeCode("OSM0017");
        p.setExitNodeCode("OSM0017");
        return p;
    }

    @Test
    void changingAFacilityStatusChangesDigest() {
        String free = MapContentDigest.of(nodes(), segments(), fences(), stations(), List.of(),
                List.of(pile("ACTIVE", null)), List.of()).sha256();
        String stopped = MapContentDigest.of(nodes(), segments(), fences(), stations(), List.of(),
                List.of(pile("INACTIVE", null)), List.of()).sha256();
        assertNotEquals(free, stopped, "桩停用属于地图内容变化（运营要知道哪个桩不能用）");
    }

    @Test
    void runtimeOccupancyIsNotPartOfTheDigest() {
        // occupiedVehicleId 是"此刻谁在充"，不是地图内容。算进来会让每接一单就产生一个新版本。
        String idle = MapContentDigest.of(nodes(), segments(), fences(), stations(), List.of(),
                List.of(pile("ACTIVE", null)), List.of()).sha256();
        String busy = MapContentDigest.of(nodes(), segments(), fences(), stations(), List.of(),
                List.of(pile("ACTIVE", 99L)), List.of()).sha256();
        assertEquals(idle, busy);
    }

    @Test
    void nullListsAreTreatedAsEmpty() {
        MapContentDigest.Result r = MapContentDigest.of(null, null, null, null, null);
        assertEquals(0, r.nodeCount());
        assertEquals(64, r.sha256().length());
    }

    @Test
    void parallelSegmentsDoNotMakeTheDigestOrderDependent() {
        // 线上实测踩到：同 (from,to) 存在多条平行路段，DB 不带 ORDER BY 时返回顺序会变，
        // 只按业务键排序会让预览与发布算出两个不同摘要。
        RoadSegmentEntity a = seg("OSM0017", "OSM0018", "FORWARD");
        a.setRoadClass("PARK_ROAD");
        RoadSegmentEntity b = seg("OSM0017", "OSM0018", "REVERSE");
        b.setRoadClass("SERVICE_ROAD");
        String first = MapContentDigest.of(nodes(), List.of(a, b), fences(), stations(), List.of(), null, null).sha256();
        String second = MapContentDigest.of(nodes(), List.of(b, a), fences(), stations(), List.of(), null, null).sha256();
        assertEquals(first, second, "同一批内容换个查询顺序不该产生新版本");
    }
}
