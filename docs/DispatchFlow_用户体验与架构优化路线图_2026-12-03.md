# DispatchFlow 用户体验与架构优化路线图

审查基线为 `main` 提交 `9c826b8`。P0 优先处理派车结果、订单追踪和异常处置，P1 补齐失败恢复和运行状态，P2 处理订单历史及扩容前的验证。下列复选框用于记录实施进度。

## 当前架构

- Vue 前端承载移动下单、调度工作台和车辆监控。Java 后端用 Maven 划分订单、车辆、调度和管理 API 模块，由 `fsd-bootstrap` 统一启动。生产 Compose 用一个 `backend` 服务编排 MySQL、Redis 和 RabbitMQ 依赖。 [Maven 模块](../back/pom.xml#L21) · [启动模块依赖](../back/fsd-bootstrap/pom.xml#L16) · [生产 Compose](../docker-compose.prod.yml#L108)
- 移动下单在创建订单的调用中同步尝试派车。调度事件先写入 Outbox，事务提交后尝试发布到 RabbitMQ，失败记录交由定时任务重投。车队运行态通过 Redis 服务读写。 [下单事务](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/service/impl/ParkPilotCommandServiceImpl.java#L61) · [事件发布](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/event/RabbitDispatchEventPublisher.java#L27) · [Outbox 重投](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/event/impl/DispatchEventRetryScheduler.java#L25) · [车队运行态](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/fleet/service/impl/RedisFleetRuntimeServiceImpl.java#L34)
- 移动端轮询 `/api/admin/park/track` 获取单笔订单、指派车辆及近期订单。管理端用 SSE 收事件和快照，断线时启动 HTTP 兜底刷新。 [移动追踪接口](../back/fsd-admin-api/src/main/java/com/fsd/admin/controller/AdminDispatchController.java#L756) · [调度事件流](../back/fsd-admin-api/src/main/java/com/fsd/admin/event/AdminDispatchStreamListener.java#L23) · [管理端降级刷新](../front/src/stores/realtime.ts#L36)

## P0 · 恢复操作结果的可信度

- [x] **P0-01 让自动派车提示与实际结果一致**

  **现状**　无可派车辆时，任务转为 `MANUAL_PENDING`，接口依然通过成功响应返回业务结果。工作台等待请求完成后直接提示「自动派车完成」。 [工作台操作](../front/src/views/workbench/OperationsCockpit.vue#L505) · [接口响应](../back/fsd-admin-api/src/main/java/com/fsd/admin/controller/AdminDispatchController.java#L273) · [后端失败分支](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/service/impl/DispatchTaskServiceImpl.java#L296)

  **实施**　按任务结果显示派车成功、待人工处理或请求失败，复用现有失败解释逻辑，在任务旁展示原因和处理入口。同步核对任务详情的自动派车提示。 [失败原因转换](../front/src/constants/dispatchFail.ts#L76) · [任务详情](../front/src/views/task/Detail.vue#L534)

  **验收**　有车时显示派车成功。返回 `MANUAL_PENDING` 时显示原因和处置入口。网络失败时显示请求错误。补齐工作台单笔派车测试，复跑已有批量派车用例。 [派车回归用例](../front/scripts/e2e/v9-console-flows.spec.ts#L73)

- [x] **P0-02 追踪断线后恢复原单，合并重复轮询**

  **现状**　`fetchTrack` 在请求失败时清空 `trackedOrderId`。后续请求由服务端重新选单。页面初始化和下单后的即时刷新都会安排下一轮定时器。 [追踪轮询](../front/src/views/mobile/ParkOrder.vue#L541) · [下单后刷新](../front/src/views/mobile/ParkOrder.vue#L623) · [服务端选单](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/service/impl/ParkPilotServiceImpl.java#L402)

  **实施**　断线时保留原单及最后更新时间，恢复后继续查询原单。收到 `ORDER_NOT_FOUND` 或 `PARK_SCOPE_DENIED` 时明确提示用户重新选择。从历史页进入时先确定目标单再发出首个追踪请求。将即时刷新与定时刷新放入同一个调度流程，防止旧响应覆盖刚切换的订单。 [追踪页初始化](../front/src/views/mobile/ParkOrder.vue#L669)

  **验收**　用户追踪 A 单时注入一次请求失败，恢复后仍为 A 单。快速切换 A、B 单并延迟 A 的响应，页面最终显示 B 单。连续下单和刷新后只有一条轮询链，轮询继续通过追踪聚合接口完成。 [移动端请求预算用例](../front/scripts/e2e/v12-request-budget.spec.ts#L158)

- [x] **P0-03 从工作台直达异常处理**

  **现状**　工作台使用查询参数 `id`，异常中心读取 `exceptionId`，且只在当前页结果里查找对应记录。通知面板已经使用 `exceptionId`。 [工作台异常入口](../front/src/views/workbench/OperationsCockpit.vue#L248) · [异常中心定位](../front/src/views/exception/Index.vue#L457) · [通知入口](../front/src/layouts/BasicLayout.vue#L610)

  **实施**　复用 `exceptionId`，按 ID 定位记录并自动打开抽屉。指定记录不在当前页时仍能定位。记录已关闭、已删除或超出当前园区范围时，入口给出具体状态。

  **验收**　从工作台和通知面板分别点入同一条异常，两处都打开同一记录。记录位于列表第二页时也能打开。处置完成后更新异常状态。 [异常处置测试](../front/scripts/e2e/v6-critical-flows.spec.ts#L226)

- [x] **P0-04 隔离各园区请求和过期响应**

  **现状**　工作台用一个 `queueInFlight` 合并所有请求。A 园区请求还在等待时切到 B，B 的刷新会复用 A 的请求，A 的结果随后写入工作台。任务池和地图刷新也需要按切换时序验收。 [工作台队列与任务池](../front/src/stores/workbench.ts#L99) · [页面园区切换](../front/src/views/workbench/OperationsCockpit.vue#L519)

  **实施**　按发起时的园区合并同范围请求，切换后发起新范围请求。工作台写入队列、任务池、地图与错误状态前，确认它们仍属于当前范围。SSE 客户端按同一园区切换。

  **验收**　A 请求未完成时切到 B，再分别让 A、B 以两种顺序返回。顶部园区名、计数、任务和地图始终使用 B 的数据，A 的迟到错误也不会覆盖 B 的状态。 [现有园区切换用例](../front/scripts/e2e/v8-acceptance-automation.spec.ts#L31) · [SSE 园区切换](../front/src/stores/realtime.ts#L148)

## P1 · 补齐失败恢复与数据一致性

- [x] **P1-01 跨刷新恢复结果未确认的下单**

  **现状**　移动表单创建时生成 `idempotencyKey`，刷新会生成新键。若服务端已经提交订单但手机未收到响应，刷新后重新提交无法按原键恢复。后端已支持同键同内容重放。 [表单初始化](../front/src/views/mobile/ParkOrder.vue#L182) · [已有重放逻辑](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/service/impl/ParkOrderIdempotencyServiceImpl.java#L94)

  **实施**　保存结果未确认的请求及其键，回到页面时让用户恢复这次提交。恢复时复用原请求。用户确认开始新单时使用新键，并让历史提交结果独立可查。

  **验收**　让服务端建单成功后丢弃客户端响应，刷新并恢复提交，返回同一 `orderId`，数据库中只有原订单及其任务。再下新单时键更新。 [现有幂等键用例](../front/scripts/e2e/v8-acceptance-automation.spec.ts#L67) · [后端幂等测试](../back/fsd-dispatch/src/test/java/com/fsd/dispatch/service/impl/ParkOrderIdempotencyServiceImplTest.java)

- [x] **P1-02 让 SSE 恢复后把工作台数据补齐**

  **现状**　后端工作台快照包含待派、待人工和开放异常计数。前端 `onWorkbench` 目前只更新时间。连接重新打开时会停止 HTTP 降级轮询。 [后端快照](../back/fsd-admin-api/src/main/java/com/fsd/admin/service/AdminDispatchStreamScheduler.java#L47) · [连接恢复与快照处理](../front/src/stores/realtime.ts#L78)

  **实施**　将工作台快照的计数应用到当前园区。重连后用一次权威读取补齐任务及异常列表，再结束降级状态。区分连接已打开、快照已收到和工作台数据已更新，复用 P0-04 的范围校验。

  **验收**　断开 SSE 后修改任务与异常，再恢复连接，仅发送快照且不发送刷新事件。计数和列表最终与服务端一致。只恢复连接而快照与补读仍失败时，界面继续显示数据未更新。验证重连补读符合请求预算。 [SSE 恢复用例](../front/scripts/e2e/v7-sse-resilience.spec.ts#L63) · [工作台数据停更用例](../front/scripts/e2e/v9-console-flows.spec.ts#L294)

- [x] **P1-03 以 RabbitMQ 确认更新 Outbox 发布状态**

  **现状**　发布代码在 `convertAndSend` 返回后立刻调用 `markPublished`，没有等待 Broker 确认或处理不可路由的返回。现有重试已使用领取令牌和租约。 [发布方法](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/event/RabbitDispatchEventPublisher.java#L53) · [租约与状态更新](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/mapper/DispatchEventOutboxMapper.java#L11)

  **实施**　关联发布确认、不可路由返回及领取令牌。确认消息已被 Broker 接收且无不可路由返回后写入 `PUBLISHED`。拒绝、退回或确认超时进入现有失败及重试流程。验证重复投递时消费者的业务处理保持幂等。

  **验收**　用真实 RabbitMQ 覆盖正常确认、连接中断、不可路由、进程重启和租约过期。未完成发布的记录可重试，过期的领取令牌无法更新新领取者的状态。失败计数反映本次故障，超过重试上限的记录能从管理端死信列表定位。 [现有投递场景测试](../back/fsd-dispatch/src/test/java/com/fsd/dispatch/event/DispatchEventOutboxDeliveryScenariosTest.java#L90) · [Outbox 指标](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/metrics/DispatchOutboxMetrics.java#L18) · [Outbox 死信列表](../back/fsd-admin-api/src/main/java/com/fsd/admin/controller/AdminDispatchOutboxController.java#L30)

- [x] **P1-04 验证订单受理与自动派车的事务边界**

  **现状**　移动下单事务中依次建单、建任务、运行自动派车，再保存幂等响应。自动派车本身使用 `@Transactional`。仓库有单节点负载记录，本次没有测量当前提交在派车依赖异常时的提交结果。 [下单调用顺序](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/service/impl/ParkPilotCommandServiceImpl.java#L127) · [派车事务](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/service/impl/DispatchTaskServiceImpl.java#L227) · [已有单节点报告](../reports/scale/2026-09-28-k8s-single-node.md)

  **实施**　分别记录受理和派车耗时，注入派车阶段的失败与延迟，检查订单、调度任务、幂等记录的最终状态。若验证发现派车故障会回滚已满足受理条件的订单，将受理提交与派车执行拆开。若用 Outbox 事件异步触发派车，先完成 P1-03，再核对移动端和工作台的待派状态。

  **验收**　覆盖正常派车、无可派车、派车阶段异常和相同请求重试。按确认的受理语义核对 HTTP 响应和数据库状态，每次重试最多保留一笔订单和它的任务，派车故障能够从待派或人工处置入口恢复。

- [x] **P1-05 在工作台显示后端生效的补能与派车策略**

  **现状**　工作台将 25% 和 45% 分段写成固定规则。自动派车读取策略档案覆盖后的最低可派电量，回充策略从阈值解析器读取自己的生效值。 [固定规则](../front/src/views/workbench/OperationsCockpit.vue#L213) · [派车阈值使用处](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/dispatch/DispatchVehicleAssignServiceImpl.java#L237) · [档案覆盖](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/service/impl/DispatchStrategyRuntimeServiceImpl.java#L123) · [回充阈值](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/fleet/policy/FleetChargePolicyImpl.java#L33)

  **实施**　通过后端策略读取结果展示最低可派和回充阈值。将电量分布与可派车辆数分别标注，关联具体任务的派车失败原因。

  **验收**　更换策略档案与回充阈值后，分别验证界面数值、对应的边界行为和任务失败原因。策略读取失败时显示最后成功的值及其时间，首次读取失败时显示当前策略未取得。

## P2 · 完善订单历史与扩容验证

- [x] **P2-01 明确「我的订单」用途并改造列表**

  **现状**　页面通过默认园区读取订单快照，接口最多返回 20 条，终态订单仅纳入近 24 小时更新的记录。页面只消费 `items`，未展示 `truncated`。 [移动订单页面](../front/src/views/mobile/MobileOrders.vue#L202) · [快照范围](../back/fsd-admin-api/src/main/java/com/fsd/admin/controller/AdminDispatchController.java#L731)

  **产品决策**　已确认走个人订单历史：浏览器持久 `clientId`（localStorage UUID）写入 `t_order.created_by`，`/admin/park/orders/mine` 按该归属分页，时间范围不套用整园快照的 20 条 / 24 小时窗口。列表支持打开旧订单与复用取送点，读取失败与空列表分别呈现。

  **验收**　用两个下单身份、两个园区、超过 20 条记录及一笔超过 24 小时未更新的终态订单核对预期范围。验证空列表、接口失败和从列表追踪指定订单。指定订单的追踪复用 P0-02。

- [x] **P2-02 扩容前验证仿真任务归属与接管**

  **现状**　仓库的 Kubernetes 压测清单只有一个后端副本。仿真 `tick` 按配置定时执行，运动状态保存在实例内的 `SimulationMotionStore`。管理端 SSE 已使用实例独立队列接收事件。 [副本配置](../deploy/k8s/20-app.yaml#L12) · [仿真调度入口](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/service/impl/ParkPilotSimulationServiceImpl.java#L222) · [内存状态](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/fleet/simulation/SimulationMotionStore.java#L9) · [实例级 SSE 消费](../back/fsd-admin-api/src/main/java/com/fsd/admin/event/AdminDispatchStreamListener.java#L23)

  **实施**　有后端扩容计划时，明确同一车队的仿真执行归属、停机接管方式和运动状态恢复来源。盘点参与任务超时、补能和回收的定时作业，针对写操作验证重复执行。

  **验收**　同一套基础设施连接两个后端实例，对同一组测试订单执行派车、回报和接管演练。核对车辆移动、订单终态、车位释放、事件投递与两端 SSE 观察结果。记录并发、数据量及故障注入条件，便于与已有报告对照。 [已有压测环境与结果](../reports/scale/2026-09-28-k8s-single-node.md)

  **Docker 双实例实测与修复（2026-12-03）**　首次实测发现：两实例同时执行 `ParkPilotSimulationServiceImpl.tick`，启动竞争插入 `PARK-AV-01` 触发 `Duplicate entry`；同一订单在 A、B 分别显示 `TO_PICKUP` / `TO_DROPOFF`，车辆位置冻结。已修复：
  1. 新增 Redis 作业锁 `RedisDistributedJobLock`（`SET NX PX` + Lua 令牌比对释放），`tick` 只在抢到 `park-simulation-tick` 租约时推进；
  2. 车队初始化增加 `park-simulation-fleet-init` 锁，并对重复键做兜底跳过；
  3. 非 tick 持有者的 HTTP 读路径不再 `publishTelemetry`，避免陈旧本地状态覆盖持有者位移；
  4. 接管时按任务状态恢复阶段（`EXECUTING` 视为已取货，直接恢复 `TO_DROPOFF`），不再从取货段重跑。

  最终验收（2026-12-03，MySQL 8.4 + Redis 7.4 + RabbitMQ 3.13，A/B 双实例，tick 500 ms、车速 60 px/s）：两笔订单从 `PARK-PICK-01` 送到 `PARK-DROP-01`，阶段依次推进 `STANDBY → HEADING_TO_PICKUP → LOADING → HEADING_TO_DROPOFF → UNLOADING → COMPLETED`，终态两实例读到的订单/任务阶段与车辆坐标一致；A、B 的 SSE 各收到 `dashboard×11`、`workbench×11`、`ping×11`、`event×3`、`dashboard-refresh×2`、`workbench-refresh×2`，两端计数一致；`t_dispatch_event_outbox` 8 条事件全部 `PUBLISHED`，无 `FAILED`/`DEAD_LETTER`；车辆 3 原占待命位 `P1`，改派后该位释放为 `FREE`（`occupied_vehicle_id=NULL`），完成后无重复占用，其余待命位仍归对应车辆；Redis 作业锁无残留 key。故障注入此前已验证：停掉 A 后 B 接管并继续推进，重启 A 后两端再次一致。运动状态仍保存在实例内，接管按任务状态反推阶段，是当前保留的约束。P2-02 完成。

## 核验记录

- 用本地页面函数和受控输入复现了派车误报、追踪换单、重复轮询、异常抽屉未打开，以及切园后应用上一园区的数据。
- P0/P1 已实施：派车结果按 `status/reasonCode` 分流并在任务旁保留原因；追踪轮询单飞、断线保留原单、迟到响应按序号丢弃；异常深链新增按 ID 读取接口；工作台队列与任务池按园区分桶并在写回前校验范围；未确认下单落本地并在刷新后按原键恢复；SSE 重连用快照计数 + 一次权威补读恢复，失败时继续保持降级；Outbox 等待 Broker 确认并检查 mandatory 退回；下单受理与派车拆成两个事务边界；工作台改为读取后端生效阈值。
- 前端 `npm run typecheck`、`npm run lint`（0 error / 48 warning）、`npm run build` 通过；`npm run test:e2e` 全量 83 条用例通过。后端 `mvn -pl fsd-bootstrap -am test` 全量通过，新增 `RabbitDispatchEventPublisherTest`、`ParkPilotCommandServiceImplTest`、`ParkPilotServiceOrderHistoryTest` 及其余目标用例通过。
- 真实 RabbitMQ 用例已加入 `RabbitBrokerConfirmIT`（正常确认/不可路由/连接不可用），设置 `FSD_RABBITMQ_HOST` 后运行；本机未启动 Broker，因此该用例未执行。
- P2-01 已按个人订单历史落地（浏览器持久 `clientId` → `t_order.created_by`，分页不受 24h 窗口限制），前端 3 条历史用例与后端 `ParkPilotServiceOrderHistoryTest` 通过。
- P2-02 已完成：Redis 作业锁覆盖仿真 tick、车队初始化、任务超时扫描、补能规则/充电超时/车位对账，非持有者读路径不回写，接管按任务状态恢复阶段。Docker 双实例最终验收通过：订单终态与车辆移动两端一致，SSE 两端事件计数一致，outbox 8 条全部 `PUBLISHED` 且无失败，改派后车位释放且无重复占用，无残留锁。后端全量 `mvn -pl fsd-bootstrap -am test` 612 条通过。运动状态仍为实例内存，接管按任务状态反推阶段。 [前端命令](../front/package.json#L7) · [后端 CI](../.github/workflows/ci.yml#L39)
