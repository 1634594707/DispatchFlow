package com.fsd.dispatch.service;

import com.fsd.dispatch.map.MapContentDigest;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import lombok.Builder;

/**
 * 地图发布版本（P1-01）：把"当前库里的路段、方向、几何、禁区、交接门、设施、时段"
 * 固化成一条带内容摘要的发布记录，并支持回滚。
 *
 * <p>与旧接口的区别只有一条，但很关键：**版本号与摘要由服务端从数据算出来，不接受调用方自报**。
 * 人工填版本号时，"改了方向还是同一版"是默认结局；算出来的摘要改一个字段就变，验收条件
 * （"修改一条道路方向或坐标即产生不同发布版本"）才有可能成立。
 */
public interface MapReleaseService {

    /** 只读预览：现在发布会得到什么摘要。不写库，供发布前确认与排查用。 */
    MapContentDigest.Result preview(Long parkId);

    /**
     * 用当前数据发布一版并置为生效。
     *
     * <p>幂等：若生效版本的摘要与当前数据一致，不新建版本，直接返回那一版 ——
     * 否则每次"发布"都会堆一条内容相同的记录，回滚时上一版等于同一版，回滚就失去意义。
     */
    MapReleaseSnapshot publish(Long parkId, String operator, String label, String remark);

    /** 回滚到发布时间上紧邻当前生效版的上一版。没有上一版时报 {@code MAP_RELEASE_NO_PREVIOUS}。 */
    MapReleaseSnapshot rollback(Long parkId, String operator);

    /** 当前生效版本；没有则 empty（受理是否要因此暂停由 {@code MapReleaseGuard} 决定）。 */
    Optional<MapReleaseVersion> activeRelease(Long parkId);

    /** 给工作台/日志用的状态快照，含"为什么不可受理"的原因码。 */
    MapReleaseState state(Long parkId);

    /** 一行版本串，形如 {@code release=MR-20261207123000,digest=ab12cd34ef56}；无版本时为 null。 */
    String versionString(Long parkId);

    /** 历史版本（按发布时间倒序），供回滚选择与审计。 */
    List<MapReleaseVersion> history(Long parkId);

    /** 当前生效地图版本编码；未发布时返回 null。 */
    String activeVersionCode(Long parkId);

    /** 发布结果快照。 */
    record MapReleaseSnapshot(Long id,
                              Long parkId,
                              String versionCode,
                              String versionLabel,
                              String digest,
                              String digestScope,
                              int nodeCount,
                              int segmentCount,
                              int geofenceCount,
                              int stationCount,
                              int buildingCount,
                              int chargingPileCount,
                              int swapCabinetCount,
                              LocalDateTime publishedAt,
                              String publishedBy,
                              boolean created) {}

    /** 历史版本保留发布时的原始计数，包含早期版本的空值。 */
    @Builder
    record MapReleaseVersion(Long id,
                             Long parkId,
                             String versionCode,
                             String versionLabel,
                             Integer roadNodeCount,
                             Integer roadSegmentCount,
                             Integer stationCount,
                             Integer buildingBlockCount,
                             Integer geofenceCount,
                             Integer chargingPileCount,
                             Integer swapCabinetCount,
                             LocalDateTime publishedAt,
                             String publishedBy,
                             Integer isActive,
                             String checksum,
                             String digestScope,
                             String remark,
                             LocalDateTime createdAt,
                             LocalDateTime updatedAt,
                             Integer deleted) {}

    /** 状态快照。{@code reasonCode} 非空表示这个园区当前不该被受理。 */
    record MapReleaseState(boolean published,
                           Long releaseId,
                           String versionCode,
                           String digest,
                           LocalDateTime publishedAt,
                           String reasonCode,
                           String reasonMessage) {

        public static MapReleaseState missing(String reasonCode, String reasonMessage) {
            return new MapReleaseState(false, null, null, null, null, reasonCode, reasonMessage);
        }
    }
}
