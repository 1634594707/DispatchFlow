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

## CI 修复（PR #26）

- 分层依赖：`OrderQueryService.findUrgentOrderIds()` 与 `OrderScope.xml#priorityRankForOrderId` 收敛 `t_order` SQL，`fsd-dispatch` 不再直接写 `t_order`。
- 后端测试与质量门禁：`DispatchConcurrencyIntegrationTest` 对齐 `IntegrationTestSchema` 的 ACTIVE 站点 101/201、`PARK-AV-*` 地理车队与现网遥测/园区约束，补齐 `TrafficZoneControlService`/`FleetRuntimeService`/`PeakModeService` mock；`OrderQueryServiceImpl` 的 `toUpperCase` 指定 `Locale.ROOT` 消除 SpotBugs `DM_CONVERT_CASE`。
- 前端与 E2E：`request.ts` 仅对 4xx 业务响应构造 `ApiError`，5xx 保留 HTTP 状态码文案；`ParkOrder.vue` 兼容无 `accepted` 的预检桩；`OperationsCockpit.vue` 对围栏响应做数组校验，避免非数组响应触发渲染异常与过渡残留双份 DOM；同步更新 3 处随新 UI/文案变化的断言与 1 处等待路由稳定的断言。

## 已运行验证与真实结果

- `node scripts/check-doc-links.mjs` 与 `node scripts/db/check-migration-names.js` 通过。
- `python scripts/architecture/check-module-dependencies.py --check-layers` 通过。
- `cd back && mvn -pl fsd-bootstrap -am test -B -q` 与 `mvn -pl fsd-bootstrap -am verify -Pquality -B -q` 通过。
- `npm --prefix front run lint -- --max-warnings 50` 通过（0 errors，22 个既有 warning）；`npm --prefix front run build` 通过；`npm --prefix front run test:e2e` 89/89 通过。
- 真实车队、生产数据库与浏览器端到端流程未验证。

## 未完成事项与下一步第一条指令

本轮 06/07/10 与 PR #26 CI 修复已完成。若继续迭代，第一条指令是读取本文件并运行 `git status --short --branch`，然后从分析文档的第 09 项（个人统计口径与位置分享）和第 11 项（批量改派逐任务分车与冲突检查）继续；P2 的 12/13 与待评估的 14/15 需先结合运营记录排期。

## 关键约束与已排雷结论

- 不要覆盖工作区已有改动；当前分支 `codex/open-map-road-delivery` 已推送 `9b96bc6`、`e9ef1f8` 与后续 CI 修复提交。
- 不要手工修改 `back/sql/baseline/schema.sql` 或冻结历史迁移。
- 载重校验不能使用整数截断；园区切换请求必须按发起时的园区和版本校验；批量异常必须逐条复核当前园区和状态。
- 修改 `AdminOrderPrecheckController` 或 `AnalyticsAdminController` 签名时保留旧重载，避免破坏已有单测与旧调用方。
