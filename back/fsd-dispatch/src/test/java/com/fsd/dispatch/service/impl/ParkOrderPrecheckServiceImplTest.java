package com.fsd.dispatch.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.geo.OrderEndpointResolver;
import com.fsd.dispatch.service.DispatchPauseControlService;
import com.fsd.dispatch.service.MapReleaseService;
import com.fsd.dispatch.service.ParkOrderPrecheckService;
import com.fsd.dispatch.service.ParkOrderPrecheckService.PrecheckCommand;
import com.fsd.dispatch.service.ParkOrderPrecheckService.PrecheckResult;
import com.fsd.dispatch.service.ParkRoutePlannerService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.vo.ParkStationResponse;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * P1-03 统一预检。钉两件事：
 * ① 预检走的是 dryRun 的同一判据，只读且原因码与正式受理一致；
 * ② 提交时若交接点/地图版本在预检后变了，必须拦下来要求重新确认。
 */
class ParkOrderPrecheckServiceImplTest {

    private static final Long PARK_ID = 7L;

    private OrderEndpointResolver resolver;
    private ParkStationService stationService;
    private ParkRoutePlannerService routePlannerService;
    private MapReleaseService mapReleaseService;
    private DispatchPauseControlService dispatchPauseControlService;
    private ParkOrderPrecheckServiceImpl service;

    private static OrderEndpointResolver.Anchor anchor(Long stationId, String nodeCode) {
        return new OrderEndpointResolver.Anchor(stationId, nodeCode,
                new BigDecimal("100"), new BigDecimal("200"), new BigDecimal("42.50"));
    }

    @BeforeEach
    void setUp() {
        resolver = mock(OrderEndpointResolver.class);
        stationService = mock(ParkStationService.class);
        routePlannerService = mock(ParkRoutePlannerService.class);
        mapReleaseService = mock(MapReleaseService.class);
        dispatchPauseControlService = mock(DispatchPauseControlService.class);
        service = new ParkOrderPrecheckServiceImpl(resolver, stationService, routePlannerService,
                mapReleaseService, dispatchPauseControlService);
        when(mapReleaseService.versionString(PARK_ID)).thenReturn("release=MR-1,digest=abcdef012345");
    }

    private static PrecheckCommand coordCommand() {
        return new PrecheckCommand(PARK_ID, null, new BigDecimal("121.0800"), new BigDecimal("31.9600"),
                null, new BigDecimal("121.0810"), new BigDecimal("31.9600"));
    }

    @Test
    void coordinatePrecheckIsReadOnlyAndReturnsTheActualHandoverNode() {
        when(resolver.resolveForAcceptance(any(), any(), any(), any(), any(), any(), any(), eq(true)))
                .thenReturn(new OrderEndpointResolver.Accepted(null, null,
                        anchor(null, "OSM0334"), anchor(null, "OSM0018")));

        PrecheckResult r = service.precheck(coordCommand());

        assertTrue(r.accepted());
        assertEquals("GEO-OSM0334", r.pickupDoor());
        assertEquals("GEO-OSM0018", r.dropoffDoor());
        assertEquals("release=MR-1,digest=abcdef012345", r.mapVersion());
        assertEquals(42.5, r.pickupSnapMeters());
        assertNull(r.reasonCode());
        verify(resolver).resolveForAcceptance(any(), any(), any(), any(), any(), any(), any(), eq(true));
    }

    @Test
    void rejectionCodeIsPropagatedInsteadOfBeingReworded() {
        when(resolver.resolveForAcceptance(any(), any(), any(), any(), any(), any(), any(), eq(true)))
                .thenThrow(new BusinessException("ORDER_ENDPOINT_SNAP_FAILED", "半径内没有可派单节点"));

        PrecheckResult r = service.precheck(coordCommand());

        assertFalse(r.accepted());
        assertEquals("ORDER_ENDPOINT_SNAP_FAILED", r.reasonCode());
        assertEquals("半径内没有可派单节点", r.reasonMessage());
        assertEquals("release=MR-1,digest=abcdef012345", r.mapVersion());
    }

    private static ParkStationResponse station(Long id, String name) {
        return ParkStationResponse.builder()
                .stationId(id).parkId(PARK_ID).stationName(name)
                .serviceHours("08:00-20:00")
                .x(new BigDecimal("100")).y(new BigDecimal("200"))
                .build();
    }

    @Test
    void registeredStationsUseTheSameDirectedReachabilityJudgement() {
        PrecheckCommand cmd = new PrecheckCommand(PARK_ID, 11L, null, null, 12L, null, null);
        when(stationService.requireStation(11L)).thenReturn(station(11L, "园区门市"));
        when(stationService.requireStation(12L)).thenReturn(station(12L, "代发仓"));
        when(routePlannerService.isReachable(eq(PARK_ID), any(), any(), any(), any())).thenReturn(true);

        PrecheckResult r = service.precheck(cmd);

        assertTrue(r.accepted());
        assertEquals("STATION-11", r.pickupDoor());
        assertEquals("STATION-12", r.dropoffDoor());
        assertEquals("08:00-20:00", r.serviceHours());
        assertEquals("园区门市", r.pickupName());
    }

    @Test
    void registeredStationsUnreachableReportTheSameReasonAsSubmission() {
        PrecheckCommand cmd = new PrecheckCommand(PARK_ID, 11L, null, null, 12L, null, null);
        when(stationService.requireStation(11L)).thenReturn(station(11L, "园区门市"));
        when(stationService.requireStation(12L)).thenReturn(station(12L, "代发仓"));
        when(routePlannerService.isReachable(eq(PARK_ID), any(), any(), any(), any())).thenReturn(false);

        PrecheckResult r = service.precheck(cmd);

        assertFalse(r.accepted());
        assertEquals("ORDER_ENDPOINT_UNREACHABLE", r.reasonCode());
    }

    @Test
    void precheckExposesDispatchPauseReasonForTheOrderPage() {
        when(resolver.resolveForAcceptance(any(), any(), any(), any(), any(), any(), any(), eq(true)))
                .thenReturn(new OrderEndpointResolver.Accepted(null, null,
                        anchor(null, "OSM0334"), anchor(null, "OSM0018")));
        when(dispatchPauseControlService.isDispatchPaused(PARK_ID)).thenReturn(true);
        when(dispatchPauseControlService.pauseState(PARK_ID))
                .thenReturn(new DispatchPauseControlService.PauseState(true, "道路管制", "dispatcher", null));

        PrecheckResult r = service.precheck(coordCommand());

        assertTrue(r.accepted());
        assertTrue(r.dispatchPaused());
        assertEquals("道路管制", r.pauseReason());
    }

    @Test
    void submissionWithoutPrecheckFieldsKeepsTheLegacyPath() {
        service.verifySubmission(PARK_ID, "GEO-OSM0334", "GEO-OSM0018", "release=MR-2,digest=zzz",
                null, null, null);
    }

    @Test
    void changedDoorOrMapVersionRequiresReconfirmation() {
        BusinessException ex = assertThrows(BusinessException.class, () ->
                service.verifySubmission(PARK_ID, "GEO-OSM0334", "GEO-OSM0018", "release=MR-2,digest=zzz",
                        "GEO-OSM0335", "GEO-OSM0018", "release=MR-2,digest=zzz"));
        assertEquals("ORDER_ENDPOINT_CHANGED_RECONFIRM", ex.getCode());
        assertTrue(ex.getMessage().contains("取货交接点"));

        BusinessException mapEx = assertThrows(BusinessException.class, () ->
                service.verifySubmission(PARK_ID, "GEO-OSM0334", "GEO-OSM0018", "release=MR-2,digest=zzz",
                        "GEO-OSM0334", "GEO-OSM0018", "release=MR-1,digest=abcdef012345"));
        assertEquals("ORDER_ENDPOINT_CHANGED_RECONFIRM", mapEx.getCode());
        assertTrue(mapEx.getMessage().contains("地图版本"));
    }

    @Test
    void matchingPrecheckResultPasses() {
        service.verifySubmission(PARK_ID, "GEO-OSM0334", "GEO-OSM0018", "release=MR-1,digest=abcdef012345",
                "GEO-OSM0334", "GEO-OSM0018", "release=MR-1,digest=abcdef012345");
    }
}
