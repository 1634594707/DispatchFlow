package com.fsd.dispatch.map;

import com.fsd.dispatch.entity.BatterySwapCabinetEntity;
import com.fsd.dispatch.entity.BuildingBlockEntity;
import com.fsd.dispatch.entity.ChargingPileEntity;
import com.fsd.dispatch.entity.ParkGeofenceEntity;
import com.fsd.dispatch.entity.RoadNodeEntity;
import com.fsd.dispatch.entity.RoadSegmentEntity;
import com.fsd.dispatch.entity.StationEntity;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 地图发布的内容摘要（P1-01）。
 *
 * <p><b>为什么不能沿用 {@code nodes=N,edges=M}</b>：那是"规模指纹"，不是"内容指纹"。
 * 把一条路从 {@code BIDIRECTIONAL} 改成 {@code FORWARD}、把交接门坐标挪 3 米，节点数与边数
 * 都不变 —— 版本号不变，于是"改了方向却还是同一版"这件事在系统里查不出来。P1-01 的验收
 * 就是"修改一条道路方向或坐标即产生不同发布版本"，所以摘要必须逐字段覆盖。
 *
 * <p><b>为什么是纯函数</b>：摘要要能在单测里对着内存对象验证（改一个字段 → 摘要必变），
 * 也要能被"发布前预览"和"发布时落库"两条路径共用。任何数据库访问都放在
 * {@link com.fsd.dispatch.service.MapReleaseService} 里，这里只管规范化与哈希。
 *
 * <p><b>规范化规则</b>（顺序与格式一旦变了，历史摘要就对不上，所以写死在代码里）：
 * <ul>
 *   <li>每类实体按稳定业务键排序（节点/站点/围栏/楼块按编码，路段按"起点→终点"）；</li>
 *   <li>字段按固定顺序用 {@code \u0001} 分隔，记录之间用 {@code \n}；</li>
 *   <li>null 与空串等价；数值去掉尾随零（{@code 31.9603370} 与 {@code 31.960337} 是同一个点）；</li>
 *   <li>时间统一 {@code yyyy-MM-dd'T'HH:mm:ss}，不带时区 —— 库里存的就是本地时间。</li>
 * </ul>
 *
 * <p>刻意**不**纳入摘要：主键、创建/更新时间、备注、deleted 标记。它们变了不代表地图内容变了，
 * 纳进来会让"重新灌一次同样的 seed"也产生新版本，把回滚价值稀释掉。
 */
public final class MapContentDigest {

    /** 摘要覆盖范围，随摘要一起落库，方便事后解释"这一版到底算了什么"。 */
    public static final String SCOPE = "nodes+segments+geofences+stations+buildings+charging_piles+swap_cabinets";

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final char FIELD = '\u0001';
    private static final char LINE = '\n';

    private MapContentDigest() {
    }

    /** 摘要结果：指纹 + 各类条数（条数也落库，便于一眼看出"这一版少了什么"）。 */
    public record Result(String sha256,
                         int nodeCount,
                         int segmentCount,
                         int geofenceCount,
                         int stationCount,
                         int buildingCount,
                         int chargingPileCount,
                         int swapCabinetCount) {

        public String shortDigest() {
            return sha256 == null ? null : sha256.substring(0, 12);
        }
    }

    /** 兼容重载：不传设施时按空处理（早期调用点与单测用）。 */
    public static Result of(List<RoadNodeEntity> nodes,
                            List<RoadSegmentEntity> segments,
                            List<ParkGeofenceEntity> geofences,
                            List<StationEntity> stations,
                            List<BuildingBlockEntity> buildings) {
        return of(nodes, segments, geofences, stations, buildings, null, null);
    }

    /**
     * 摘要主体。**只收地图内容，不收运行态**：充电桩的 {@code occupiedVehicleId} /
     * {@code reservationState} 是"此刻谁在充"，把它们算进摘要会让每接一单就产生一个新版本，
     * 发布号就失去意义。同理排除主键、创建/更新时间与备注。
     */
    public static Result of(List<RoadNodeEntity> nodes,
                            List<RoadSegmentEntity> segments,
                            List<ParkGeofenceEntity> geofences,
                            List<StationEntity> stations,
                            List<BuildingBlockEntity> buildings,
                            List<ChargingPileEntity> chargingPiles,
                            List<BatterySwapCabinetEntity> swapCabinets) {
        // 清理 null 后直接生成**完整规范行**再排序。不能只按业务键排序：
        // t_road_segment 允许同 (from,to) 存在多条平行路段，数据库不带 ORDER BY 时返回顺序会变，
        // 只按业务键排会让"同一份内容"算出两个摘要 —— 预览与发布对不上，多实例也会各说一套。
        List<String> rows = new ArrayList<>(4096);
        for (RoadNodeEntity e : nonNull(nodes)) {
            rows.add(canonical("N", e.getNodeCode(), num(e.getCoordX()), num(e.getCoordY()),
                    num(e.getCoordLng()), num(e.getCoordLat()), e.getStatus()));
        }
        for (RoadSegmentEntity e : nonNull(segments)) {
            rows.add(canonical("S", e.getFromNodeCode(), e.getToNodeCode(), e.getDirection(), e.getStatus(),
                    e.getSpeedLimitKmh(), e.getRoadClass(), e.getAccessState(),
                    e.getAllowedVehicleTypes(), e.getTurnRestriction(), e.getGateCode(),
                    e.getBlockReason(), ts(e.getBlockedFrom()), ts(e.getBlockedUntil()),
                    e.getPolylineGeojson()));
        }
        for (ParkGeofenceEntity e : nonNull(geofences)) {
            rows.add(canonical("G", e.getFenceCode(), e.getFenceType(), e.getStatus(),
                    num(e.getBufferMeters()), e.getPolygonJson()));
        }
        for (StationEntity e : nonNull(stations)) {
            rows.add(canonical("T", e.getStationCode(), e.getStationType(), e.getStatus(),
                    num(e.getCoordLng()), num(e.getCoordLat()), e.getServiceHours(),
                    e.getServiceDirection(), e.getAnchorNodeCode(), e.getCapacityLimit(),
                    e.getAllowedVehicleTypes()));
        }
        for (BuildingBlockEntity e : nonNull(buildings)) {
            rows.add(canonical("B", e.getBlockCode(), e.getBlockType(), e.getStatus(),
                    e.getPolygonGeojson(), e.getIsHardForbidden(), num(e.getHeightMeters())));
        }
        for (ChargingPileEntity e : nonNull(chargingPiles)) {
            rows.add(canonical("P", e.getPileCode(), e.getStatus(), num(e.getMaxPowerKw()),
                    e.getEntryNodeCode(), e.getExitNodeCode(), e.getPlugType()));
        }
        for (BatterySwapCabinetEntity e : nonNull(swapCabinets)) {
            rows.add(canonical("C", e.getCabinetCode(), e.getStatus(), e.getSlotCount(),
                    num(e.getCoordX()), num(e.getCoordY())));
        }
        Collections.sort(rows);

        StringBuilder sb = new StringBuilder(64 * 1024);
        sb.append("v1").append(FIELD).append(SCOPE).append(LINE);
        for (String row : rows) {
            sb.append(row).append(LINE);
        }
        return new Result(sha256Hex(sb.toString()), nonNull(nodes).size(), nonNull(segments).size(),
                nonNull(geofences).size(), nonNull(stations).size(), nonNull(buildings).size(),
                nonNull(chargingPiles).size(), nonNull(swapCabinets).size());
    }

    private static <T> List<T> nonNull(List<T> src) {
        List<T> copy = new ArrayList<>(src == null ? List.of() : src);
        copy.removeIf(Objects::isNull);
        return copy;
    }

    /** 与 row() 同一套字段分隔规则，但返回字符串供排序用。 */
    private static String canonical(String tag, Object... fields) {
        StringBuilder sb = new StringBuilder();
        sb.append(tag);
        for (Object f : fields) {
            sb.append(FIELD).append(f instanceof String v ? v : String.valueOf(f == null ? "" : f));
        }
        return sb.toString();
    }

    private static void row(StringBuilder sb, String tag, Object... fields) {
        sb.append(tag);
        for (Object f : fields) {
            sb.append(FIELD).append(f instanceof String s ? s : String.valueOf(f == null ? "" : f));
        }
        sb.append(LINE);
    }

    private static String str(String v) {
        return v == null ? "" : v;
    }

    /** 数值规范化：去尾随零，null 为空串。用 toPlainString 防止 1E+2 这种科学计数法进摘要。 */
    private static String num(BigDecimal v) {
        if (v == null) {
            return "";
        }
        BigDecimal stripped = v.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0).toPlainString() : stripped.toPlainString();
    }

    private static String num(Integer v) {
        return v == null ? "" : String.valueOf(v);
    }

    private static String ts(LocalDateTime v) {
        return v == null ? "" : TS.format(v);
    }

    private static String sha256Hex(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] out = md.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(out.length * 2);
            for (byte x : out) {
                hex.append(Character.forDigit((x >> 4) & 0xF, 16));
                hex.append(Character.forDigit(x & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 缺少 SHA-256", e);
        }
    }
}
