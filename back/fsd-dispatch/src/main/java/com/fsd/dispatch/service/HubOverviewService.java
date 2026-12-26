package com.fsd.dispatch.service;

import java.util.List;

public interface HubOverviewService {

    Overview getHubOverview(Long parkId);

    record Overview(List<HubStatus> hubs, List<QueuedTask> queuedTasks) {}

    record HubStatus(Long stationId, String stationCode, String stationName, String stationType,
                     Integer capacityLimit, int occupancy, boolean full) {}

    record QueuedTask(Long taskId, String taskNo, Long orderId, String status,
                      Long hubStationId, String hubStationName, boolean capacityAvailable) {}
}
