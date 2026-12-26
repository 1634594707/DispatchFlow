package com.fsd.dispatch.service;

import java.util.List;

public interface TrafficManagementService {

    List<SegmentView> getTrafficOverview(Long parkId);

    void refreshCongestion(Long parkId);

    SummaryView getSummary(Long parkId);

    int countAffectedTasksForSegment(Long segmentId);

    SegmentImpactView getSegmentImpact(Long segmentId);

    SegmentView disableSegment(Long segmentId);

    SegmentView downgradeCongestion(Long segmentId);

    List<PauseZoneView> listPauseZones(Long parkId);

    PauseZoneView addPauseZone(Long parkId,
                               double minX,
                               double minY,
                               double maxX,
                               double maxY,
                               String label);

    void clearPauseZones(Long parkId);

    record SegmentView(Long segmentId,
                       String fromNodeCode,
                       String toNodeCode,
                       String status,
                       Integer speedLimitKmh,
                       Integer congestionLevel,
                       int nearbyVehicleCount,
                       int affectedTaskCount) {
    }

    record SummaryView(Long parkId,
                       Integer maxCongestionLevel,
                       Integer highCongestionSegmentCount,
                       Integer pausedZoneCount,
                       Integer disabledSegmentCount) {
    }

    record SegmentImpactView(Long segmentId,
                             Integer affectedTaskCount,
                             Integer unreachableStationCount,
                             List<String> alternativePathHints) {
    }

    record PauseZoneView(double minX, double minY, double maxX, double maxY, String label) {
    }
}
