package com.fsd.dispatch.service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public interface VehicleRouteContextService {

    RouteContext latest(Long vehicleId, Long parkId, String linkMode, BigDecimal longitude, BigDecimal latitude);

    record RouteContext(String routeAuditRouteId,
                        String routeMapVersion,
                        BigDecimal routeDeviationMeters,
                        LocalDateTime routeExecutedAt,
                        String currentRoadNodeCode) {
    }
}
