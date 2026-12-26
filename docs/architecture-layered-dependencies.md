# DispatchFlow 分层与模块依赖

## 当前边界

后端采用模块化单体。fsd-common 提供跨模块基础类型，fsd-order 管理订单，fsd-vehicle 管理车辆，fsd-dispatch 负责调度、路线、能源和车队适配，fsd-admin-api 负责管理端接口编排，fsd-bootstrap 负责 Spring Boot 组装。

## 依赖规则

1. fsd-common 不得依赖业务模块。
2. fsd-order 和 fsd-vehicle 不得互相依赖，也不得依赖 fsd-dispatch。
3. fsd-dispatch 的业务逻辑通过订单、车辆的服务接口和 DTO 读取数据。数据库内筛选和离线统计使用归属模块公开的只读查询，表名与存储字段由归属模块维护。
4. fsd-admin-api 通过业务服务编排请求。管理端控制器、调度器和服务都遵循同一条跨模块边界，Mapper 和 Entity 仅供所属模块使用。
5. fsd-bootstrap 是唯一的组装层，业务模块不得反向依赖 bootstrap。
6. 地图供应商、MQTT、Redis 等外部实现放在基础设施适配包中，领域服务依赖接口。

## 直接依赖

下表合并各模块 pom.xml 的直接依赖、生产 Java 源码和 MyBatis XML 的跨模块引用。fsd-bootstrap 对 fsd-order 的直接依赖仅见于 Maven 声明。

| 模块 | 直接依赖的仓库内模块 |
| --- | --- |
| fsd-bootstrap | fsd-admin-api、fsd-dispatch、fsd-order、fsd-vehicle、fsd-common |
| fsd-admin-api | fsd-dispatch、fsd-order、fsd-vehicle、fsd-common |
| fsd-dispatch | fsd-order、fsd-vehicle、fsd-common |
| fsd-order | fsd-common |
| fsd-vehicle | fsd-common |
| fsd-common | 无 |

## 前端和运行时依赖

- Vue 页面通过 Pinia 或 API 模块发起请求。`front/src/utils/request.ts` 处理认证头、CSRF、文件下载和业务错误，`front/src/requestEffects.ts` 处理提示、错误记录、会话清理及园区重置。`main.ts` 在首次路由导航前安装这些处理器。认证失效时管理端跳转登录页，移动端访客留在原页。
- `FsdCoreApplication` 扫描业务组件和 Mapper。`OpenApiAuthInterceptor` 从请求头取值，调用 `OpenApiAccessService` 校验、限流和记录使用情况。车辆网关由 `VehicleCredentialService` 返回车辆快照。
- 本地 `docker-compose.yml` 提供 MySQL、Redis 和 RabbitMQ。调度通过 MyBatis-Plus 访问共享数据库，使用 Redis 管理锁和运行态，通过 RabbitMQ 发布事件。
- `geo-py/fsd_geo/app.py` 暴露 FastAPI 空间查询，使用 PostGIS。`GeoQueryService` 通过 `GeoServiceClient` 访问它。`fsd.geo-service.enabled` 默认关闭，关闭或远端不可用时走本地计算。

## 订单和车辆边界

| 业务 | 公开接口 | 数据和行为 |
| --- | --- | --- |
| 派车、批量撮合、仿真 | `OrderQueryService.getOrder` | `OrderSnapshot` 携带站点、路线、重量、优先级和任务关联。`OrderStateService` 管理订单状态变更。 |
| 订单跟踪和历史 | `recentOrders`、`pageClientOrders` | 整园快照只取最近 60 个候选，终态按 24 小时过滤。移动追踪取请求数量的三倍作为候选。个人历史按 `created_by` 和可选园区分页。 |
| 站点与线路容量 | `orderIdsAtStation`、`orderIdsOnRoute` | 订单模块查未删除订单 ID，调度模块按 ID 和活动任务状态计数。 |
| 车队查询与控制 | `FleetVehicleQueryService`、`VehicleService` | `FleetVehicle` 传递坐标、链路、电量、载重和任务信息。监控兼容 `deleted` 为空的旧车辆。仿真写回按当前任务校验，只写运行字段，避免旧快照覆盖新派单。 |
| 车辆建档、凭证和维保 | `VehicleAdminManageService` | 车辆模块持有事务与持久化逻辑，通过本模块定义的 `VehicleParkLookup` 校验园区。调度模块的 `ParkStationServiceImpl` 实现该接口，Spring 按类型注入。 |
| 健康与轨迹 | `DispatchAdminQueryService.vehicleIncidents`、`FleetTelemetryPersistenceService.history` | 调度模块提供异常与失败任务计数、按时间排序的历史轨迹。管理端组合维保次数和电量生成健康评分。 |

## 工作台调用链

前端在 `front/src/main.ts` 注册 Pinia 和 Vue Router。`front/src/stores/workbench.ts` 调用 `front/src/api/dispatch.ts`，由 `front/src/utils/request.ts` 中的 Axios 实例使用 `/api` 前缀。

| 请求 | 管理端入口 | 业务层职责 |
| --- | --- | --- |
| `GET /api/admin/dispatch/workbench` | AdminDispatchController | DispatchAdminQueryService.getWorkbench 汇总干预队列、车辆快照、车队指标和园区布局。FleetChargePolicy 直接用电量判断可派性。 |
| `POST /api/admin/dispatch/task-pool/query` | AdminDispatchController → AdminQueryFacadeService | DispatchAdminQueryService.queryTasks 负责分页，OrderQueryService.findDispatchOrders 批量提供园区、优先级和路线。 |
| `GET /api/admin/dispatch/decisions` | AdminDecisionSnapshotController | DispatchDecisionQueryService.latest 按任务或订单读取快照，解析评分分项，优先使用任务 ID。 |
| `GET /api/admin/dispatch/outbox/dead-letters` | AdminDispatchOutboxController | DispatchEventOutboxService.listDeadLetterEvents 返回死信摘要，消息正文留在调度模块。 |
| `GET /api/admin/park/metadata` | AdminDispatchController | ParkStationService.findParkMetadata 返回园区坐标和尺寸。省略园区 ID 时只取显式默认园区。 |
| `GET /api/admin/park/map-releases/history` | AdminMapReleaseController | MapReleaseService.history 按发布时间倒序返回 MapReleaseVersion，保留历史版本的字段和空值。 |

## 跨层约束

- 全局搜索分别调用 OrderAdminQueryService、DispatchAdminQueryService 和 VehicleAdminQueryService。任务搜索、分页、状态汇总和操作日志按园区筛选时共用 `DispatchTaskMapper.activeTaskScope`。任务列表只批量加载当前页任务的开放异常。
- AdminParkScopeService.matchesTask 按任务主键回溯订单。车辆归属和提优通过 findActiveTask 读取 `deleted = 0` 的任务。车辆列表和快照共用园区判定顺序，依次检查车辆园区、当前订单、当前任务、业务默认园区。
- OrderQueryService.findOrderCreation 为任务时间线读取历史订单创建事件。异常列表按订单 ID 批量读取未删除订单，异常详情沿用相同的园区判据。
- DispatchExceptionResolutionService 负责单条异常的校验、改派与解决顺序，批量处理调用 DispatchExceptionService.resolveExceptions。
- DispatchTaskServiceImpl.autoAssignTask 通过 selectBestVehicleForTask 传入当前任务 ID。写快照时 DispatchDecisionSnapshotService 接收 DecisionOrder，首次选车即可关联任务。历史数据中缺少任务 ID 的快照可按订单查询。
- 批量派车通过 DispatchPlanningService.findTask 读取任务，通过 orderForMatching 获取撮合顺序。数字孪生预评估调用 previewOrder 做只读评分，预约和状态写入由实际派车流程负责。

## 共享数据库中的只读查询

订单和车辆模块在各自的 `src/main/resources/mapper` 下发布 MyBatis SQL 片段。调度 Mapper 通过 `<include>` 引用，在同一条 SQL 中完成过滤、聚合或条件更新。运行时依赖同一数据源和 MyBatis 配置。

| 查询 | 归属和使用方式 |
| --- | --- |
| 园区任务 | `OrderScope.activeIdsInPark` 按 `parkId` 返回未删除订单 ID。任务池分页前先过滤，SSE 用一次条件聚合统计待派与待人工处理任务。 |
| 开放异常 | `DispatchExceptionRecordMapper.openScope` 同时使用 `OrderScope.activeIdsInPark` 与 `VehicleScope.activeIdsInPark`。订单或车辆任一命中即可，计数和预览共用条件，预览最后再限行。 |
| 操作日志 | `DispatchTaskOperateLogService.queryPage` 在数据库计数和分页，CSV 导出复用筛选条件。指定园区或车辆时要求任务有效，全局审计可查看任务缺失或软删除的历史记录。 |
| 补能位对账 | `VehicleScope.activePositions` 提供有效车辆 ID 和两轴坐标。`ParkingSlotMapper` 在扫描和释放时都核验补能桩、车位状态、充电会话和车辆位置。更新还校验原占用车辆。 |
| 离线决策回放 | `DecisionReplay` 使用 `OrderStatusReport` 和 `VehicleStatusReport` 读取状态分布。车辆模块优先统计 `online_status`，兼容使用 `status` 的旧回放库。 |

## 持久化依赖检查

统计范围为 `src/main/java` 内显式导入其他模块 Mapper 和 Entity 的语句。每格为导入数 / 文件数。

| 引用方向 | e408208 | 当前 |
| --- | ---: | ---: |
| 管理端 → 业务模块 | 129 / 29 | 0 / 0 |
| 其中管理端控制器 → 业务模块 | 8 / 4 | 0 / 0 |
| 调度 → 订单、车辆 | 62 / 45 | 0 / 0 |
| 组装层 → 业务模块 | 3 / 2 | 0 / 0 |

在仓库根目录运行 `python scripts/architecture/check-module-dependencies.py --check-layers`，与 CI 一致。`--strict` 是同一检查的别名，`--details` 展开持久化导入明细。

- 检查 Maven、Java、MyBatis XML 的依赖方向，以及跨模块的实现类、Mapper 和 Entity 引用。管理端控制器及未使用本模块 Mapper 的服务和调度器另有 MyBatis-Plus 限制。
- 根据实体的 `@TableName` 确定表归属，检查 Java 字符串、文本块和 Mapper XML 中静态 SQL 的跨模块表引用。调度 XML 可引用订单和车辆模块的 `read` 命名空间。
- 前端 `npm run lint` 检查 API 和请求工具对 Store、路由及页面的反向导入。
