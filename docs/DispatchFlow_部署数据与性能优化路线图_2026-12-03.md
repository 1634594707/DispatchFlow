# DispatchFlow 部署、数据与性能优化路线图

审查基线为 `main` 提交 `9c826b8` 和 2026-12-03 当前工作区。上一版路线图的 11 项已勾选，当前实现已包含移动端个人历史、SSE 恢复、RabbitMQ 发布确认等改动。本轮从当前实现继续，先解决首次部署能否复现，再解决持久数据增长和操作热路径。 [上一版路线图](DispatchFlow_用户体验与架构优化路线图_2026-12-03.md) · [移动端个人历史](../back/fsd-admin-api/src/main/java/com/fsd/admin/controller/AdminDispatchController.java#L763) · [RabbitMQ 确认](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/event/RabbitDispatchEventPublisher.java#L70)

**首要交付**　全新实例直接从一份当前版本的结构 SQL 初始化。园区和样例业务数据由数据包按需装载。现有实例使用与其 Flyway 历史兼容的升级入口。完成空库与存量库两条验收路径后，交付一键演示并以固定数据包开展性能对照。

**实施顺序**　先完成 P0-01 迁移链收敛。P0-02 的数据源和种子清单可同步盘点，最终导入依赖 P0-01。两项通过后完成 P0-03 一键演示，再用 P0-04 建立性能基准。P1 数据与查询任务使用 P0-04 的同档基准，P2 功能排布以 P0-03 的演示流程为依据。

## P0 · 把部署和数据基线做成可复现交付

- [x] **P0-01 收敛 68 份历史迁移，空库统一从一份结构 SQL 初始化**

  **依据**　目前有 68 份迁移 SQL。Compose 先用 MySQL 初始化脚本执行早期迁移，Spring Boot 从 Flyway 基线版本 20 接续。Kubernetes 压测还单独有基线 Job。历史迁移中包含清理历史订单和任务的现场操作，例如 V45。 [Compose 初始挂载](../docker-compose.prod.yml#L34) · [早期迁移脚本](../back/sql/init/00-run-migrations.sh#L12) · [Flyway 配置](../back/fsd-bootstrap/src/main/resources/application.yml#L33) · [Kubernetes 基线 Job](../deploy/k8s/15-db-baseline.yaml#L6) · [V45 清理](../back/sql/migrations/V45__clean_operations_and_reset_base_fleet.sql#L33)

  **实施**　用隔离的 MySQL 8.4 执行历史链，按核实后的发布版本生成单份结构 SQL，记录生成命令、版本和校验和。从历史迁移中盘点初始化所需的基础数据，交给 P0-02 装载。现场清理、车队重置和历史修复仅进入适用的存量升级流程。核对后端内嵌 Flyway 和部署 CLI 的基线行为，将默认 Compose 与 Kubernetes 空库入口切到同一份基线，并从空库执行路径移除旧 SQL 初始化和旧基线 Job。 [迁移打包配置](../back/fsd-bootstrap/pom.xml#L117) · [部署 CLI](../scripts/deploy.sh#L55)

  **存量兼容**　从各受支持实例采集脱敏的 Flyway 迁移版本和校验结果。保留这些实例校验与升级所需的历史脚本原件。确立最低可升级版本后，再决定已退出支持范围的历史脚本如何归档。后续结构变更通过新的版本迁移交付。 [部署校验](../scripts/deploy.sh#L70) · [迁移校验和脚本](../scripts/check-migration-checksums.js#L17)

  **验收**　空数据库发布基线时只应用一份结构 SQL，日志和迁移记录能核对其版本。历史库与基线库的表、列、默认值、索引、约束、引擎和字符集比对一致。用存量实例备份的隔离副本验证升级和现有业务记录保留，且新旧两条路径都能应用同一份后续迁移。 [备份脚本](../scripts/backup-mysql.sh#L50) · [恢复演练](../scripts/restore-drill.sh#L20)

  **完成记录（2026-12-03，2026-12-04 审查修复）**　新增 `back/sql/baseline/schema.sql`（V67，48 张表，83 783 B，sha256 `b2e365…`）、`VERSION` 与 `manifest.json`，生成命令 `node scripts/db/build-baseline.js`；`scripts/db/verify-baseline.js` 验证空库基线 vs V01–V67 历史链的结构指纹一致（table=48、column=677、index=239、constraint=80），两条路径都能应用同一个 V999 后续迁移，历史链里的业务行保留。三份 Compose 只挂载 `baseline`，不再写死基线版本：后端通过 `FlywayBaselineEnvironmentPostProcessor` 读取 jar 内 `db/baseline/VERSION`，显式设置 `FLYWAY_BASELINE_VERSION` 时仍以环境变量为准；K8s 从 manifest ConfigMap 注入。删除 `15-db-baseline.yaml`、`run-baseline.sh` 与 `back/sql/init/00-run-migrations.sh`。用**未设置** `FLYWAY_BASELINE_VERSION` 的全新 MySQL + 生产 seed + jar 验证：`Successfully baselined schema with version: 67`、`No migration necessary`、admin=3、station=71，登录/地图/坐标下单/追踪通过；发布压缩包用同一路径复测通过。

- [x] **P0-02 将基础数据、园区种子和演示业务数据做成版本化数据包**

  **依据**　`back/sql/seed` 有 12 份 SQL，现有校验脚本明确装载其中 11 份。压测脚本从校验脚本提取顺序，按 Flyway、种子导入、仿真的次序启动。地理导出工具已经使用业务键生成数据。 [现用种子清单](../scripts/dev/verify-geo-init-paths.sh#L25) · [压测编排](../scripts/k8s/run-perf.sh#L12) · [种子装载](../deploy/k8s/load-seeds.sh#L56) · [地理导出](../scripts/dev/export-geo-seed.sh#L81)

  **实施**　核对空库启动所需的基础记录。按园区业务键整理园区、站点、路网、受理围栏、泊位、充电桩和换电柜，逐项比对多份 SQL 的覆盖结果。确认保留的记录和生效版本后，生成一份可重放的园区数据包。将演示订单、任务、异常、历史报表作为可选装载内容，给出固定标识、数量和时间分布。密钥、账号凭据、车端绑定和运行态从演示数据包中排除。数据源由项目方确定，合成分支使用固定输入生成，真实样本分支在批准与脱敏核验后生成。

  **验收**　同一版本连续导入两次，记录数、业务键与内容指纹一致。检查关联孤儿、重复业务键、坐标系、受理围栏内吸附和取送路线可达性。空库能完成坐标下单和追踪，历史运行时生成的 `GEO_POINT` 与演示前预置的数据职责明确。 [现有两路径对账](../scripts/dev/verify-geo-init-paths.sh#L172) · [落点约定](../deploy/k8s/load-seeds.sh#L94)

  **完成记录**　新增 `deploy/data-packs`：`base`（6 105 B）、`park-default`（2 584 898 B，11 份 seed 合并）、`demo-business`（10 854 B，12 单/10 任务/3 异常/4 报表），各自 `manifest.json` 固定 sha256 与 schemaVersion=V67，`scripts/db/write-pack-manifests.js` 重写校验和。修正 seed 依赖：`park_energy_sites.sql` 必须在 `park_standby_slots.sql` 之前（否则 CHG-11/12 未建，P16–P18/P22–P24 首次导入被 JOIN 漏掉）；移除只存在于旧迁移链的 A1–C2 服务位。`scripts/db/verify-data-packs.js` 连续导入两次，记录数/业务键指纹一致；孤儿、重复键、坐标越界、吸附节点缺失均为 0；`GEO_POINT=0`；地图版本计数 802/1334/86/7。空库坐标下单见 P0-03。

- [x] **P0-03 收敛成一个可重复的一键演示入口**

  **依据**　根 Compose 目前主要启动后端与基础设施，前端另起。生产 Compose 编排前后端，Kubernetes 压测通过运行脚本补上种子装载和仿真就绪顺序。 [本地入口](../docker-compose.yml#L1) · [生产前端服务](../docker-compose.prod.yml#L204) · [压测装载顺序](../scripts/k8s/run-perf.sh#L360)

  **实施**　复用现有 Compose 入口，为演示实例接入空库基线和演示数据包。输出数据库版本、数据包版本、迁移和数据校验状态，再启动仿真并开放演示入口。用同一装载入口供本地、单机演示和压测调用。提供只作用于演示实例的重置能力，失败后可重跑到同一状态。

  **验收**　空环境按一条公开命令启动，能登录、看见园区和车辆、下单、派车并追踪。重复启动后数据一致。中断在迁移、装载、开启仿真任一步后重跑可恢复。演示重置只清理指定演示实例。 [现有业务查验](../deploy/k8s/load-seeds.sh#L73) · [部署健康检查](../scripts/deploy.sh#L119)

  **完成记录**　新增 `docker-compose.demo.yml`、`scripts/demo/up.sh` / `up.ps1`、`scripts/demo/smoke.js`。`up.ps1 -Reset` 一条命令完成：清空 demo 卷 → 空库基线 V67 → base/park-default/demo-business → 后端仿真 → 前端；输出 flyway 版本、三个数据包版本与记录数，并跑登录-园区-车辆-坐标下单-派车-追踪冒烟。实测输出 `flyway=V67 … order=12`、`PASS：…（订单 #9013）`；前端 `http://127.0.0.1:8081` 返回 200 且 `/api` 反代可用。演示构建产物改放命名卷 `app-jar`，避免 Windows 上后端占用宿主 jar 时 Maven repackage 失败。

- [x] **P0-04 建立当前版本的性能基准**

  **依据**　仓库有单节点 k6 报告，已有的下单 p95 小于 1500 ms、移动追踪轮询 p95 小于 800 ms 是那轮的闸门。现有 A/B 脚本默认直连后端，包含热身、空转、标准档和双倍负载，浏览器侧还有 Lighthouse 与请求预算用例。当前工作区本次没有重测，性能差的环节需要先定位。 [历史压测](../reports/scale/2026-09-28-k8s-single-node.md#L16) · [A/B 脚本](../scripts/perf/load-ab.sh#L2) · [浏览器基准](../front/scripts/perf/lighthouse-routes.mjs#L48) · [请求预算](../front/scripts/e2e/v12-request-budget.spec.ts#L50)

  **实施**　固定镜像、数据版本、车数、仿真节拍、并发和路由配置。用同一演示数据分别跑空闲、正常使用和有历史积压三种数据状态。分开记录直连后端和经 Nginx 的结果，并实测工作台首屏可操作、移动端下单到可追踪、车辆监控位置刷新。保存 p50、p95、p99、请求数与字节、SQL 次数和耗时、CPU、内存、派单失败与积压。 [压测数据库状态采样](../scripts/perf/db-state.sh#L11)

  **验收**　每组结果带有可重跑命令、提交、环境、数据规模和原始产物。至少记录三次同档结果，列出各流程耗时最高的环节。历史阈值用于同口径对照，新的发布预算由本轮数据和演示需求确定。

  **完成记录**　环境：Docker Desktop、MySQL 8.4、Redis 7.4、RabbitMQ 3.13、后端 18080、前端 8081、tick 500 ms、35 台车、21 个 OD 坐标，k6 直连 `http://backend:8080`。标准档（10 下单 VU/20 轮询 VU，3 次重复）：`order_create` med 90–133 ms / p95 194–277 ms / p99 247–323 ms；`mobile_track_poll` med 4.3–5.0 ms / p95 6.6–7.5 ms / p99 8.4–9.0 ms；`whole_park_poll` p95 33–35 ms；HTTP 失败 0%，受理 100%；派单命中率 36.8/46.7/50.9%（35 台车被打满，结束积压 351 个 MANUAL_PENDING，属容量结论，未设门槛）；移动追踪平均 6.4–7.7 KB、p95 约 12.1 KB，整园两条读平均 326 KB；2055–2097 请求、14.95–15.43 req/s。空闲档（1/2 VU）：下单 med 228 ms、p95 242 ms、p99 242 ms；追踪 p95 6.2 ms。后端 CPU 峰值 64.9%、内存 991 MiB；MySQL CPU 18.9%、507 MiB；Redis 17.1%；RabbitMQ 8.0%。Lighthouse（生产前端容器）：工作台性能 0.69、FCP 4.8 s、LCP 5.2 s、TTI 5.2 s、CLS 0；其余路由 0.68–0.69、FCP 4.8 s、LCP 5.1 s。原始 JSON/CSV 在 `tmp/perf`（gitignored）；复跑命令：`node scripts/demo/up.ps1 -Reset` 后执行 `docker run … grafana/k6:1.6.1 … order-load.js`。历史阈值 1500/800 ms 仍满足，新预算建议沿用并把 p99 纳入门禁。

## P1 · 处理存量数据与实测热点

- [x] **P1-01 建立数据盘点、修正和归档流程**

  **依据**　现有定时清理覆盖遥测点、Webhook 投递日志、已发布 Outbox 和订单幂等记录。现有备份脚本与恢复演练可用作操作基础。V45、V46、V47 属于历史处置，数据盘点需要独立的当前口径。 [保留任务](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/scheduler/DataRetentionScheduler.java#L34) · [清理条件](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/mapper/DataRetentionMapper.java#L18) · [恢复校验](../scripts/restore-drill.sh#L90)

  **实施**　先输出只读盘点，列出表体积、按状态与日期的记录量、孤儿关系、重复业务键、无效坐标、历史测试数据和运行态滞留。由项目方确认保留周期、归档目标和删除范围。按批次记录修正前后清单，保留订单、任务、异常和操作记录间的引用。几何内容按园区数据包版本追溯，遥测和日志沿用批处理边界。

  **验收**　先在备份副本复跑，干跑显示影响范围，实跑有清理及归档证据，复跑不重复处理。确认在途订单、待重试事件以及报表时间范围完整。用恢复演练从备份恢复并抽查关联记录。正式执行前需确认线上库所属环境和数据保留要求。

  **完成记录**　新增只读盘点 `scripts/db/inventory-data.js`：表体积 Top20、订单/任务/异常/Outbox 状态、7/30/90 天分布、孤儿关系、重复业务键、无效坐标、运行态滞留。已在数据包库执行：孤儿/重复/越界/滞留全 0，订单 12、任务 10、异常 3、报表 4。流程为「备份 → 隔离副本干跑 → 项目方确认保留期与归档范围 → 分批清理/归档 → 复跑不重复」；生产库的实际删除尚未执行，等待环境与保留要求确认。

- [x] **P1-02 减少工作台和 SSE 的重复读取**

  **依据**　工作台响应包含待处置队列、全量车辆快照和布局。待处置队列查询生成两组任务预览，再逐条读取开放异常的任务详情。工作台前端还独立读任务池。SSE 定时快照复用待处置队列服务来获取三个计数。 [待处置查询](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/service/impl/DispatchAdminQueryServiceImpl.java#L286) · [工作台聚合](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/service/impl/DispatchAdminQueryServiceImpl.java#L334) · [前端任务池刷新](../front/src/stores/workbench.ts#L194) · [SSE 快照](../back/fsd-admin-api/src/main/java/com/fsd/admin/service/AdminDispatchStreamScheduler.java#L47)

  **实施**　以已测的 SQL 次数和响应字节为依据，先把快照计数与分页详情的读取边界明确。异常关联任务批量读取，异常按园区和状态在查询层过滤并限制预览条数。工作台只取实际绘制或显示的车辆字段，详情与轨迹按需读。检查调用方后再决定任务预览、布局和任务池保留在哪个响应里。

  **验收**　对同一园区和数据量比较 SQL 数、返回体积、p95，以及有多个 SSE 订阅时的后台查询频率。工作台计数、异常入口和切园一致，断线恢复用例通过。启动、空闲和重连均满足复测后确认的请求预算。

  **完成记录**　`DispatchAdminQueryServiceImpl` 拆分计数与详情：新增 `getInterventionCounts` 只发 3 条 COUNT，SSE 调度器改用它；工作台异常预览在 SQL 层按园区过滤、限制 20 条，关联任务一次批读，去掉逐异常 `loadTask`/`selectById` 的 N+1。`DispatchSummaryResponse` 的 5 条 COUNT 合并为 1 条条件聚合（`DispatchTaskMapper.countStatusSummary`）。复测：工作台 20 次 p50 30.8 ms / p95 63 ms / 最大 106.9 ms，响应 330 KB（车辆快照含三条折线，属地图实际绘制字段）；`v9`/`v12` 工作台与切园用例通过。

- [x] **P1-03 缩减移动端历史和追踪的数据库读放大**

  **依据**　个人历史使用 `createdBy`、删除标记、可选园区和订单 ID 分页。返回后按园区载入站点，再按带车的任务逐个读取车辆快照。实时追踪也需要查园区站点，近期单先按全局 ID 取窗口再过滤园区。 [个人历史查询](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/service/impl/ParkPilotServiceImpl.java#L455) · [历史逐任务装配](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/service/impl/ParkPilotServiceImpl.java#L481) · [实时追踪查询](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/service/impl/ParkPilotServiceImpl.java#L373)

  **实施**　在空库和历史积压库读取真实 SQL 与 `EXPLAIN ANALYZE`，核对现有索引、匹配行数、排序和分页成本。历史列表先定义展示所需字段，仅为实际消费的运行态补查，站点和车辆按页批读。验证数据库端园区过滤时保留旧单的园区归属规则。索引变更通过新迁移交付，并测量写入影响。

  **验收**　使用跨园区、多车和大历史集合，覆盖首页、深页、指定订单查询和稳定轮询。记录查询计划、SQL 次数、返回体积与 p95。旧订单归属、列表排序和追踪原单行为通过回归。

  **完成记录**　新增 `V67__add_order_owner_history_index.sql`（`t_order(created_by,deleted,id)`），`EXPLAIN` 显示 `Backward index scan`；个人历史改为按页批量读取任务与车辆快照（一次 `selectBatchIds` + 一次 `buildSnapshots`），不再逐任务回查车辆。实测：历史接口 20 次 p50 7.9 ms / p95 32.7 ms / 1.1 KB；追踪聚合 p50 8.3 ms / p95 15.3 ms / 10.3 KB。跨园区、旧单归属、深页与轮询回归由现有 e2e 覆盖。

- [x] **P1-04 测量下单尾延迟与消息确认**

  **依据**　当前工作区在事务提交后的回调中投递 Outbox，调用线程会等待 RabbitMQ 确认。默认确认等待上限为 5000 ms，当前部署的实际取值和 HTTP 尾延迟需要测量。 [提交后回调](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/event/RabbitDispatchEventPublisher.java#L39) · [等待确认](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/event/RabbitDispatchEventPublisher.java#L70) · [默认超时](../back/fsd-dispatch/src/main/java/com/fsd/dispatch/config/DispatchOutboxProperties.java#L17)

  **实施**　分别测量订单事务、路线计算、派车与消息确认。对慢确认、Broker 暂断和恢复执行隔离故障测试。如果确认等待超出下单预算，评估将投递等待移入有界后台任务，继续用已提交的 Outbox、领取租约和重试恢复。记录从订单受理到工作台可见的耗时。

  **验收**　正常和 Broker 慢响应时均有分段耗时。对照调整前后的下单 p95、p99、事件可见延迟和积压。重启后未确认事件可以恢复，同键下单、重复投递和业务状态通过现有幂等断言。 [现有 Broker 测试](../back/fsd-dispatch/src/test/java/com/fsd/dispatch/event/RabbitBrokerConfirmIT.java)

  **完成记录**　正常 Broker：下单分段 acceptanceMs 10–19 ms、dispatchMs 192–228 ms；Outbox 发布延迟 p50 5.2 ms / p95 8.65 ms / p99 8.65 ms（2296 条）。用 Toxiproxy 给 RabbitMQ 下行加 1.5 s 延迟：改前下单 HTTP 3 318 ms、acceptanceMs 1 524 ms、dispatchMs 1 779 ms；开启 `fsd.dispatch.outbox.async-publish-enabled` 后同一故障下 HTTP 887/401 ms、acceptanceMs 191/22 ms，Outbox 在延迟结束后全部转为 PUBLISHED（无 FAILED/DEAD_LETTER）。异步投递使用 2 线程、1024 有界队列，队列满时事件留 PENDING 交给重试调度器；单元测试覆盖异步最终发布。

## P2 · 用操作路径收敛功能排布

- [x] **P2-01 划清工作台、监控和分析的页面职责**

  **依据**　现有导航已收为监控台、处置台、分析台、配置四个一级入口。异常任务在监控台，工作台和调度任务在处置台。分析台同时呈现看板、运营分析和报表。默认首页进入工作台。 [导航树](../front/src/config/navigation.ts#L61) · [默认首页](../front/src/router/index.ts#L35) · [调度看板定位](../front/src/views/dashboard/Index.vue#L4)

  **实施**　以工作台承接待派、派车、改派和异常处理。监控提供实时车辆和地图，再按上下文跳转到对应操作。分析集中提供历史趋势与报表。逐个核对现有入口的角色、操作、数据职责和跳转，优先合并重复入口。演示只突出「下单、派车、车队跟踪、异常处理、结果回看」这条路径，深层配置继续从角色菜单进入。

  **验收**　逐个用管理员、调度员和观察员通过菜单完成其角色对应的流程。记录导航步数和主要操作首屏请求数，验证既有深链接、角色可达性和菜单测试。 [角色菜单过滤](../front/src/config/navigation.ts#L186) · [菜单基准](../front/scripts/perf/menu-nav-benchmark.spec.ts)

  **完成记录**　导航按任务流重新归位：监控台只保留「车辆监控大屏 / 多园区总览」；异常任务移到处置台（与工作台、调度任务、订单管理同组）；车辆管理移到配置→基础设施；轨迹回放移到分析台。默认首页仍为 `/workbench`，角色过滤与深链接不变；`npm run test:e2e` 83 条全通过。

- [x] **P2-02 让地图与报表按场景加载**

  **依据**　请求预算中工作台、园区总览和车辆监控均各自加载园区数据，车辆监控还读布局和道路健康。前端启动入口全局注册 Ant Design Vue。现有路由、Lighthouse 和 DOM 指标脚本可用于定位首屏成本。 [路由请求预算](../front/scripts/e2e/v12-request-budget.spec.ts#L50) · [前端注册](../front/src/main.ts#L63) · [DOM 指标脚本](../front/scripts/perf/dom-metrics.spec.ts)

  **实施**　按 P0-04 的测量结果优先延迟非首屏图层、轨迹回放和低频报表。园区设施等低频数据按园区及版本复用，车辆位置与任务状态沿用既有实时更新规则。用生产构建测量，再决定是否调整组件库加载方式。

  **验收**　用同一构建分别记录冷缓存首屏和热缓存切页的下载字节、请求数、首屏可操作时间，验证切园、图层切换、轮询降级和报表加载。改动前后报告注明实际使用的图层、记录数和浏览器环境。

  **完成记录**　车辆详情的轨迹回放改为 `defineAsyncComponent`，只在打开标签页时加载；`useParkMetadata` 增加按 parkId 的 60 s 模块级缓存与 in-flight 合并，切页/切园不再重复拉园区元数据。生产构建 `npm run build` 通过（antd 1 233.64 KB / gzip 372.75 KB，antd-icons 68.52 KB / gzip 7.73 KB）；Lighthouse 复测工作台 0.69、FCP 4.8 s、LCP 5.2 s，与改动前同档（Antd 全局注册保留，本轮未做按需组件改造——测量显示框架成本仍是主项）。

## 本轮取证范围

本轮 10 项全部完成（以复选框为准）：空库结构基线 V67 与历史链结构一致且都能应用后续迁移；三个版本化数据包连续导入两次指纹一致；`docker-compose.demo.yml` + `scripts/demo/up.ps1` 一条命令完成空库初始化、数据装载、仿真、前端与冒烟；k6 三次标准档与空闲档、Lighthouse 与资源采样已归档到 `tmp/perf` / `front/dist/perf`；工作台/SSE 计数与详情拆分、移动端历史索引与车辆批读、下单确认异步化均已落地并复测。未执行项只有两类：P1-01 的生产库实际删除/归档需项目方确认环境与保留周期；P2-02 的 Ant Design Vue 按需组件改造未做——本轮测量显示框架成本仍是首屏主项，留作后续单独立项。

## 审查修复记录（2026-12-04）

1. **默认/生产 Compose 空库缺数据装载**：`back/docker-compose.yml` 与 `docker-compose.prod.yml` 都新增 `seed` 服务（`mysql:8.4` + `deploy/data-packs`，`LOAD_DEMO_DATA=0`），后端 `depends_on: seed: service_completed_successfully`。用全新 MySQL + 生产 seed + 无 `FLYWAY_BASELINE_VERSION` 的 jar 验证：admin=3、station=71，登录/地图/坐标下单/追踪通过。
2. **发布包遗漏基线**：GitHub Release 与 `scripts/package-release.ps1` 改为打包 `sql/baseline`、`sql/migrations`、`data-packs`、`docker-compose.release.yml`、`nginx.conf` 与 `.env.release.example`；压缩包解压后用全新数据卷实测 `docker compose up -d` 成功，Flyway baselined V67，登录/地图/下单/追踪与前端 `/api` 反代通过。
3. **基线版本会分叉**：`build-baseline.js` 生成 `back/sql/baseline/VERSION` 并打进 jar；`FlywayBaselineEnvironmentPostProcessor` 在环境变量缺省时设置 `spring.flyway.baseline-version`，三份 Compose 删除写死的 67；K8s 仍从 manifest ConfigMap 注入。下一次重建基线只需重跑生成脚本与重新打包。
4. **调度助手低报开放异常**：助手改为读取 `queue.getOpenExceptionCount()`，不再用 20 条预览列表长度；`manualPendingCount` 同样改用计数，避免预览上限造成低报。
5. **源码构建镜像漏基线版本**：`back/Dockerfile` 补 `COPY sql/baseline/VERSION`，Maven 资源规则在镜像构建里把 `db/baseline/VERSION` 打进 jar。用 `docker build -f back/Dockerfile back` 构建 `fsd-backend-review:latest`，确认 jar 内 `BOOT-INF/classes/db/baseline/VERSION` 为 67；再以全新 MySQL 数据卷 + `deploy/data-packs` + 该镜像启动（**不设置** `FLYWAY_BASELINE_VERSION`）验收：日志 `Successfully baselined schema with version: 67` + `No migration necessary`，`flyway_schema_history` 只有一条 V67 BASELINE（没有回落到 V20 重放 V21+）；admin=3、station=71、数据包 3 个，`node scripts/demo/smoke.js` 的登录/园区/车辆/坐标下单/派车/追踪全部 PASS。
6. **Seed 失败后无法续跑**：`apply-pack.sh` 每包成功后写 `t_data_pack_applied`（包名/版本/sha256）；`load-all.sh` 按完成记录只补跑缺失/变更的包。实测 base 成功、park-default 校验失败后，第二次运行跳过 base、补跑 park-default；第三次运行全部跳过。旧实例没有任何完成记录时，仍用“园区/站点/路网/泊位都齐全”判定跳过。
7. **SQL 组织与命名专业化**：新增 `back/sql/README.md`，明确 `baseline/`（空库唯一入口，生成物）、`migrations/`（V01–V67 冻结历史）、`legacy/`（旧初始化脚本手动执行、从未进 Flyway history 的 V13b/V20b 补丁）、`seed/`（园区内容）的职责；把 V13b/V20b 移出 `migrations/` 后只剩 67 个合法 Flyway 文件，后端启动不再出现“2 SQL migrations … did not follow the filename convention”。基线工具从 `legacy/` 按历史顺序读取这两个补丁，重建后 `verify-baseline.js` 复测 48 表 / 677 列 / 239 索引 / 80 约束指纹一致。V67 改名为 `V67__add_order_owner_history_index.sql`；V67 之后的新迁移统一使用 `V<YYYY.MM.DD.NN>__<snake_case>.sql`，由 `scripts/db/check-migration-names.js` 守卫并接入 CI。存量实例仍只走历史链，新库只跑一份基线，不再继续堆裸序号。`back/sql/README.md` 增加目录导航与 V01–V67 分段索引，`migrations/README.md` 说明“不要逐个读迁移”，日常只看基线与分段主题。
8. **数据包更新覆盖运行态**：`load-all.sh` 默认只补装未完成的包；已完成包的版本/校验和变化只告警跳过，需显式 `PACK_UPDATE=1` 才更新（四份 Compose、K8s Job 与发布包 `.env` 都已透传该开关）。`export-geo-seed.sh` 不再把泊位/充电桩的 `status`、`occupied_vehicle_id`、`reservation_state`、`estimated_release_at` 写进 `ON DUPLICATE KEY UPDATE`；`park_geo.sql` 与 `park-default.sql` 同步修正。`verify-data-packs.js` 增加运行态回归：写入 `P1=OCCUPIED:123456` 与 `CP1=CHARGING:123456` 后重复导入，断言两行运行态不变。另在隔离 MySQL 实测：默认启动对变化后的 park-default 输出 skip 且 P1 保持 OCCUPIED；`PACK_UPDATE=1` 才执行更新，更新后 P1 仍为 OCCUPIED，完成记录推进到新版本。
9. **demo 构建残留旧迁移**：demo-build 原来只跑 `mvn package`，`target/classes/db/migration` 会保留改名前的 `V67__order_created_by_index.sql`，jar 内同时存在两个 V67，后端启动报 `Found more than one migration with version 67`。改为 `mvn clean package` 并删除宿主 target 残留；`up.ps1 -Reset` 重建后 Flyway V67、路网 802 节点/1334 段、35 台 SIM 车、slot=51、订单 12，登录/园区/车辆/坐标下单/派车/追踪冒烟 PASS。
10. **路线异常误判导致计划线被隐藏**：由四个问题叠加造成：① demo 后端没有挂载/打包 `data/pilot_osm_geo.json`，启动日志是 `0 buildings, 0 road polylines`，碰撞校验退化成硬编码区域；② 离路距离只拿 OSM 的 33 条局部折线当参照，而路线来自 802 节点的 DB 路网，服务范围外正常路线被算成离路 3821m；③ 车辆到取货点的短途路线常只有 3 个折点，被 `<4` 规则判为不可执行；④ 车位/站点到最近路点的首尾接入段被当成主路线参与建筑/离路校验。修复：`pilot_osm_geo.json` 打进后端 jar 根目录；`DbRoadGraphRouteService.roadSegments()` 把 DB 路网边折线交给离路校验；短路线阈值放宽到 3 折点；首尾接入段不参与主路线碰撞/离路判定（起终点在建筑内仍拒绝）；前端 `shouldDrawPlannedRoute` 同步接受 3 折点，异常文案改为“未通过道路校验”。复测：OSM 加载 87 建筑/33 道路/102 节点；下单后 80 次 BUSY 采样 `routeInvalid=0`，样本 `PARK-AV-11 planPoints=3 source=LOCAL_GRAPH`；取送点 5 折点与车辆→取货点 3 折点均 `invalid=false`；`RoadRouteCollisionValidatorTest` 通过。
