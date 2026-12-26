package com.fsd.dispatch.service;

import com.fsd.dispatch.fleet.model.FleetTrajectoryPoint;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public interface FleetTelemetryPersistenceService {

    record RecordedPoint(LocalDateTime recordedAt, BigDecimal x, BigDecimal y, Integer soc) {}

    List<RecordedPoint> history(Long vehicleId, LocalDateTime start, LocalDateTime end);

    void persistPoint(Long vehicleId, Long parkId, BigDecimal x, BigDecimal y, Integer soc, LocalDateTime recordedAt);

    void persistFromTrajectory(Long vehicleId, Long parkId, FleetTrajectoryPoint point, LocalDateTime recordedAt);
}
