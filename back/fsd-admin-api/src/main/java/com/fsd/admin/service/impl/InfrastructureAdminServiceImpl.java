package com.fsd.admin.service.impl;

import com.fsd.admin.dto.AdminBatterySwapCabinetUpsertRequest;
import com.fsd.admin.dto.AdminChargingPileUpsertRequest;
import com.fsd.admin.dto.AdminGeofenceUpdateRequest;
import com.fsd.admin.dto.AdminGeofenceUpsertRequest;
import com.fsd.admin.dto.AdminParkUpsertRequest;
import com.fsd.admin.dto.AdminParkingSlotUpsertRequest;
import com.fsd.admin.dto.AdminRoadNodeUpsertRequest;
import com.fsd.admin.dto.AdminRoadSegmentUpsertRequest;
import com.fsd.admin.dto.AdminStationUpsertRequest;
import com.fsd.admin.service.InfrastructureAdminService;
import com.fsd.admin.vo.AdminBatterySwapCabinetResponse;
import com.fsd.admin.vo.AdminChargingPileResponse;
import com.fsd.admin.vo.AdminGeofenceResponse;
import com.fsd.admin.vo.AdminParkResponse;
import com.fsd.admin.vo.AdminParkingSlotResponse;
import com.fsd.admin.vo.AdminRoadNodeResponse;
import com.fsd.admin.vo.AdminRoadSegmentResponse;
import com.fsd.admin.vo.AdminStationResponse;
import com.fsd.dispatch.service.ParkGeofenceService;
import com.fsd.dispatch.service.ParkManagementService;
import com.fsd.dispatch.service.RoadNetworkManagementService;
import com.fsd.dispatch.service.StationFacilityManagementService;
import com.fsd.dispatch.service.StationFacilityManagementService.BatterySwapCabinetView;
import com.fsd.dispatch.service.StationFacilityManagementService.ChargingPileView;
import com.fsd.dispatch.service.StationFacilityManagementService.ParkingSlotView;
import com.fsd.dispatch.service.StationFacilityManagementService.StationView;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class InfrastructureAdminServiceImpl implements InfrastructureAdminService {

    private final ParkManagementService parkManagementService;
    private final StationFacilityManagementService stationFacilityManagementService;
    private final RoadNetworkManagementService roadNetworkManagementService;
    private final ParkGeofenceService parkGeofenceService;

    public InfrastructureAdminServiceImpl(ParkManagementService parkManagementService,
                                          StationFacilityManagementService stationFacilityManagementService,
                                          RoadNetworkManagementService roadNetworkManagementService,
                                          ParkGeofenceService parkGeofenceService) {
        this.parkManagementService = parkManagementService;
        this.stationFacilityManagementService = stationFacilityManagementService;
        this.roadNetworkManagementService = roadNetworkManagementService;
        this.parkGeofenceService = parkGeofenceService;
    }

    @Override
    public List<AdminParkResponse> listParks() {
        return parkManagementService.listParks().stream()
                .map(this::toParkResponse)
                .toList();
    }

    @Override
    public AdminParkResponse createPark(AdminParkUpsertRequest request) {
        return toParkResponse(parkManagementService.createPark(toParkCommand(request)));
    }

    @Override
    public AdminParkResponse updatePark(Long parkId, AdminParkUpsertRequest request) {
        return toParkResponse(parkManagementService.updatePark(parkId, toParkCommand(request)));
    }

    @Override
    public AdminParkResponse toggleParkStatus(Long parkId) {
        return toParkResponse(parkManagementService.toggleParkStatus(parkId));
    }

    @Override
    public List<AdminStationResponse> listStations(Long parkId) {
        return stationFacilityManagementService.listStations(parkId).stream()
                .map(this::toStationResponse)
                .toList();
    }

    @Override
    public AdminStationResponse createStation(AdminStationUpsertRequest request) {
        return toStationResponse(stationFacilityManagementService.createStation(toStationCommand(request)));
    }

    @Override
    public AdminStationResponse updateStation(Long stationId, AdminStationUpsertRequest request) {
        return toStationResponse(
                stationFacilityManagementService.updateStation(stationId, toStationCommand(request)));
    }

    @Override
    public List<AdminParkingSlotResponse> listParkingSlots(Long parkId) {
        return stationFacilityManagementService.listParkingSlots(parkId).stream()
                .map(this::toParkingSlotResponse)
                .toList();
    }

    @Override
    public AdminParkingSlotResponse createParkingSlot(AdminParkingSlotUpsertRequest request) {
        return toParkingSlotResponse(
                stationFacilityManagementService.createParkingSlot(toParkingSlotCommand(request)));
    }

    @Override
    public AdminParkingSlotResponse updateParkingSlot(Long slotId, AdminParkingSlotUpsertRequest request) {
        return toParkingSlotResponse(
                stationFacilityManagementService.updateParkingSlot(slotId, toParkingSlotCommand(request)));
    }

    @Override
    public List<AdminChargingPileResponse> listChargingPiles(Long parkId) {
        return stationFacilityManagementService.listChargingPiles(parkId).stream()
                .map(this::toChargingPileResponse)
                .toList();
    }

    @Override
    public AdminChargingPileResponse createChargingPile(AdminChargingPileUpsertRequest request) {
        return toChargingPileResponse(
                stationFacilityManagementService.createChargingPile(toChargingPileCommand(request)));
    }

    @Override
    public AdminChargingPileResponse updateChargingPile(Long pileId, AdminChargingPileUpsertRequest request) {
        return toChargingPileResponse(
                stationFacilityManagementService.updateChargingPile(pileId, toChargingPileCommand(request)));
    }

    @Override
    public List<AdminBatterySwapCabinetResponse> listBatterySwapCabinets(Long parkId) {
        return stationFacilityManagementService.listBatterySwapCabinets(parkId).stream()
                .map(this::toBatterySwapCabinetResponse)
                .toList();
    }

    @Override
    public AdminBatterySwapCabinetResponse createBatterySwapCabinet(
            AdminBatterySwapCabinetUpsertRequest request) {
        return toBatterySwapCabinetResponse(
                stationFacilityManagementService.createBatterySwapCabinet(toBatterySwapCabinetCommand(request)));
    }

    @Override
    public AdminBatterySwapCabinetResponse updateBatterySwapCabinet(
            Long cabinetId, AdminBatterySwapCabinetUpsertRequest request) {
        return toBatterySwapCabinetResponse(
                stationFacilityManagementService.updateBatterySwapCabinet(
                        cabinetId,
                        toBatterySwapCabinetCommand(request)));
    }

    @Override
    public void deleteBatterySwapCabinet(Long cabinetId) {
        stationFacilityManagementService.deleteBatterySwapCabinet(cabinetId);
    }

    @Override
    public List<AdminRoadNodeResponse> listRoadNodes(Long parkId) {
        return roadNetworkManagementService.listRoadNodes(parkId).stream()
                .map(this::toRoadNodeResponse)
                .toList();
    }

    @Override
    public AdminRoadNodeResponse createRoadNode(AdminRoadNodeUpsertRequest request) {
        return toRoadNodeResponse(roadNetworkManagementService.createRoadNode(toRoadNodeCommand(request)));
    }

    @Override
    public AdminRoadNodeResponse updateRoadNode(Long nodeId, AdminRoadNodeUpsertRequest request) {
        return toRoadNodeResponse(
                roadNetworkManagementService.updateRoadNode(nodeId, toRoadNodeCommand(request)));
    }

    @Override
    public List<AdminRoadSegmentResponse> listRoadSegments(Long parkId) {
        return roadNetworkManagementService.listRoadSegments(parkId).stream()
                .map(this::toRoadSegmentResponse)
                .toList();
    }

    @Override
    public AdminRoadSegmentResponse createRoadSegment(AdminRoadSegmentUpsertRequest request) {
        return toRoadSegmentResponse(
                roadNetworkManagementService.createRoadSegment(toRoadSegmentCommand(request)));
    }

    @Override
    public AdminRoadSegmentResponse updateRoadSegment(Long segmentId, AdminRoadSegmentUpsertRequest request) {
        return toRoadSegmentResponse(
                roadNetworkManagementService.updateRoadSegment(segmentId, toRoadSegmentCommand(request)));
    }

    @Override
    public AdminRoadSegmentResponse toggleRoadSegmentStatus(Long segmentId) {
        return toRoadSegmentResponse(
                roadNetworkManagementService.toggleRoadSegmentStatus(segmentId));
    }

    @Override
    public List<AdminGeofenceResponse> listGeofences(Long parkId) {
        Map<Long, String> parkNames = parkManagementService.parkNames();
        return parkGeofenceService.listByPark(parkId).stream()
                .map(item -> toGeofenceResponse(item, parkNames.get(item.getParkId())))
                .toList();
    }

    @Override
    @Transactional
    public AdminGeofenceResponse createGeofence(AdminGeofenceUpsertRequest request) {
        String parkName = parkManagementService.requirePark(request.getParkId()).parkName();
        var created = parkGeofenceService.create(
                request.getParkId(),
                request.getFenceCode(),
                request.getFenceName(),
                request.getFenceType(),
                request.getPolygonJson(),
                request.getRemark());
        return toGeofenceResponse(created, parkName);
    }

    @Override
    @Transactional
    public AdminGeofenceResponse updateGeofence(Long geofenceId, AdminGeofenceUpdateRequest request) {
        var updated = parkGeofenceService.update(
                geofenceId,
                request.getFenceName(),
                request.getFenceType(),
                request.getPolygonJson(),
                request.getStatus(),
                request.getRemark());
        String parkName = parkManagementService.requirePark(updated.getParkId()).parkName();
        return toGeofenceResponse(updated, parkName);
    }

    @Override
    @Transactional
    public void deleteGeofence(Long geofenceId) {
        parkGeofenceService.delete(geofenceId);
    }

    private ParkManagementService.UpsertParkCommand toParkCommand(AdminParkUpsertRequest request) {
        return new ParkManagementService.UpsertParkCommand(
                request.getParkCode(),
                request.getParkName(),
                request.getMapWidth(),
                request.getMapHeight(),
                request.getMinZoom(),
                request.getMaxZoom(),
                request.getVehicleSpeedPxPerSecond(),
                request.getStatus(),
                request.getDefaultPark(),
                request.getRemark());
    }

    private StationFacilityManagementService.UpsertStationCommand toStationCommand(
            AdminStationUpsertRequest request) {
        return new StationFacilityManagementService.UpsertStationCommand(
                request.getParkId(),
                request.getStationCode(),
                request.getStationName(),
                request.getStationType(),
                request.getCoordX(),
                request.getCoordY(),
                request.getCoordLng(),
                request.getCoordLat(),
                request.getArea(),
                request.getStatus(),
                request.getSortOrder(),
                request.getCapacityLimit(),
                request.getRemark());
    }

    private StationFacilityManagementService.UpsertParkingSlotCommand toParkingSlotCommand(
            AdminParkingSlotUpsertRequest request) {
        return new StationFacilityManagementService.UpsertParkingSlotCommand(
                request.getParkId(),
                request.getSlotCode(),
                request.getSlotName(),
                request.getSlotType(),
                request.getCoordX(),
                request.getCoordY(),
                request.getStatus(),
                request.getSortOrder(),
                request.getRemark());
    }

    private StationFacilityManagementService.UpsertChargingPileCommand toChargingPileCommand(
            AdminChargingPileUpsertRequest request) {
        return new StationFacilityManagementService.UpsertChargingPileCommand(
                request.getParkId(),
                request.getPileCode(),
                request.getPileName(),
                request.getParkingSlotId(),
                request.getStatus(),
                request.getMaxPowerKw(),
                request.getSortOrder(),
                request.getRemark());
    }

    private StationFacilityManagementService.UpsertBatterySwapCabinetCommand toBatterySwapCabinetCommand(
            AdminBatterySwapCabinetUpsertRequest request) {
        return new StationFacilityManagementService.UpsertBatterySwapCabinetCommand(
                request.getParkId(),
                request.getCabinetCode(),
                request.getCabinetName(),
                request.getCoordX(),
                request.getCoordY(),
                request.getSlotCount(),
                request.getStatus(),
                request.getRemark());
    }

    private RoadNetworkManagementService.UpsertRoadNodeCommand toRoadNodeCommand(
            AdminRoadNodeUpsertRequest request) {
        return new RoadNetworkManagementService.UpsertRoadNodeCommand(
                request.getParkId(),
                request.getNodeCode(),
                request.getCoordX(),
                request.getCoordY(),
                request.getStatus(),
                request.getRemark());
    }

    private RoadNetworkManagementService.UpsertRoadSegmentCommand toRoadSegmentCommand(
            AdminRoadSegmentUpsertRequest request) {
        return new RoadNetworkManagementService.UpsertRoadSegmentCommand(
                request.getParkId(),
                request.getFromNodeCode(),
                request.getToNodeCode(),
                request.getStatus(),
                request.getSpeedLimitKmh(),
                request.getCongestionLevel(),
                request.getRemark());
    }

    private AdminParkResponse toParkResponse(ParkManagementService.ParkView park) {
        return AdminParkResponse.builder()
                .id(park.id())
                .parkCode(park.parkCode())
                .parkName(park.parkName())
                .mapWidth(park.mapWidth())
                .mapHeight(park.mapHeight())
                .minZoom(park.minZoom())
                .maxZoom(park.maxZoom())
                .vehicleSpeedPxPerSecond(park.vehicleSpeedPxPerSecond())
                .status(park.status())
                .defaultPark(park.defaultPark())
                .remark(park.remark())
                .createdAt(park.createdAt())
                .updatedAt(park.updatedAt())
                .build();
    }

    private AdminStationResponse toStationResponse(StationView station) {
        return AdminStationResponse.builder()
                .id(station.id())
                .parkId(station.parkId())
                .parkName(station.parkName())
                .stationCode(station.stationCode())
                .stationName(station.stationName())
                .stationType(station.stationType())
                .coordX(station.coordX())
                .coordY(station.coordY())
                .coordLng(station.coordLng())
                .coordLat(station.coordLat())
                .area(station.area())
                .status(station.status())
                .sortOrder(station.sortOrder())
                .capacityLimit(station.capacityLimit())
                .anchorNodeCode(station.anchorNodeCode())
                .serviceDirection(station.serviceDirection())
                .allowedVehicleTypes(station.allowedVehicleTypes())
                .unreachableReason(station.unreachableReason())
                .unreachableUntil(station.unreachableUntil())
                .remark(station.remark())
                .createdAt(station.createdAt())
                .updatedAt(station.updatedAt())
                .build();
    }

    private AdminParkingSlotResponse toParkingSlotResponse(ParkingSlotView slot) {
        return AdminParkingSlotResponse.builder()
                .id(slot.id())
                .parkId(slot.parkId())
                .parkName(slot.parkName())
                .slotCode(slot.slotCode())
                .slotName(slot.slotName())
                .slotType(slot.slotType())
                .coordX(slot.coordX())
                .coordY(slot.coordY())
                .status(slot.status())
                .occupiedVehicleId(slot.occupiedVehicleId())
                .sortOrder(slot.sortOrder())
                .facingDirection(slot.facingDirection())
                .entryNodeCode(slot.entryNodeCode())
                .exitNodeCode(slot.exitNodeCode())
                .blockingMainRoad(slot.blockingMainRoad())
                .remark(slot.remark())
                .createdAt(slot.createdAt())
                .updatedAt(slot.updatedAt())
                .build();
    }

    private AdminChargingPileResponse toChargingPileResponse(ChargingPileView pile) {
        return AdminChargingPileResponse.builder()
                .id(pile.id())
                .parkId(pile.parkId())
                .parkName(pile.parkName())
                .pileCode(pile.pileCode())
                .pileName(pile.pileName())
                .parkingSlotId(pile.parkingSlotId())
                .parkingSlotCode(pile.parkingSlotCode())
                .status(pile.status())
                .occupiedVehicleId(pile.occupiedVehicleId())
                .maxPowerKw(pile.maxPowerKw())
                .sortOrder(pile.sortOrder())
                .entryNodeCode(pile.entryNodeCode())
                .exitNodeCode(pile.exitNodeCode())
                .plugType(pile.plugType())
                .reservationState(pile.reservationState())
                .estimatedReleaseAt(pile.estimatedReleaseAt())
                .remark(pile.remark())
                .createdAt(pile.createdAt())
                .updatedAt(pile.updatedAt())
                .build();
    }

    private AdminBatterySwapCabinetResponse toBatterySwapCabinetResponse(BatterySwapCabinetView cabinet) {
        return AdminBatterySwapCabinetResponse.builder()
                .id(cabinet.id())
                .parkId(cabinet.parkId())
                .parkName(cabinet.parkName())
                .cabinetCode(cabinet.cabinetCode())
                .cabinetName(cabinet.cabinetName())
                .coordX(cabinet.coordX())
                .coordY(cabinet.coordY())
                .slotCount(cabinet.slotCount())
                .status(cabinet.status())
                .remark(cabinet.remark())
                .createdAt(cabinet.createdAt())
                .updatedAt(cabinet.updatedAt())
                .build();
    }

    private AdminRoadNodeResponse toRoadNodeResponse(RoadNetworkManagementService.RoadNodeView node) {
        return AdminRoadNodeResponse.builder()
                .id(node.id())
                .parkId(node.parkId())
                .parkName(node.parkName())
                .nodeCode(node.nodeCode())
                .coordX(node.coordX())
                .coordY(node.coordY())
                .status(node.status())
                .remark(node.remark())
                .createdAt(node.createdAt())
                .updatedAt(node.updatedAt())
                .build();
    }

    private AdminRoadSegmentResponse toRoadSegmentResponse(
            RoadNetworkManagementService.RoadSegmentView segment) {
        return AdminRoadSegmentResponse.builder()
                .id(segment.id())
                .parkId(segment.parkId())
                .parkName(segment.parkName())
                .fromNodeCode(segment.fromNodeCode())
                .toNodeCode(segment.toNodeCode())
                .status(segment.status())
                .speedLimitKmh(segment.speedLimitKmh())
                .congestionLevel(segment.congestionLevel())
                .widthMeters(segment.widthMeters())
                .roadClass(segment.roadClass())
                .accessState(segment.accessState())
                .polylineGeojson(segment.polylineGeojson())
                .allowedVehicleTypes(segment.allowedVehicleTypes())
                .turnRestriction(segment.turnRestriction())
                .gateCode(segment.gateCode())
                .blockReason(segment.blockReason())
                .blockedFrom(segment.blockedFrom())
                .blockedUntil(segment.blockedUntil())
                .remark(segment.remark())
                .createdAt(segment.createdAt())
                .updatedAt(segment.updatedAt())
                .build();
    }

    private AdminGeofenceResponse toGeofenceResponse(
            com.fsd.dispatch.vo.ParkGeofenceResponse item, String parkName) {
        return AdminGeofenceResponse.builder()
                .id(item.getId())
                .parkId(item.getParkId())
                .parkName(parkName)
                .fenceCode(item.getFenceCode())
                .fenceName(item.getFenceName())
                .fenceType(item.getFenceType())
                .polygon(item.getPolygon())
                .status(item.getStatus())
                .remark(item.getRemark())
                .updatedAt(item.getUpdatedAt())
                .build();
    }
}
