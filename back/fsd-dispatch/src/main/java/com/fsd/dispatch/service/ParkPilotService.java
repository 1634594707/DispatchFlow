package com.fsd.dispatch.service;

import com.fsd.dispatch.vo.ParkGeofenceResponse;
import com.fsd.dispatch.vo.ParkLayoutResponse;
import com.fsd.dispatch.vo.ParkOrderSnapshotListResponse;
import com.fsd.dispatch.vo.ParkOverviewResponse;
import com.fsd.dispatch.vo.ParkResponse;
import com.fsd.dispatch.vo.ParkStationResponse;
import com.fsd.dispatch.vo.ParkTrackResponse;
import com.fsd.dispatch.vo.ParkVehicleSnapshotResponse;
import com.fsd.vehicle.dto.FleetVehicle;
import java.util.List;

public interface ParkPilotService {

    List<ParkResponse> listParks();

    ParkLayoutResponse getLayout();

    ParkLayoutResponse getLayout(Long parkId);

    List<ParkStationResponse> listStations();

    List<ParkStationResponse> listStations(Long parkId);

    ParkStationResponse getStation(Long stationId);

    FleetVehicle selectNearestVehicle(List<FleetVehicle> candidates, Long stationId);

    List<ParkVehicleSnapshotResponse> listVehicleSnapshots();

    List<ParkVehicleSnapshotResponse> listVehicleSnapshots(Long parkId);

    /**
     * 大屏/工作台的整园订单快照：最多 {@code 20} 条，读的是"非终态 OR 24h 内动过"的一个固定候选窗，
     * 不是全表 —— 所以 {@code truncated=true} 时这份列表只代表窗内可见单量，历史单走报表/分页接口。
     */
    ParkOrderSnapshotListResponse listOrderSnapshots();

    default ParkOrderSnapshotListResponse listOrderSnapshots(Long parkId) {
        return listOrderSnapshots();
    }

    /**
     * 个人订单历史（P2-01）：按 {@code t_order.created_by = clientId} 分页，时间范围不截断。
     * 与整园快照不同，这里返回的是全量历史页（含早于 24h 的终态单），供移动端「我的订单」使用。
     */
    com.fsd.common.model.PageResponse<com.fsd.dispatch.vo.ParkOrderSnapshotResponse> listOrderHistoryByClient(
            String clientId, Long parkId, int pageNo, int pageSize);

    /** P1-02：服务端先筛选再分页，并附各状态档完整数量。 */
    com.fsd.dispatch.vo.ParkOrderHistoryResponse listOrderHistoryByClient(
            com.fsd.order.service.OrderQueryService.ClientOrderQuery query, int pageNo, int pageSize);

    List<ParkGeofenceResponse> listGeofences(Long parkId);

    /**
     * 一次追踪聚合读（§16.3）：{@code orderId} 给了就必须命中且属于该园区，不给就替调用者挑
     * 最近一条还在进行的单；车辆只回派给这一单的那台。
     *
     * <p>与整园的 {@code listOrderSnapshots}/{@code listVehicleSnapshots} 的区别不是"少几个字段"，
     * 而是**读的规模**：那两个全表读 + 35 台车各带三条折线，移动页每 1.5 s 打一次，
     * 实测一次轮询 209 KB、积压一上来 p95 就从 155 ms 走到 1.07 s。
     * 整园那两个原样留给大屏/工作台，本方法不改动它们。
     *
     * @param recentLimit 最近列表条数，服务端裁到 1–20
     */
    ParkTrackResponse buildTrackSnapshot(Long parkId, Long orderId, int recentLimit);

    List<ParkOverviewResponse> listParkOverview();
}
