package com.fsd.dispatch.service;

/**
 * P1-03：下单前的统一预检。
 *
 * <p>登记站点、地图坐标、混合取送三种输入都走同一个最终判据
 * （{@link com.fsd.dispatch.geo.OrderEndpointResolver}，dryRun 只读版），返回用户能读懂的
 * "实际交接点 / 服务时段 / 可送结果 / 拒绝原因"。预检只读：坐标端不会被登记成站点。
 *
 * <p>提交时再把预检结果带回来复核（{@link #verifySubmission}）：交接点或地图版本在两次调用之间变了，
 * 就要求用户重新确认，而不是静默按新门点派车。
 */
public interface ParkOrderPrecheckService {

    /** 与下单请求同形的入参（不必携带 idempotencyKey）。 */
    record PrecheckCommand(Long parkId,
                           Long pickupStationId, java.math.BigDecimal pickupLng, java.math.BigDecimal pickupLat,
                           Long dropoffStationId, java.math.BigDecimal dropoffLng, java.math.BigDecimal dropoffLat) {
    }

    /** 预检结果。{@code reasonCode} 非空表示不可用，用户应看到原因而不是空白。 */
    record PrecheckResult(boolean accepted,
                          String pickupDoor, String dropoffDoor,
                          String pickupName, String dropoffName,
                          String serviceHours,
                          String mapVersion,
                          String reasonCode, String reasonMessage,
                          Double pickupSnapMeters, Double dropoffSnapMeters,
                          boolean dispatchPaused, String pauseReason) {

        public static PrecheckResult rejected(String code, String message, String mapVersion) {
            return new PrecheckResult(false, null, null, null, null, null, mapVersion, code, message, null, null,
                    false, null);
        }

        /** 附上园区暂停派单状态，让移动端营业提示和下单按钮共用同一份结论。 */
        public PrecheckResult withPauseState(boolean paused, String reason) {
            return new PrecheckResult(accepted, pickupDoor, dropoffDoor, pickupName, dropoffName,
                    serviceHours, mapVersion, reasonCode, reasonMessage, pickupSnapMeters, dropoffSnapMeters,
                    paused, reason);
        }
    }

    PrecheckResult precheck(PrecheckCommand command);

    /**
     * 提交时复核。任一预检字段为空视为"客户端没走预检"，按老路径放行；给了就必须一致。
     *
     * @throws com.fsd.common.exception.BusinessException ORDER_ENDPOINT_CHANGED_RECONFIRM
     */
    void verifySubmission(Long parkId,
                          String pickupDoor, String dropoffDoor, String mapVersion,
                          String precheckPickupDoor, String precheckDropoffDoor, String precheckMapVersion);
}
