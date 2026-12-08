# P1-03 统一地址预检与正式下单（2026-12-07）

路线图项：统一地址预检与正式下单。

## 1. 验收对照

| 路线图要求 | 实现 | 证据 |
|---|---|---|
| 登记站点、地图坐标、混合取送走同一最终规则 | 全部进 `OrderEndpointResolver`；新增 `dryRun` 重载，判据逐字相同，只是不落 `t_station` | `OrderEndpointResolverTest.dryRunUsesTheSameJudgementButDoesNotWriteStations` |
| 预检返回实际门点、服务时段、可送结果及拒绝原因 | `ParkOrderPrecheckService.precheck()` 返回 `pickupDoor/dropoffDoor`（`STATION-*` 或 `GEO-<node>`）、`serviceHours`、`mapVersion`、`reasonCode/reasonMessage` | `ParkOrderPrecheckServiceImplTest` 7 项 |
| 提交复核地图与通行状态，交接点变化时重新确认 | 下单请求新增 3 个可选回传字段；`ParkPilotCommandServiceImpl` 在受理后、落库前再跑一次只读预检并 `verifySubmission()`，不一致抛 `ORDER_ENDPOINT_CHANGED_RECONFIRM` | `changedDoorOrMapVersionRequiresReconfirmation` |
| 重试沿用现有幂等机制 | 复核发生在 `ParkOrderIdempotencyService` 预留/快照之前；`idempotencyKey` 路径未改 | 全量 525 项回归通过 |
| 围栏内空洞 / 隔河 / 只可到指定门 / 方向受限 | 分别由受理侧 `OUT_OF_SERVICE_AREA`、`SNAP_FAILED`、`UNREACHABLE`、RESTRICTED 围栏过滤与有向 `isReachable` 给出；预检**透传同一原因码**，不自己另造一套 | `rejectionCodeIsPropagatedInsteadOfBeingReworded` |
| 预检后地图切换 | 预检结果里的 `mapVersion` 与提交时重新算出的版本串逐字比对 | `verifySubmission` 单测 + 现场 API 演练 |

**未纳入预检**：`临时无车` 是运力状态，不是地址/连通性判据，仍由 P2-01 选车给出（`NO_IDLE_VEHICLE` / `LOW_BATTERY`）。
把运力塞进地址预检会让"地图没变但预检结果变了"，反而破坏这一版的口径。

## 2. 变更清单

| 文件 | 变更 |
|---|---|
| `geo/OrderEndpointResolver.java` | 新增 8 参重载（末参 `dryRun`）；6 参版本委托 `false`，旧调用与测试行为不变 |
| `service/ParkOrderPrecheckService.java` + `impl` | 新增：只读预检、登记站点直连判据、提交复核 |
| `dto/ParkOrderCreateRequest.java` | 新增 `precheckPickupDoor` / `precheckDropoffDoor` / `precheckMapVersion`（全可选） |
| `service/impl/ParkPilotCommandServiceImpl.java` | setter 注入预检服务（未注入时保持旧行为），落库前复核 |
| `fsd-admin-api/.../AdminOrderPrecheckController.java` | `POST /api/admin/park/order-precheck` |
| 测试 | `ParkOrderPrecheckServiceImplTest` 7 项 + 解析器 dryRun 1 项；全量 **525 项通过** |

## 3. 现场演练（演示环境，真实库）

登录 `http://127.0.0.1:18080/api/admin/auth/login`（admin/admin123，头 `X-Admin-Token`）：

```bash
curl -s http://127.0.0.1:18080/api/admin/park/order-precheck \
  -H "X-Admin-Token: $TOKEN" -H 'Content-Type: application/json' \
  -d '{"parkId":1,"pickupLng":121.080681,"pickupLat":31.960337,
       "dropoffLng":121.082150,"dropoffLat":31.959850}'
```

实测返回：

```json
{"accepted":true,"pickupDoor":"GEO-OSM0017","dropoffDoor":"GEO-OSM0018",
 "pickupName":"路网节点 OSM0017（现场停靠点待核验）",
 "mapVersion":"release=MR-20261207141328,digest=32e5da418ae3",
 "pickupSnapMeters":63.29,"dropoffSnapMeters":107.05}
```

**预检只读**已验证：调用后库里没有新增 `GEO-*` 站点（automatic materialize 只在正式受理时发生）。

## 4. 顺带抓到并修掉的一个真 bug

现场演练时发现：`preview` 摘要 `f9e4d2…`，紧接着 `publish` 摘要却是 `32e5da…`——同一份数据两个哈希。
根因是 `MapContentDigest` 只按业务键排序：库里 `t_road_segment` 存在**同 (from,to) 的平行路段**，
不带 `ORDER BY` 的查询返回顺序会变，于是同一批内容算出两个摘要。这直接破坏 P1-01 的
"多实例读到一致发布内容"。

修法：改为把每一行的**完整规范串**生成后再排序，业务键只作为规范串前缀而非唯一排序键。
补了 `parallelSegmentsDoNotMakeTheDigestOrderDependent` 回归测试。修复后现场复验：

```text
preview1=2a4881d6630964cb…  preview2=2a4881d6630964cb…  stable=yes
publish digest=2a4881d6630964cb…  same_as_preview=yes
```

## 5. 遗留

1. **移动端还没接**：`QuickOrderPanel.vue` 仍用直线距离估时，没有调新的预检接口（属 P2-03）。
2. **未注入预检服务的路径**：单测里手工 `new ParkPilotCommandServiceImpl` 不会复核；生产 Spring 容器会注入，已现场验证。
3. **复核是"提交时再算一遍"**，不是保存预检快照比对原始输入；如果用户改了地址但没改预检字段，
   会被 `ORDER_ENDPOINT_CHANGED_RECONFIRM` 拦下——这是期望行为（要求重新确认）。
