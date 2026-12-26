# DispatchFlow 高频用户体验与功能优化交接

## 当前总目标与验收标准

按 `docs/DispatchFlow_高频用户体验与功能优化分析_2026-12-25.md` 完成 P0/P1 优化，并通过前端类型检查、生产构建、lint 与后端干净测试。本轮接手后补齐了 P1 的 06 地址预检、07 个人订单筛选分页与跨园区追踪、10 报表钻取与导出范围一致。

## 已完成改动清单

- 上一轮暂存的 274 个文件（01~05、08 及分层重构）已整理 `.gitignore` 后提交为 `9b96bc6`，并推送到 `origin/codex/open-map-road-delivery`。
- 06 地址预检与拒单反馈：
  - `front/src/utils/request.ts` 将 HTTP 4xx 的 `{code, message}` 统一转成 `ApiError`，修复 `ERR_BAD_REQUEST` 吞掉业务拒因；`front/src/views/mobile/ParkOrder.vue` 的 `errorCodeOf` 同步兼容。
  - `AdminAuthInterceptor` 与 `AdminOrderPrecheckController` 放行 `X-Mobile-Api-Key` 调用只读预检；`ParkOrderPrecheckServiceImpl` / `PrecheckResult` 增加 `dispatchPaused`、`pauseReason`。
  - `front/src/views/mobile/ParkOrder.vue`、`QuickOrderPanel.vue` 防抖预检、展示实际交接点/吸附距离/服务时段、暂停派单禁用按钮，提交携带 `precheckPickupDoor`/`precheckDropoffDoor`/`precheckMapVersion` 并在 `ORDER_ENDPOINT_CHANGED_RECONFIRM` 时重新预检。
- 07 个人订单筛选分页与跨园区追踪：
  - `OrderQueryService.ClientOrderQuery` + `pageClientOrders`/`countClientOrderStatusGroups` 实现服务端先按状态/编号/日期/园区筛选再分页；`ParkOrderHistoryResponse` 返回各状态档完整计数；`AdminDispatchController.listMyParkOrders` 暴露新参数。
  - `front/src/views/mobile/MobileOrders.vue` 改为服务端计数与分页、补「已取消」筛选和编号/日期检索、保存筛选与滚动位置；跳转追踪时携带 `parkId`，`ParkOrder.vue` 首个追踪请求即使用该园区。
- 10 报表钻取与导出：
  - `front/src/views/analytics/Index.vue` 趋势下钻传递完整 `date` 与 `parkId`；订单/任务/异常列表读取 `date`/`status`/`parkId` 并展示可清除筛选标签。
  - 三个查询 DTO 与 `AdminQueryFacadeServiceImpl` / `DispatchAdminQueryServiceImpl` 支持 `date` 过滤；`/admin/analytics/export/csv` 支持 `status`/`orderNo`/`date`，`date` 覆盖 `period` 时间窗。
  - 列表导出拆为「导出当前页」（`buildCsv`/`downloadCsvText`）与「导出筛选结果」（后端跨分页 CSV）。

## 已运行验证与真实结果

- `npm --prefix front run typecheck` 通过。
- `npm --prefix front run lint` 通过，0 errors，22 个既有 warning。
- `npm --prefix front run build` 通过，仅输出既有的 `runtime-config.js` 非 module 提示。
- `cd back && mvn -q -pl fsd-admin-api -am test` 通过（含新增的 `ParkOrderPrecheckServiceImplTest`、`ParkPilotServiceOrderHistoryTest`、`AnalyticsExportRowLimitTest` 用例）。
- 真实车队、生产数据库与浏览器端到端流程未验证。

## 未完成事项与下一步第一条指令

本轮 06/07/10 已完成。若继续迭代，第一条指令是读取本文件并运行 `git status --short --branch`，然后从分析文档的第 09 项（个人统计口径与位置分享）和第 11 项（批量改派逐任务分车与冲突检查）继续；P2 的 12/13 与待评估的 14/15 需先结合运营记录排期。

## 关键约束与已排雷结论

- 不要覆盖工作区已有改动；本轮新改动尚未提交，当前分支 `codex/open-map-road-delivery` 上一次提交为 `9b96bc6`。
- 不要手工修改 `back/sql/baseline/schema.sql` 或冻结历史迁移。
- 载重校验不能使用整数截断；园区切换请求必须按发起时的园区和版本校验；批量异常必须逐条复核当前园区和状态。
- 修改 `AdminOrderPrecheckController` 或 `AnalyticsAdminController` 签名时保留旧重载，避免破坏已有单测与旧调用方。
