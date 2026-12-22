# DispatchFlow 分层与模块依赖

## 当前边界

后端采用模块化单体。fsd-common 提供跨模块基础类型，fsd-order 管理订单，fsd-vehicle 管理车辆，fsd-dispatch 负责调度、路线、能源和车队适配，fsd-admin-api 负责管理端接口编排，fsd-bootstrap 负责 Spring Boot 组装。

## 依赖规则

1. fsd-common 不得依赖业务模块。
2. fsd-order 和 fsd-vehicle 不得互相依赖，也不得依赖 fsd-dispatch。
3. fsd-dispatch 新代码只能通过订单、车辆的应用服务和稳定 DTO 读取数据，禁止直接引用对方 Mapper 和 Entity。
4. fsd-admin-api 只能调用业务模块公开的 Service/Query API，管理服务不得直接访问业务 Mapper。
5. fsd-bootstrap 是唯一的组装层，业务模块不得反向依赖 bootstrap。
6. 地图供应商、MQTT、Redis 等外部实现放在基础设施适配包中，领域服务依赖接口。

## 本轮解耦治理

仓库新增 scripts/architecture/check-module-dependencies.py。它扫描 Java import，输出跨模块依赖矩阵，并在 --strict 模式下阻止硬边界违规。

此前管理端园区范围判断、全局搜索的订单/车辆查询、任务详情站点信息查询、车辆路线画像、订单详情补全、订单时间段查询等已改为调用订单或车辆模块查询 API。全局搜索仍在订单和车辆模块内执行有界分页。

本轮将批量派车中的任务/订单读取与批量撮合编排收敛到 DispatchPlanningService。数字孪生预评估也经调度应用服务执行候选打分，并复用只读候选评分入口，避免仿真调用真实派车的预约和状态写入。车辆与订单查询 DTO 映射集中在各自模块内，减少重复转换逻辑。

当前扫描得到模块矩阵如下。

- fsd-admin-api 依赖 fsd-common、fsd-dispatch、fsd-order、fsd-vehicle。
- fsd-dispatch 仍依赖订单与车辆模块，现有领域服务和分配算法仍直接使用实体。
- fsd-order 与 fsd-vehicle 只依赖 fsd-common。
- fsd-bootstrap 负责装配管理端与业务模块。
- fsd-common 没有业务模块依赖。

管理端跨模块持久化 import 从本轮开始时扫描的 140 条降到 129 条，涉及文件从 32 个降到 29 个。剩余引用主要集中在调度管理查询、基础设施管理、分析报表、车辆维护以及任务/异常运营管理。边界扫描是静态 import 检查，不代表这些剩余依赖都可安全地按文件机械搬移。

下一步应按业务能力建立调度、基础设施、车队和分析查询 facade，并以应用服务返回稳定 DTO。之后再逐步把调度对订单和车辆模块的 Entity 依赖改为应用端口。现阶段不启用严格扫描，因为历史依赖尚未迁完。

运行检查：python scripts/architecture/check-module-dependencies.py

显示所有跨模块持久化引用：python scripts/architecture/check-module-dependencies.py --details
