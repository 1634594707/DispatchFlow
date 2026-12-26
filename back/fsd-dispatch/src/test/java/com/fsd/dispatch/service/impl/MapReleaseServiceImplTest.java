package com.fsd.dispatch.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.BuildingBlockEntity;
import com.fsd.dispatch.entity.MapDataVersionEntity;
import com.fsd.dispatch.entity.ParkEntity;
import com.fsd.dispatch.entity.ParkGeofenceEntity;
import com.fsd.dispatch.entity.RoadNodeEntity;
import com.fsd.dispatch.entity.RoadSegmentEntity;
import com.fsd.dispatch.entity.StationEntity;
import com.fsd.dispatch.mapper.BatterySwapCabinetMapper;
import com.fsd.dispatch.mapper.BuildingBlockMapper;
import com.fsd.dispatch.mapper.ChargingPileMapper;
import com.fsd.dispatch.mapper.MapDataVersionMapper;
import com.fsd.dispatch.mapper.ParkGeofenceMapper;
import com.fsd.dispatch.mapper.ParkMapper;
import com.fsd.dispatch.mapper.RoadNodeMapper;
import com.fsd.dispatch.mapper.RoadSegmentMapper;
import com.fsd.dispatch.mapper.StationMapper;
import com.fsd.dispatch.map.MapContentDigest;
import com.fsd.dispatch.service.MapReleaseService.MapReleaseSnapshot;
import com.fsd.dispatch.service.MapReleaseService.MapReleaseState;
import com.fsd.dispatch.service.ParkRoutePlannerService;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 地图发布/回滚的流程逻辑（P1-01）。不起库：用 mock 的 mapper 把"库里现在是什么"摆出来，
 * 验证三件会出事的事 —— 内容没变时不该发新版本、内容变了必须发新版本、回滚要落到上一版。
 */
class MapReleaseServiceImplTest {

    private RoadNodeMapper nodeMapper;
    private RoadSegmentMapper segmentMapper;
    private ParkGeofenceMapper geofenceMapper;
    private StationMapper stationMapper;
    private BuildingBlockMapper buildingMapper;
    private ChargingPileMapper pileMapper;
    private BatterySwapCabinetMapper cabinetMapper;
    private MapDataVersionMapper versionMapper;
    private ParkMapper parkMapper;
    private ParkRoutePlannerService routePlannerService;
    private MapReleaseServiceImpl service;

    /**
     * MyBatis-Plus 的 LambdaQueryWrapper 要靠 TableInfo 缓存解析实体字段名，容器外不初始化会抛
     * 「can not find lambda cache for this entity」。这不是业务问题，是纯单测环境缺的一步。
     */
    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        for (Class<?> type : new Class<?>[]{RoadNodeEntity.class, RoadSegmentEntity.class,
                ParkGeofenceEntity.class, StationEntity.class, BuildingBlockEntity.class,
                MapDataVersionEntity.class}) {
            TableInfoHelper.initTableInfo(assistant, type);
        }
    }

    @BeforeEach
    void setUp() {
        nodeMapper = mock(RoadNodeMapper.class);
        segmentMapper = mock(RoadSegmentMapper.class);
        geofenceMapper = mock(ParkGeofenceMapper.class);
        stationMapper = mock(StationMapper.class);
        buildingMapper = mock(BuildingBlockMapper.class);
        pileMapper = mock(ChargingPileMapper.class);
        cabinetMapper = mock(BatterySwapCabinetMapper.class);
        versionMapper = mock(MapDataVersionMapper.class);
        parkMapper = mock(ParkMapper.class);
        routePlannerService = mock(ParkRoutePlannerService.class);
        service = new MapReleaseServiceImpl(nodeMapper, segmentMapper, geofenceMapper, stationMapper,
                buildingMapper, pileMapper, cabinetMapper, versionMapper, parkMapper, routePlannerService);

        ParkEntity park = new ParkEntity();
        park.setId(1L);
        park.setDeleted(0);
        when(parkMapper.selectById(1L)).thenReturn(park);
        when(nodeMapper.selectList(any())).thenReturn(nodes());
        when(segmentMapper.selectList(any())).thenReturn(segments());
        when(geofenceMapper.selectList(any())).thenReturn(fences());
        when(stationMapper.selectList(any())).thenReturn(stations());
        when(buildingMapper.selectList(any())).thenReturn(List.<BuildingBlockEntity>of());
        when(pileMapper.selectList(any())).thenReturn(List.of());
        when(cabinetMapper.selectList(any())).thenReturn(List.of());
        when(versionMapper.selectCount(any())).thenReturn(0L);
    }

    private static List<RoadNodeEntity> nodes() {
        RoadNodeEntity n = new RoadNodeEntity();
        n.setNodeCode("OSM0017");
        n.setCoordLng(new BigDecimal("121.080681"));
        n.setCoordLat(new BigDecimal("31.960337"));
        n.setStatus("ACTIVE");
        return List.of(n);
    }

    private static List<RoadSegmentEntity> segments() {
        RoadSegmentEntity s = new RoadSegmentEntity();
        s.setFromNodeCode("OSM0017");
        s.setToNodeCode("OSM0018");
        s.setDirection("BIDIRECTIONAL");
        s.setStatus("ACTIVE");
        return List.of(s);
    }

    private static List<StationEntity> stations() {
        StationEntity t = new StationEntity();
        t.setStationCode("PARK-IDLE-01");
        t.setStationType("GENERAL");
        t.setStatus("ACTIVE");
        t.setCoordLng(new BigDecimal("121.080681"));
        t.setCoordLat(new BigDecimal("31.960337"));
        return List.of(t);
    }

    private static List<ParkGeofenceEntity> fences() {
        ParkGeofenceEntity g = new ParkGeofenceEntity();
        g.setFenceCode("PARK-ZONE-SVC-01");
        g.setFenceType("BOUNDARY");
        g.setStatus("ACTIVE");
        g.setPolygonJson("[[121.08,31.96],[121.09,31.96],[121.09,31.97]]");
        return List.of(g);
    }

    private static MapDataVersionEntity version(Long id, String code, String digest, int active,
                                                LocalDateTime publishedAt) {
        MapDataVersionEntity v = new MapDataVersionEntity();
        v.setId(id);
        v.setParkId(1L);
        v.setVersionCode(code);
        v.setChecksum(digest);
        v.setIsActive(active);
        v.setPublishedAt(publishedAt);
        v.setDeleted(0);
        v.setRoadNodeCount(1);
        v.setRoadSegmentCount(1);
        return v;
    }

    private String currentDigest() {
        return service.preview(1L).sha256();
    }

    @Test
    void historyAndActiveReleasePreserveVersionFieldsAndNullCounts() {
        MapDataVersionEntity version = version(9L, "MR-20261207000000", "bbb", 1, LocalDateTime.now());
        version.setVersionLabel("v1");
        version.setStationCount(4);
        version.setChargingPileCount(2);
        version.setDigestScope(MapContentDigest.SCOPE);
        when(versionMapper.selectList(any())).thenReturn(List.of(version));
        when(versionMapper.selectOne(any())).thenReturn(version);

        var history = service.history(1L);
        var json = new ObjectMapper().findAndRegisterModules();
        assertEquals(json.valueToTree(version), json.valueToTree(history.getFirst()));
        assertEquals(history.getFirst(), service.activeRelease(1L).orElseThrow());
        assertTrue(service.history(null).isEmpty());
    }

    @Test
    void firstPublishCreatesAnActiveVersionWithComputedDigest() {
        when(versionMapper.selectOne(any())).thenReturn(null);

        MapReleaseSnapshot snapshot = service.publish(1L, "ops", "首版", "初版基线");

        assertTrue(snapshot.created());
        ArgumentCaptor<MapDataVersionEntity> captor = ArgumentCaptor.forClass(MapDataVersionEntity.class);
        verify(versionMapper).insert(captor.capture());
        MapDataVersionEntity saved = captor.getValue();
        assertEquals(1, saved.getIsActive());
        assertEquals(currentDigest(), saved.getChecksum());
        assertEquals(MapContentDigest.SCOPE, saved.getDigestScope());
        assertEquals(1, saved.getGeofenceCount());
        assertEquals("ops", saved.getPublishedBy());
        assertTrue(saved.getVersionCode().startsWith("MR-"), saved.getVersionCode());
        verify(routePlannerService).invalidateGraphCache();
    }

    @Test
    void publishingUnchangedContentDoesNotCreateANewVersion() {
        String digest = currentDigest();
        when(versionMapper.selectOne(any()))
                .thenReturn(version(7L, "MR-20261201000000", digest, 1, LocalDateTime.now()));

        MapReleaseSnapshot snapshot = service.publish(1L, "ops", null, null);

        assertFalse(snapshot.created(), "内容没变还发新版本，回滚会滚到一份一模一样的图");
        assertEquals(7L, snapshot.id());
        verify(versionMapper, never()).insert(any(MapDataVersionEntity.class));
    }

    @Test
    void changingOneRoadDirectionForcesANewVersion() {
        String before = currentDigest();
        when(versionMapper.selectOne(any()))
                .thenReturn(version(7L, "MR-20261201000000", before, 1, LocalDateTime.now()));
        // 双向改单向：节点数、边数都不变，只有摘要会变
        RoadSegmentEntity oneWay = segments().get(0);
        oneWay.setDirection("FORWARD");
        when(segmentMapper.selectList(any())).thenReturn(List.of(oneWay));

        MapReleaseSnapshot snapshot = service.publish(1L, "ops", null, "改单行");

        assertTrue(snapshot.created());
        assertTrue(!before.equals(snapshot.digest()));
        verify(versionMapper).insert(any(MapDataVersionEntity.class));
    }

    @Test
    void rollbackActivatesThePreviousVersion() {
        LocalDateTime t0 = LocalDateTime.now().minusDays(1);
        MapDataVersionEntity active = version(9L, "MR-20261207000000", "bbb", 1, t0.plusHours(5));
        MapDataVersionEntity previous = version(8L, "MR-20261206000000", "aaa", 0, t0);
        when(versionMapper.selectOne(any())).thenReturn(active).thenReturn(previous);

        MapReleaseSnapshot snapshot = service.rollback(1L, "ops");

        assertEquals(8L, snapshot.id());
        assertEquals(1, previous.getIsActive());
        verify(versionMapper).updateById(previous);
        verify(routePlannerService).invalidateGraphCache();
    }

    @Test
    void rollbackWithoutPreviousVersionFails() {
        when(versionMapper.selectOne(any()))
                .thenReturn(version(9L, "MR-20261207000000", "bbb", 1, LocalDateTime.now()))
                .thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.rollback(1L, "ops"));

        assertEquals("MAP_RELEASE_NO_PREVIOUS", ex.getCode());
        verify(versionMapper, never()).updateById(any(MapDataVersionEntity.class));
    }

    @Test
    void stateReportsMissingReasonWhenNothingPublished() {
        when(versionMapper.selectOne(any())).thenReturn(null);

        MapReleaseState state = service.state(1L);

        assertFalse(state.published());
        assertEquals("MAP_RELEASE_MISSING", state.reasonCode());
        assertNull(service.versionString(1L));
    }

    @Test
    void stateExposesTheActiveDigestForMultiInstanceConsistency() {
        when(versionMapper.selectOne(any()))
                .thenReturn(version(3L, "MR-20261207000000", "abcdef0123456789", 1, LocalDateTime.now()));

        MapReleaseState state = service.state(1L);

        assertTrue(state.published());
        assertEquals("MR-20261207000000", state.versionCode());
        assertEquals("release=MR-20261207000000,digest=abcdef012345", service.versionString(1L));
    }

    @Test
    void previewDoesNotWriteAnything() {
        MapContentDigest.Result r = service.preview(1L);

        assertTrue(r.sha256().matches("[0-9a-f]{64}"));
        verify(versionMapper, never()).insert(any(MapDataVersionEntity.class));
        verify(versionMapper, never()).selectOne(any());
    }
}
