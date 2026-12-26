package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.DispatchRouteEntity;
import com.fsd.dispatch.entity.DispatchRouteStationEntity;
import com.fsd.dispatch.entity.DispatchTaskEntity;
import com.fsd.dispatch.entity.StationEntity;
import com.fsd.dispatch.mapper.DispatchRouteMapper;
import com.fsd.dispatch.mapper.DispatchRouteStationMapper;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.dispatch.mapper.StationMapper;
import com.fsd.dispatch.service.DispatchRouteManagementService;
import com.fsd.dispatch.service.DispatchRouteService;
import com.fsd.order.service.OrderQueryService;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DispatchRouteServiceImpl implements DispatchRouteService, DispatchRouteManagementService {

    private static final Set<String> ACTIVE_TASK_STATUSES = Set.of(
            "PENDING", "MANUAL_PENDING", "ASSIGNED", "EXECUTING");

    private final DispatchRouteMapper dispatchRouteMapper;
    private final DispatchRouteStationMapper dispatchRouteStationMapper;
    private final DispatchTaskMapper dispatchTaskMapper;
    private final StationMapper stationMapper;
    private final OrderQueryService orderQueryService;

    public DispatchRouteServiceImpl(DispatchRouteMapper dispatchRouteMapper,
                                    DispatchRouteStationMapper dispatchRouteStationMapper,
                                    DispatchTaskMapper dispatchTaskMapper,
                                    StationMapper stationMapper,
                                    OrderQueryService orderQueryService) {
        this.stationMapper = stationMapper;
        this.dispatchRouteMapper = dispatchRouteMapper;
        this.dispatchRouteStationMapper = dispatchRouteStationMapper;
        this.dispatchTaskMapper = dispatchTaskMapper;
        this.orderQueryService = orderQueryService;
    }

    @Override
    public List<DispatchRouteEntity> listRoutes(Long parkId) {
        LambdaQueryWrapper<DispatchRouteEntity> wrapper = new LambdaQueryWrapper<DispatchRouteEntity>()
                .eq(DispatchRouteEntity::getDeleted, 0)
                .orderByAsc(DispatchRouteEntity::getRouteCode);
        if (parkId != null) {
            wrapper.eq(DispatchRouteEntity::getParkId, parkId);
        }
        return dispatchRouteMapper.selectList(wrapper);
    }

    @Override
    public Optional<DispatchRouteEntity> findRoute(Long routeId) {
        if (routeId == null) {
            return Optional.empty();
        }
        DispatchRouteEntity route = dispatchRouteMapper.selectOne(new LambdaQueryWrapper<DispatchRouteEntity>()
                .eq(DispatchRouteEntity::getId, routeId)
                .eq(DispatchRouteEntity::getDeleted, 0));
        return Optional.ofNullable(route);
    }

    @Override
    public Optional<DispatchRouteEntity> matchRouteByStations(Long parkId, Long pickupStationId, Long dropoffStationId) {
        List<DispatchRouteEntity> routes = listRoutes(parkId).stream()
                .filter(route -> "ACTIVE".equals(route.getStatus()))
                .toList();
        for (DispatchRouteEntity route : routes) {
            List<DispatchRouteStationEntity> stops = listRouteStations(route.getId());
            if (stops.size() < 2) {
                continue;
            }
            Long first = stops.get(0).getStationId();
            Long last = stops.get(stops.size() - 1).getStationId();
            if (Objects.equals(first, pickupStationId) && Objects.equals(last, dropoffStationId)) {
                return Optional.of(route);
            }
        }
        return Optional.empty();
    }

    @Override
    public int countActiveTasksOnRoute(Long routeId) {
        List<Long> orderIds = orderQueryService.orderIdsOnRoute(routeId);
        if (orderIds.isEmpty()) {
            return 0;
        }
        Long count = dispatchTaskMapper.selectCount(new LambdaQueryWrapper<DispatchTaskEntity>()
                .eq(DispatchTaskEntity::getDeleted, 0)
                .in(DispatchTaskEntity::getOrderId, orderIds)
                .in(DispatchTaskEntity::getStatus, ACTIVE_TASK_STATUSES));
        return count == null ? 0 : count.intValue();
    }

    @Override
    public boolean isRouteWithinServiceWindow(DispatchRouteEntity route) {
        if (route == null) {
            return true;
        }
        LocalTime start = route.getServiceStartTime();
        LocalTime end = route.getServiceEndTime();
        if (start == null || end == null) {
            return true;
        }
        LocalTime now = LocalTime.now();
        if (start.isBefore(end) || start.equals(end)) {
            return !now.isBefore(start) && !now.isAfter(end);
        }
        return !now.isBefore(start) || !now.isAfter(end);
    }

    @Override
    public boolean isRouteOccupancyAvailable(DispatchRouteEntity route) {
        if (route == null || route.getMaxConcurrentTasks() == null || route.getMaxConcurrentTasks() <= 0) {
            return true;
        }
        return countActiveTasksOnRoute(route.getId()) < route.getMaxConcurrentTasks();
    }

    public List<DispatchRouteStationEntity> listRouteStations(Long routeId) {
        return dispatchRouteStationMapper.selectList(new LambdaQueryWrapper<DispatchRouteStationEntity>()
                .eq(DispatchRouteStationEntity::getRouteId, routeId)
                .orderByAsc(DispatchRouteStationEntity::getSequenceNo));
    }

    public DispatchRouteEntity requireRoute(Long routeId) {
        return findRoute(routeId).orElseThrow(() ->
                new BusinessException("ROUTE_NOT_FOUND", "线路不存在"));
    }

    @Override
    public List<RouteView> listRouteDetails(Long parkId) {
        return listRoutes(parkId).stream()
                .map(this::toRouteView)
                .toList();
    }

    @Override
    @Transactional
    public RouteView createRoute(RouteCommand command) {
        ensureUniqueRouteCode(command.parkId(), command.routeCode(), null);
        DispatchRouteEntity route = new DispatchRouteEntity();
        applyRouteFields(route, command);
        route.setStatus(resolveStatus(command.status(), "ACTIVE"));
        route.setDeleted(0);
        dispatchRouteMapper.insert(route);
        replaceRouteStations(route.getId(), command.stationIds());
        return toRouteView(route);
    }

    @Override
    @Transactional
    public RouteView updateRoute(Long routeId, RouteCommand command) {
        DispatchRouteEntity route = requireRoute(routeId);
        ensureUniqueRouteCode(command.parkId(), command.routeCode(), routeId);
        applyRouteFields(route, command);
        if (command.status() != null && !command.status().isBlank()) {
            route.setStatus(resolveStatus(command.status(), route.getStatus()));
        }
        dispatchRouteMapper.updateById(route);
        replaceRouteStations(routeId, command.stationIds());
        return toRouteView(route);
    }

    @Override
    @Transactional
    public RouteView toggleRouteStatus(Long routeId) {
        DispatchRouteEntity route = requireRoute(routeId);
        route.setStatus("ACTIVE".equals(route.getStatus()) ? "INACTIVE" : "ACTIVE");
        dispatchRouteMapper.updateById(route);
        return toRouteView(route);
    }

    private void replaceRouteStations(Long routeId, List<Long> stationIds) {
        if (stationIds == null || stationIds.size() < 2) {
            throw new BusinessException("ROUTE_STATIONS_INVALID", "线路至少需要 2 个站点");
        }
        dispatchRouteStationMapper.delete(new LambdaQueryWrapper<DispatchRouteStationEntity>()
                .eq(DispatchRouteStationEntity::getRouteId, routeId));
        int seq = 1;
        for (Long stationId : stationIds) {
            DispatchRouteStationEntity stop = new DispatchRouteStationEntity();
            stop.setRouteId(routeId);
            stop.setStationId(stationId);
            stop.setSequenceNo(seq++);
            dispatchRouteStationMapper.insert(stop);
        }
    }

    private void applyRouteFields(DispatchRouteEntity route, RouteCommand command) {
        route.setParkId(command.parkId());
        route.setRouteCode(command.routeCode().trim());
        route.setRouteName(command.routeName().trim());
        route.setServiceStartTime(command.serviceStartTime());
        route.setServiceEndTime(command.serviceEndTime());
        route.setRequiredVehicleType(command.requiredVehicleType());
        route.setMaxConcurrentTasks(command.maxConcurrentTasks());
        route.setRemark(command.remark());
    }

    private void ensureUniqueRouteCode(Long parkId, String routeCode, Long exceptId) {
        DispatchRouteEntity existing = dispatchRouteMapper.selectOne(new LambdaQueryWrapper<DispatchRouteEntity>()
                .eq(DispatchRouteEntity::getParkId, parkId)
                .eq(DispatchRouteEntity::getRouteCode, routeCode.trim())
                .eq(DispatchRouteEntity::getDeleted, 0));
        if (existing != null && (exceptId == null || !Objects.equals(existing.getId(), exceptId))) {
            throw new BusinessException("ROUTE_CODE_DUPLICATE", "线路编码已存在");
        }
    }

    private String resolveStatus(String status, String fallback) {
        if (status == null || status.isBlank()) {
            return fallback;
        }
        if ("ACTIVE".equals(status) || "INACTIVE".equals(status)) {
            return status;
        }
        throw new BusinessException("ROUTE_STATUS_INVALID", "无效的线路状态");
    }

    private RouteView toRouteView(DispatchRouteEntity route) {
        List<DispatchRouteStationEntity> stops = listRouteStations(route.getId());
        List<Long> stationIds = stops.stream().map(DispatchRouteStationEntity::getStationId).distinct().toList();
        Map<Long, StationEntity> stations = stationIds.isEmpty() ? Map.of()
                : stationMapper.selectBatchIds(stationIds).stream()
                        .collect(Collectors.toMap(StationEntity::getId, Function.identity()));
        List<StopView> views = stops.stream().map(stop -> {
            StationEntity station = stations.get(stop.getStationId());
            return new StopView(stop.getStationId(),
                    station == null ? null : station.getStationCode(),
                    station == null ? null : station.getStationName(),
                    station == null ? null : station.getStationType(),
                    stop.getSequenceNo());
        }).toList();
        return new RouteView(route.getId(), route.getParkId(), route.getRouteCode(), route.getRouteName(),
                route.getStatus(), route.getServiceStartTime(), route.getServiceEndTime(),
                route.getRequiredVehicleType(), route.getMaxConcurrentTasks(), countActiveTasksOnRoute(route.getId()),
                views, route.getRemark(), route.getUpdatedAt());
    }
}
