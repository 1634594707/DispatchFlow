package com.fsd.admin.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.fsd.admin.service.AnalyticsAdminService;
import com.fsd.admin.vo.AdminAnalyticsDailySummaryResponse;
import com.fsd.admin.vo.AdminAnalyticsEfficiencyResponse;
import com.fsd.admin.vo.AdminAnalyticsEnergyForecastResponse;
import com.fsd.admin.vo.AdminAnalyticsExceptionResponse;
import com.fsd.admin.vo.AdminAssistantDecisionExplanationResponse;
import com.fsd.dispatch.service.DispatchAssistantSnapshotService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * P2-1 只读调度助手的闸门：简报四源同口径复用、决策解释确定性生成（漏斗/winner/分量/影子/
 * 失败原因人话）、无快照时明确报错——以及"只读"这条边界本身：服务没有写方法可暴露。
 */
@ExtendWith(MockitoExtension.class)
class DispatchAssistantServiceImplTest {

    @Mock
    private AnalyticsAdminService analyticsAdminService;
    @Mock
    private DispatchAssistantSnapshotService snapshotService;

    private DispatchAssistantServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new DispatchAssistantServiceImpl(analyticsAdminService, snapshotService);
    }

    @Test
    @DisplayName("简报复用分析服务同口径：调度指标/预测可用性/快照近貌/异常类型")
    void briefingReusesAnalyticsSemantics() {
        var metrics = AdminAnalyticsEfficiencyResponse.DispatchMetrics.builder()
                .availableVehicles(12L).pendingOrders(3L).supplyDemandRatio(4D).build();
        var efficiency = AdminAnalyticsEfficiencyResponse.builder()
                .dispatchMetrics(metrics).build();
        var exceptions = AdminAnalyticsExceptionResponse.builder()
                .typeDistribution(List.of()).build();
        when(analyticsAdminService.getEfficiency(Mockito.anyString(), Mockito.any())).thenReturn(efficiency);
        when(analyticsAdminService.getExceptionAnalysis(Mockito.anyString(), Mockito.any()))
                .thenReturn(exceptions);
        var forecast = AdminAnalyticsEnergyForecastResponse.builder()
                .enabled(true).anyData(true).stationCount(13).build();
        when(analyticsAdminService.getEnergyForecast(Mockito.any(LocalDate.class), Mockito.any()))
                .thenReturn(forecast);
        when(snapshotService.snapshotStats(100)).thenReturn(
                new DispatchAssistantSnapshotService.SnapshotStats(1, 9D, 1D, 1));

        var briefing = service.getBriefing("week", null);

        assertEquals(12L, briefing.getDispatchMetrics().getAvailableVehicles());
        assertTrue(briefing.getForecast().isEnabled());
        assertEquals(13, briefing.getForecast().getStationCount());
        assertEquals(1, briefing.getSnapshotStats().getSampled());
        assertEquals(9D, briefing.getSnapshotStats().getMeanCandidateTotal(), 1e-9);
        assertEquals(1.0D, briefing.getSnapshotStats().getShadowAgreedRate(), 1e-9);
    }

    @Test
    @DisplayName("决策解释：漏斗/winner/分差/影子/失败原因人话全由快照确定性生成")
    void explanationIsDeterministicFromSnapshot() {
        DispatchAssistantSnapshotService.SnapshotView snapshot = snapshot(20, 12, 1L, 1);
        when(snapshotService.latestByOrder(42L)).thenReturn(new DispatchAssistantSnapshotService.SnapshotView(
                snapshot.orderId(), "OD-1", "RULE", snapshot.policyVersion(), null,
                snapshot.candidateTotal(), snapshot.freshTelemetryCount(), snapshot.socEligibleCount(),
                snapshot.socChainEligibleCount(), snapshot.reachableCount(), snapshot.candidateEvaluated(),
                "SIM-7", new BigDecimal("101.5"), new BigDecimal("110"), new BigDecimal("8.5"), 1,
                "[{\"vehicleCode\":\"SIM-7\",\"total\":101.5,\"distance\":100,"
                        + "\"socMargin\":1.5,\"pluggedBonus\":0,\"idleBonus\":0,\"forecastPenalty\":0}]",
                "FORECAST", 1, null, snapshot.generatedAt()));

        AdminAssistantDecisionExplanationResponse response = service.explainDecision(42L);

        assertEquals("SIM-7", response.getWinnerVehicleCode());
        assertNull(response.getFailReason(), "成功单没有失败原因");
        assertNull(response.getFailReasonText());
        assertTrue(response.getExplanation().contains("本单派给 SIM-7"));
        assertTrue(response.getExplanation().contains("漏斗：候选 20"));
        assertTrue(response.getExplanation().contains("次优分差 8.5"));
        assertTrue(response.getExplanation().contains("影子对照（FORECAST）：top-1 一致"));
        assertEquals(1, response.getTopCandidates().size());
        assertNotNull(response.getShadow());
        assertTrue(response.getShadow().getAgreed());
    }

    @Test
    @DisplayName("失败单：failReason 映射人话、无 winner 不报 NPE、负分差注明 MAPF 语义")
    void failureAndNegativeGapAreExplained() {
        DispatchAssistantSnapshotService.SnapshotView failed = snapshot(0, null, null, null);
        when(snapshotService.latestByOrder(7L)).thenReturn(new DispatchAssistantSnapshotService.SnapshotView(
                failed.orderId(), failed.orderNo(), failed.policyId(), failed.policyVersion(),
                "NO_VEHICLE", failed.candidateTotal(), failed.freshTelemetryCount(),
                failed.socEligibleCount(), failed.socChainEligibleCount(), failed.reachableCount(),
                failed.candidateEvaluated(), null, null, null, null, null, null, null, null, null,
                failed.generatedAt()));
        AdminAssistantDecisionExplanationResponse response = service.explainDecision(7L);
        assertEquals("NO_VEHICLE", response.getFailReason());
        assertTrue(response.getExplanation().contains("本单未完成派车"));
        assertNull(response.getWinnerVehicleCode());

        DispatchAssistantSnapshotService.SnapshotView mapf = snapshot(5, 3, 1L, null);
        when(snapshotService.latestByOrder(8L)).thenReturn(new DispatchAssistantSnapshotService.SnapshotView(
                mapf.orderId(), mapf.orderNo(), mapf.policyId(), mapf.policyVersion(), null,
                mapf.candidateTotal(), mapf.freshTelemetryCount(), mapf.socEligibleCount(),
                mapf.socChainEligibleCount(), mapf.reachableCount(), mapf.candidateEvaluated(),
                "SIM-9", new BigDecimal("105"), new BigDecimal("99"), new BigDecimal("-6"), null,
                null, null, null, null, mapf.generatedAt()));
        AdminAssistantDecisionExplanationResponse mapfResponse = service.explainDecision(8L);
        assertTrue(mapfResponse.getExplanation().contains("MAPF"), "负分差必须讲清是 MAPF 有意为之");
    }

    @Test
    @DisplayName("无快照的订单：明确报错而不是编一段解释")
    void missingSnapshotFailsClearly() {
        when(snapshotService.latestByOrder(99L))
                .thenThrow(new com.fsd.common.exception.BusinessException(
                        "ASSISTANT_SNAPSHOT_NOT_FOUND", "该订单没有决策快照"));
        assertThrows(com.fsd.common.exception.BusinessException.class, () -> service.explainDecision(99L));
    }

    private DispatchAssistantSnapshotService.SnapshotView snapshot(int candidateTotal, Integer fresh,
                                                                   Long winnerId, Integer shadowAgreed) {
        return new DispatchAssistantSnapshotService.SnapshotView(
                42L, "OD-42", "RULE", "rule-v1", null,
                candidateTotal, fresh, fresh, fresh, fresh, fresh,
                null, null, null, null, null, null,
                shadowAgreed == null ? null : "FORECAST", shadowAgreed, null, LocalDateTime.now());
    }
}
