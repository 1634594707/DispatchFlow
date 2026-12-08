package com.fsd.dispatch.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fsd.common.exception.BusinessException;
import com.fsd.dispatch.config.ParkPilotProperties;
import com.fsd.dispatch.fleet.service.FleetRuntimeService;
import com.fsd.dispatch.fleet.service.FleetSnapshotAssembler;
import com.fsd.dispatch.mapper.DispatchTaskMapper;
import com.fsd.dispatch.service.ParkGeofenceService;
import com.fsd.dispatch.service.ParkRoutePlannerService;
import com.fsd.dispatch.service.ParkStationService;
import com.fsd.dispatch.service.ParkingFacilityService;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.order.entity.OrderEntity;
import com.fsd.order.mapper.OrderMapper;
import com.fsd.vehicle.mapper.VehicleMapper;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * P2-01：个人订单历史只按 created_by 分页，不套用整园快照的 20 条 / 24 小时窗口，
 * 且页大小有上限、非法归属直接拒绝。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ParkPilotServiceOrderHistoryTest {

    @Mock
    private ParkPilotProperties parkPilotProperties;
    @Mock
    private ParkStationService parkStationService;
    @Mock
    private ParkPilotSimulationService parkPilotSimulationService;
    @Mock
    private VehicleMapper vehicleMapper;
    @Mock
    private ParkRoutePlannerService parkRoutePlannerService;
    @Mock
    private OrderMapper orderMapper;
    @Mock
    private DispatchTaskMapper dispatchTaskMapper;
    @Mock
    private FleetRuntimeService fleetRuntimeService;
    @Mock
    private FleetSnapshotAssembler fleetSnapshotAssembler;
    @Mock
    private ParkGeofenceService parkGeofenceService;
    @Mock
    private com.fsd.dispatch.geo.VehiclePositionResolver vehiclePositionResolver;
    @Mock
    private ParkingFacilityService parkingFacilityService;

    @InjectMocks
    private ParkPilotServiceImpl service;

    @BeforeEach
    void initTableInfo() {
        // LambdaQueryWrapper 需要实体的列缓存（MyBatis 启动时通常自动初始化，单测里手动补）
        TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(new MybatisConfiguration(), ""),
                OrderEntity.class);
    }

    private ParkStationResponse station(long id, String code) {
        return ParkStationResponse.builder()
                .parkId(1L).parkCode("PARK").stationId(id).stationCode(code)
                .stationName(code).area("PARK").build();
    }

    @Test
    void historyShouldFilterByClientIdAndClampPageSize() {
        OrderEntity order = new OrderEntity();
        order.setId(7001L);
        order.setOrderNo("MO-7001");
        order.setStatus("COMPLETED");
        order.setParkId(1L);
        order.setPickupPointId(504L);
        order.setDropoffPointId(506L);
        order.setCreatedBy("client-aaaa-0001");
        order.setDeleted(0);

        when(orderMapper.selectPage(any(), any())).thenAnswer(invocation -> {
            Page<OrderEntity> page = invocation.getArgument(0);
            page.setRecords(List.of(order));
            page.setTotal(1);
            return page;
        });
        when(parkStationService.listStations(1L)).thenReturn(List.of(
                station(504L, "PARK-PICK-01"), station(506L, "PARK-DROP-01")));

        var response = service.listOrderHistoryByClient("client-aaaa-0001", null, 1, 200);

        assertEquals(1, response.getTotal());
        assertEquals(1, response.getRecords().size());
        assertEquals("PARK-PICK-01", response.getRecords().getFirst().getPickupStation().getStationCode());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Page<OrderEntity>> pageCaptor = ArgumentCaptor.forClass(Page.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<OrderEntity>> wrapperCaptor = ArgumentCaptor.forClass(Wrapper.class);
        org.mockito.Mockito.verify(orderMapper).selectPage(pageCaptor.capture(), wrapperCaptor.capture());
        assertEquals(50, pageCaptor.getValue().getSize(), "页大小必须封顶 50");
        // 查询条件必须带 created_by 的实参，且不能出现"24h 内更新"这类时间窗
        com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?> wrapper =
                (com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) wrapperCaptor.getValue();
        assertTrue(wrapper.getSqlSegment().contains("created_by"),
                wrapper.getSqlSegment() + " / " + wrapper.getParamNameValuePairs());
        assertTrue(!wrapper.getSqlSegment().contains("updated_at"));
    }

    @Test
    void invalidClientIdShouldBeRejected() {
        assertThrows(BusinessException.class,
                () -> service.listOrderHistoryByClient("bad id with spaces", null, 1, 10));
    }
}
