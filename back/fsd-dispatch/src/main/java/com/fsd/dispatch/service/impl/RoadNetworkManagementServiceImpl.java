package com.fsd.dispatch.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.entity.RoadNodeEntity;
import com.fsd.dispatch.entity.RoadSegmentEntity;
import com.fsd.dispatch.mapper.RoadNodeMapper;
import com.fsd.dispatch.mapper.RoadSegmentMapper;
import com.fsd.dispatch.service.ParkManagementService;
import com.fsd.dispatch.service.RoadNetworkManagementService;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoadNetworkManagementServiceImpl implements RoadNetworkManagementService {

    private static final String ROAD_ACTIVE = "ACTIVE";
    private static final String ROAD_DISABLED = "DISABLED";

    private final ParkManagementService parkManagementService;
    private final RoadNodeMapper roadNodeMapper;
    private final RoadSegmentMapper roadSegmentMapper;

    public RoadNetworkManagementServiceImpl(ParkManagementService parkManagementService,
                                            RoadNodeMapper roadNodeMapper,
                                            RoadSegmentMapper roadSegmentMapper) {
        this.parkManagementService = parkManagementService;
        this.roadNodeMapper = roadNodeMapper;
        this.roadSegmentMapper = roadSegmentMapper;
    }

    @Override
    public List<RoadNodeView> listRoadNodes(Long parkId) {
        Map<Long, String> parkNames = parkManagementService.parkNames();
        LambdaQueryWrapper<RoadNodeEntity> wrapper = new LambdaQueryWrapper<RoadNodeEntity>()
                .eq(RoadNodeEntity::getDeleted, 0)
                .orderByAsc(RoadNodeEntity::getNodeCode);
        if (parkId != null) {
            wrapper.eq(RoadNodeEntity::getParkId, parkId);
        }
        return roadNodeMapper.selectList(wrapper).stream()
                .map(node -> toRoadNodeView(node, parkNames.get(node.getParkId())))
                .toList();
    }

    @Override
    @Transactional
    public RoadNodeView createRoadNode(UpsertRoadNodeCommand command) {
        String parkName = parkManagementService.requirePark(command.parkId()).parkName();
        ensureUniqueNodeCode(command.parkId(), command.nodeCode(), null);
        RoadNodeEntity node = new RoadNodeEntity();
        applyRoadNodeFields(node, command);
        node.setStatus(resolveRoadStatus(command.status(), ROAD_ACTIVE));
        node.setDeleted(0);
        roadNodeMapper.insert(node);
        return toRoadNodeView(node, parkName);
    }

    @Override
    @Transactional
    public RoadNodeView updateRoadNode(Long nodeId, UpsertRoadNodeCommand command) {
        RoadNodeEntity node = requireRoadNode(nodeId);
        String parkName = parkManagementService.requirePark(command.parkId()).parkName();
        ensureUniqueNodeCode(command.parkId(), command.nodeCode(), nodeId);
        applyRoadNodeFields(node, command);
        if (command.status() != null && !command.status().isBlank()) {
            node.setStatus(resolveRoadStatus(command.status(), node.getStatus()));
        }
        roadNodeMapper.updateById(node);
        return toRoadNodeView(node, parkName);
    }

    @Override
    public List<RoadSegmentView> listRoadSegments(Long parkId) {
        Map<Long, String> parkNames = parkManagementService.parkNames();
        LambdaQueryWrapper<RoadSegmentEntity> wrapper = new LambdaQueryWrapper<RoadSegmentEntity>()
                .eq(RoadSegmentEntity::getDeleted, 0)
                .orderByAsc(RoadSegmentEntity::getFromNodeCode)
                .orderByAsc(RoadSegmentEntity::getToNodeCode);
        if (parkId != null) {
            wrapper.eq(RoadSegmentEntity::getParkId, parkId);
        }
        return roadSegmentMapper.selectList(wrapper).stream()
                .map(segment -> toRoadSegmentView(segment, parkNames.get(segment.getParkId())))
                .toList();
    }

    @Override
    @Transactional
    public RoadSegmentView createRoadSegment(UpsertRoadSegmentCommand command) {
        String parkName = parkManagementService.requirePark(command.parkId()).parkName();
        ensureRoadNodesExist(command.parkId(), command.fromNodeCode(), command.toNodeCode());
        ensureUniqueSegment(
                command.parkId(),
                command.fromNodeCode(),
                command.toNodeCode(),
                null);
        RoadSegmentEntity segment = new RoadSegmentEntity();
        applyRoadSegmentFields(segment, command);
        segment.setStatus(resolveRoadStatus(command.status(), ROAD_ACTIVE));
        segment.setDeleted(0);
        roadSegmentMapper.insert(segment);
        return toRoadSegmentView(segment, parkName);
    }

    @Override
    @Transactional
    public RoadSegmentView updateRoadSegment(Long segmentId, UpsertRoadSegmentCommand command) {
        RoadSegmentEntity segment = requireRoadSegment(segmentId);
        String parkName = parkManagementService.requirePark(command.parkId()).parkName();
        ensureRoadNodesExist(command.parkId(), command.fromNodeCode(), command.toNodeCode());
        ensureUniqueSegment(
                command.parkId(),
                command.fromNodeCode(),
                command.toNodeCode(),
                segmentId);
        applyRoadSegmentFields(segment, command);
        if (command.status() != null && !command.status().isBlank()) {
            segment.setStatus(resolveRoadStatus(command.status(), segment.getStatus()));
        }
        roadSegmentMapper.updateById(segment);
        return toRoadSegmentView(segment, parkName);
    }

    @Override
    @Transactional
    public RoadSegmentView toggleRoadSegmentStatus(Long segmentId) {
        RoadSegmentEntity segment = requireRoadSegment(segmentId);
        segment.setStatus(ROAD_ACTIVE.equals(segment.getStatus()) ? ROAD_DISABLED : ROAD_ACTIVE);
        roadSegmentMapper.updateById(segment);
        return toRoadSegmentView(segment, parkManagementService.requirePark(segment.getParkId()).parkName());
    }

    private void applyRoadNodeFields(RoadNodeEntity node, UpsertRoadNodeCommand command) {
        node.setParkId(command.parkId());
        node.setNodeCode(command.nodeCode().trim());
        node.setCoordX(command.coordX());
        node.setCoordY(command.coordY());
        node.setRemark(command.remark());
    }

    private void applyRoadSegmentFields(RoadSegmentEntity segment, UpsertRoadSegmentCommand command) {
        segment.setParkId(command.parkId());
        segment.setFromNodeCode(command.fromNodeCode().trim());
        segment.setToNodeCode(command.toNodeCode().trim());
        if (command.speedLimitKmh() != null) {
            segment.setSpeedLimitKmh(command.speedLimitKmh());
        }
        if (command.congestionLevel() != null) {
            segment.setCongestionLevel(command.congestionLevel());
        }
        segment.setRemark(command.remark());
    }

    private void ensureUniqueNodeCode(Long parkId, String nodeCode, Long exceptId) {
        RoadNodeEntity existing = roadNodeMapper.selectOne(new LambdaQueryWrapper<RoadNodeEntity>()
                .eq(RoadNodeEntity::getParkId, parkId)
                .eq(RoadNodeEntity::getNodeCode, nodeCode.trim())
                .eq(RoadNodeEntity::getDeleted, 0));
        if (existing != null && (exceptId == null || !exceptId.equals(existing.getId()))) {
            throw new BusinessException("ROAD_NODE_EXISTS", "路网节点编码已存在");
        }
    }

    private void ensureUniqueSegment(Long parkId, String from, String to, Long exceptId) {
        RoadSegmentEntity existing = roadSegmentMapper.selectOne(new LambdaQueryWrapper<RoadSegmentEntity>()
                .eq(RoadSegmentEntity::getParkId, parkId)
                .eq(RoadSegmentEntity::getFromNodeCode, from.trim())
                .eq(RoadSegmentEntity::getToNodeCode, to.trim())
                .eq(RoadSegmentEntity::getDeleted, 0));
        if (existing != null && (exceptId == null || !exceptId.equals(existing.getId()))) {
            throw new BusinessException("ROAD_SEGMENT_EXISTS", "路网边已存在");
        }
    }

    private void ensureRoadNodesExist(Long parkId, String from, String to) {
        if (from.trim().equals(to.trim())) {
            throw new BusinessException("ROAD_SEGMENT_SELF_LOOP", "路网边起终点不能相同");
        }
        requireNodeByCode(parkId, from);
        requireNodeByCode(parkId, to);
    }

    private RoadNodeEntity requireNodeByCode(Long parkId, String nodeCode) {
        RoadNodeEntity node = roadNodeMapper.selectOne(new LambdaQueryWrapper<RoadNodeEntity>()
                .eq(RoadNodeEntity::getParkId, parkId)
                .eq(RoadNodeEntity::getNodeCode, nodeCode.trim())
                .eq(RoadNodeEntity::getDeleted, 0));
        if (node == null) {
            throw new BusinessException("ROAD_NODE_NOT_FOUND", "路网节点不存在: " + nodeCode);
        }
        return node;
    }

    private RoadNodeEntity requireRoadNode(Long nodeId) {
        RoadNodeEntity node = roadNodeMapper.selectById(nodeId);
        if (node == null || node.getDeleted() != null && node.getDeleted() != 0) {
            throw new BusinessException("ROAD_NODE_NOT_FOUND", "路网节点不存在");
        }
        return node;
    }

    private RoadSegmentEntity requireRoadSegment(Long segmentId) {
        RoadSegmentEntity segment = roadSegmentMapper.selectById(segmentId);
        if (segment == null || segment.getDeleted() != null && segment.getDeleted() != 0) {
            throw new BusinessException("ROAD_SEGMENT_NOT_FOUND", "路网边不存在");
        }
        return segment;
    }

    private String resolveRoadStatus(String status, String fallback) {
        if (status == null || status.isBlank()) {
            return fallback;
        }
        if (ROAD_ACTIVE.equals(status) || ROAD_DISABLED.equals(status)) {
            return status;
        }
        throw new BusinessException("ROAD_STATUS_INVALID", "无效的路网状态");
    }

    private RoadNodeView toRoadNodeView(RoadNodeEntity node, String parkName) {
        return new RoadNodeView(
                node.getId(),
                node.getParkId(),
                parkName,
                node.getNodeCode(),
                node.getCoordX(),
                node.getCoordY(),
                node.getStatus(),
                node.getRemark(),
                node.getCreatedAt(),
                node.getUpdatedAt());
    }

    private RoadSegmentView toRoadSegmentView(RoadSegmentEntity segment, String parkName) {
        return new RoadSegmentView(
                segment.getId(),
                segment.getParkId(),
                parkName,
                segment.getFromNodeCode(),
                segment.getToNodeCode(),
                segment.getStatus(),
                segment.getSpeedLimitKmh(),
                segment.getCongestionLevel(),
                segment.getWidthMeters(),
                segment.getRoadClass(),
                segment.getAccessState(),
                segment.getPolylineGeojson(),
                segment.getAllowedVehicleTypes(),
                segment.getTurnRestriction(),
                segment.getGateCode(),
                segment.getBlockReason(),
                segment.getBlockedFrom(),
                segment.getBlockedUntil(),
                segment.getRemark(),
                segment.getCreatedAt(),
                segment.getUpdatedAt());
    }
}
