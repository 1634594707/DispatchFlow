package com.fsd.dispatch.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public interface RoadNetworkManagementService {

    List<RoadNodeView> listRoadNodes(Long parkId);

    RoadNodeView createRoadNode(UpsertRoadNodeCommand command);

    RoadNodeView updateRoadNode(Long nodeId, UpsertRoadNodeCommand command);

    List<RoadSegmentView> listRoadSegments(Long parkId);

    RoadSegmentView createRoadSegment(UpsertRoadSegmentCommand command);

    RoadSegmentView updateRoadSegment(Long segmentId, UpsertRoadSegmentCommand command);

    RoadSegmentView toggleRoadSegmentStatus(Long segmentId);

    record UpsertRoadNodeCommand(Long parkId,
                                 String nodeCode,
                                 BigDecimal coordX,
                                 BigDecimal coordY,
                                 String status,
                                 String remark) {
    }

    record RoadNodeView(Long id,
                        Long parkId,
                        String parkName,
                        String nodeCode,
                        BigDecimal coordX,
                        BigDecimal coordY,
                        String status,
                        String remark,
                        LocalDateTime createdAt,
                        LocalDateTime updatedAt) {
    }

    record UpsertRoadSegmentCommand(Long parkId,
                                    String fromNodeCode,
                                    String toNodeCode,
                                    String status,
                                    Integer speedLimitKmh,
                                    Integer congestionLevel,
                                    String remark) {
    }

    record RoadSegmentView(Long id,
                           Long parkId,
                           String parkName,
                           String fromNodeCode,
                           String toNodeCode,
                           String status,
                           Integer speedLimitKmh,
                           Integer congestionLevel,
                           BigDecimal widthMeters,
                           String roadClass,
                           String accessState,
                           String polylineGeojson,
                           String allowedVehicleTypes,
                           String turnRestriction,
                           String gateCode,
                           String blockReason,
                           LocalDateTime blockedFrom,
                           LocalDateTime blockedUntil,
                           String remark,
                           LocalDateTime createdAt,
                           LocalDateTime updatedAt) {
    }
}
