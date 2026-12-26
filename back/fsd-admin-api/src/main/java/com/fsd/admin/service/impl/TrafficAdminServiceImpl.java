package com.fsd.admin.service.impl;

import com.fsd.admin.dto.AdminTrafficPauseZoneRequest;
import com.fsd.admin.service.TrafficAdminService;
import com.fsd.admin.vo.AdminTrafficPauseZoneResponse;
import com.fsd.admin.vo.AdminTrafficSegmentImpactResponse;
import com.fsd.admin.vo.AdminTrafficSegmentResponse;
import com.fsd.admin.vo.AdminTrafficSummaryResponse;
import com.fsd.dispatch.service.TrafficManagementService;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class TrafficAdminServiceImpl implements TrafficAdminService {

    private final TrafficManagementService trafficManagementService;

    public TrafficAdminServiceImpl(TrafficManagementService trafficManagementService) {
        this.trafficManagementService = trafficManagementService;
    }

    @Override
    public List<AdminTrafficSegmentResponse> getTrafficOverview(Long parkId) {
        return trafficManagementService.getTrafficOverview(parkId).stream()
                .map(this::toSegmentResponse)
                .toList();
    }

    @Override
    public void refreshCongestion(Long parkId) {
        trafficManagementService.refreshCongestion(parkId);
    }

    @Override
    public AdminTrafficSummaryResponse getSummary(Long parkId) {
        TrafficManagementService.SummaryView summary = trafficManagementService.getSummary(parkId);
        return AdminTrafficSummaryResponse.builder()
                .parkId(summary.parkId())
                .maxCongestionLevel(summary.maxCongestionLevel())
                .highCongestionSegmentCount(summary.highCongestionSegmentCount())
                .pausedZoneCount(summary.pausedZoneCount())
                .disabledSegmentCount(summary.disabledSegmentCount())
                .build();
    }

    @Override
    public int countAffectedTasksForSegment(Long segmentId) {
        return trafficManagementService.countAffectedTasksForSegment(segmentId);
    }

    @Override
    public AdminTrafficSegmentImpactResponse getSegmentImpact(Long segmentId) {
        TrafficManagementService.SegmentImpactView impact = trafficManagementService.getSegmentImpact(segmentId);
        return AdminTrafficSegmentImpactResponse.builder()
                .segmentId(impact.segmentId())
                .affectedTaskCount(impact.affectedTaskCount())
                .unreachableStationCount(impact.unreachableStationCount())
                .alternativePathHints(impact.alternativePathHints())
                .build();
    }

    @Override
    public AdminTrafficSegmentResponse disableSegment(Long segmentId) {
        return toSegmentResponse(trafficManagementService.disableSegment(segmentId));
    }

    @Override
    public AdminTrafficSegmentResponse downgradeCongestion(Long segmentId) {
        return toSegmentResponse(trafficManagementService.downgradeCongestion(segmentId));
    }

    @Override
    public List<AdminTrafficPauseZoneResponse> listPauseZones(Long parkId) {
        return trafficManagementService.listPauseZones(parkId).stream()
                .map(this::toPauseZoneResponse)
                .toList();
    }

    @Override
    public AdminTrafficPauseZoneResponse addPauseZone(AdminTrafficPauseZoneRequest request) {
        TrafficManagementService.PauseZoneView zone = trafficManagementService.addPauseZone(
                request.getParkId(),
                request.getMinX(),
                request.getMinY(),
                request.getMaxX(),
                request.getMaxY(),
                request.getLabel());
        return toPauseZoneResponse(zone);
    }

    @Override
    public void clearPauseZones(Long parkId) {
        trafficManagementService.clearPauseZones(parkId);
    }

    private AdminTrafficSegmentResponse toSegmentResponse(TrafficManagementService.SegmentView segment) {
        return AdminTrafficSegmentResponse.builder()
                .segmentId(segment.segmentId())
                .fromNodeCode(segment.fromNodeCode())
                .toNodeCode(segment.toNodeCode())
                .status(segment.status())
                .speedLimitKmh(segment.speedLimitKmh())
                .congestionLevel(segment.congestionLevel())
                .nearbyVehicleCount(segment.nearbyVehicleCount())
                .affectedTaskCount(segment.affectedTaskCount())
                .build();
    }

    private AdminTrafficPauseZoneResponse toPauseZoneResponse(TrafficManagementService.PauseZoneView zone) {
        return AdminTrafficPauseZoneResponse.builder()
                .minX(zone.minX())
                .minY(zone.minY())
                .maxX(zone.maxX())
                .maxY(zone.maxY())
                .label(zone.label())
                .build();
    }
}
