# DispatchFlow

[![CI](https://github.com/1634594707/DispatchFlow/actions/workflows/ci.yml/badge.svg)](https://github.com/1634594707/DispatchFlow/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-21-orange.svg)](back/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.12-6DB33F.svg)](back/pom.xml)
[![Vue](https://img.shields.io/badge/Vue-3.5-42B883.svg)](front/package.json)
[![TypeScript](https://img.shields.io/badge/TypeScript-5.7-3178C6.svg)](front/package.json)
[![version](https://img.shields.io/badge/version-0.7.0-blue.svg)](CHANGELOG.md)

DispatchFlow 是面向园区短驳配送场景的无人车调度平台，覆盖
**移动端下单 → 自动/人工派车 → 车辆执行 → 全程监控 → 运营分析** 的完整闭环。
项目内置可重复的一键演示环境、车辆仿真、版本化地图数据与离线可用的本地路网。

## 核心能力

- **端到端调度**：订单受理、任务池、自动派车、改派、取消、异常重派与暂停派单。
- **地图发布治理**：对路网、方向、封路时段、围栏、站点、楼块与能源设施生成内容摘要；
  支持预览、发布、回滚与历史查询，未发布园区会被受理闸门拦截。
- **下单地址预检**：与正式受理共用判据的只读预检，返回实际交接点、服务时段、地图版本
  与拒绝原因；提交前可复核交接点是否变化。
- **路线安全**：起终点吸附、有向路网、车辆包络碰撞校验、建筑障碍物膨胀、路线审计与健康指标。
- **车辆与能源**：8 状态运行态、轨迹回放、充电/换电会话、低电量与异常处置。
- **可重复交付**：空库基线 + Flyway 升级链 + 版本化数据包 + 一键演示脚本。
- **移动端与 PWA**：响应式下单、订单追踪、分享位置、安装引导与离线壳。

## 功能范围

| 模块 | 说明 |
| --- | --- |
| 订单与任务 | 移动端下单、订单查询、任务创建、任务列表与详情、改派与取消 |
| 调度工作台 | 任务池、自动/手动派车、批量撤销、异常重派、暂停派单、失败原因解释 |
| 车辆管理 | 车辆列表与详情、车辆回报、运行态监控、轨迹回放、手动接管 |
| 园区基础设施 | 园区、站点、服务位、路网、围栏、停车位、充电桩、换电柜 |
| 地图发布 | 内容摘要预览、发布、回滚、历史版本、受理闸门 |
| 路线与预检 | 起终点吸附、碰撞校验、路线审计、地址预检、可送范围校验 |
| 能源与异常 | 充电会话、换电会话、异常记录、告警聚合与处置 |
| 运营分析 | 运营概览、充电报表、自定义报表、报表历史、调度助手 |
| 系统管理 | 登录认证、用户与角色、系统健康、集成配置、操作日志、通知设置 |
| GIS 与数字孪生 | 多园区总览、L0/L1/L2 图层、数字孪生轨迹回放 |
| Fleet 集成 | SIM / REAL 车辆链路、VDA5050 MQTT 配置与模拟脚本 |

## 技术栈

| 层级 | 技术 |
| --- | --- |
| 前端 | Vue 3.5、TypeScript 5.7、Vite 6、Ant Design Vue 4.2、Pinia、Leaflet / OpenStreetMap、Capacitor 8、PWA |
| 后端 | Java 21、Spring Boot 3.3.12、MyBatis-Plus、Flyway、SpringDoc OpenAPI |
| 数据与消息 | MySQL 8.4、Redis 7.4、RabbitMQ 3.13、Mosquitto MQTT |
| 工程化 | Maven 多模块、ESLint、vue-tsc、Playwright、JaCoCo、Checkstyle、SpotBugs |
| 部署与运维 | Docker Compose、Kubernetes、GitHub Actions、Prometheus、Nginx |

## 系统架构

```text
┌──────────────────────────────┐
│ front  Vue SPA               │
│ 管理端 / 监控大屏 / 移动端 PWA │
└──────────────┬───────────────┘
               │ HTTP / SSE
┌──────────────▼───────────────┐
│ fsd-admin-api                │
│ 管理端聚合 API / 鉴权 / SSE   │
└──────────────┬───────────────┘
               │
┌──────────────▼──────────────────────────────────────────┐
│ 领域模块                                                 │
│ fsd-order / fsd-vehicle / fsd-dispatch / fsd-common      │
│ 调度、车队运行态、园区设施、地理与路线、Outbox、仿真       │
└───────┬──────────────────┬──────────────────┬────────────┘
        │                  │                  │
┌───────▼────────┐ ┌───────▼────────┐ ┌──────▼─────────────┐
│ MySQL          │ │ Redis          │ │ RabbitMQ / MQTT    │
│ 业务状态 + Flyway│ │ 运行态缓存      │ │ 事件与车辆集成       │
└────────────────┘ └────────────────┘ └────────────────────┘
```

数据口径：**MySQL 是唯一真相**，Redis 只保存带 TTL 的运行态缓存，可随时从 MySQL 重建；
调度事件先写 Outbox，事务提交后再投递到 RabbitMQ。

## 项目结构

```text
DispatchFlow/
├── back/                         后端 Maven 多模块工程
│   ├── fsd-common/               公共枚举、异常、响应模型、安全配置
│   ├── fsd-order/                订单域
│   ├── fsd-vehicle/              车辆域
│   ├── fsd-dispatch/             调度、Fleet、园区设施、地理与路线
│   ├── fsd-admin-api/            管理端聚合 API
│   ├── fsd-bootstrap/            Spring Boot 启动模块
│   └── sql/                      空库基线、Flyway 升级链、种子与历史归档
├── front/                        Vue 管理端与移动端
│   ├── src/views/                页面视图
│   ├── scripts/e2e/              Playwright 端到端测试
│   └── android/                  Capacitor Android 工程
├── deploy/                       数据包、K8s 清单、发布包模板
├── docs/                         架构、路线图与运维文档
├── reports/                      压测、实验与验收报告
├── scripts/                      开发、演示、数据、验收与部署脚本
├── geo-py/                       地理数据处理与坐标转换工具
└── docker-compose*.yml           本地 / 演示 / 生产编排入口
```

## 快速开始

环境要求：Docker 24+；源码方式还需要 JDK 21、Maven 3.9+、Node.js 20+。

### 方式一：一键演示（推荐）

```bash
# Linux / macOS
bash scripts/demo/up.sh

# Windows PowerShell
powershell -ExecutionPolicy Bypass -File scripts/demo/up.ps1
```

脚本会完成空库基线、数据包装载、后端仿真与前端启动，并跑一遍
「登录 → 园区 → 车辆 → 下单 → 派车 → 追踪」冒烟。

| 入口 | 地址 |
| --- | --- |
| 前端 | `http://127.0.0.1:8081` |
| 后端 | `http://127.0.0.1:18080` |
| 重置演示数据 | `bash scripts/demo/up.sh --reset` 或 `up.ps1 -Reset` |

### 方式二：本地开发

```bash
# 1. 基础设施 + 后端（MySQL 3307 / Redis 6380 / RabbitMQ 5673 / API 8080）
docker compose up -d

# 2. 前端（另开终端）
cd front
npm install
npm run dev
```

前端开发地址为 `http://localhost:3000`，`/api` 会代理到 `http://localhost:8080`。

如需从源码启动后端，请使用仓库提供的开发入口，不要直接 `mvn spring-boot:run`：
`application.yml` 中的默认数据库/消息口令是刻意不可用的占位值，开发脚本会注入本地容器
对应的配置，并拒绝连接非回环地址。

```bash
# Linux / macOS
bash scripts/dev/run-backend-local.sh

# Windows
back\run-dev.ps1
```

需要演示订单时：

```bash
LOAD_DEMO_DATA=1 docker compose up -d
```

### 默认账号

| 角色 | 用户名 | 密码 | 权限 |
| --- | --- | --- | --- |
| 系统管理员 | `admin` | `admin123` | 完整权限 |
| 调度员 | `operator` | `operator123` | 派车、改派、异常处理 |
| 观察员 | `viewer` | `viewer123` | 只读 |

> 这些账号只用于本地与演示数据包。生产环境必须修改密码，并保持管理端鉴权开启。

## 配置

配置分三层，优先级从高到低：

1. 进程环境变量（Docker Compose / K8s / systemd 注入）
2. 仓库根 `.env`（本地开发，不提交）
3. `back/fsd-bootstrap/src/main/resources/application.yml` 的默认值

常用环境变量：

| 变量 | 说明 | 默认 |
| --- | --- | --- |
| `DB_HOST` / `DB_PORT` / `DB_NAME` | MySQL 连接 | `127.0.0.1:3307/fsd_core` |
| `REDIS_HOST` / `REDIS_PORT` | Redis 连接 | `127.0.0.1:6380` |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` | RabbitMQ 连接 | `127.0.0.1:5673` |
| `FSD_ADMIN_AUTH_ENABLED` | 管理端鉴权 | `true` |
| `FSD_ADMIN_TOKEN_HMAC_KEY` | 会话令牌签名密钥 | 空（生产必须设置） |
| `FSD_CORS_ALLOWED_ORIGINS` | 允许的前端来源，逗号分隔 | 空 |
| `MOBILE_ORDER_REQUIRE_KEY` | 移动下单是否要求 API Key | `true` |
| `FSD_MOBILE_ORDER_UNSAFE_NO_AUTH` | 显式允许匿名移动下单 | `false` |

前端支持**构建时变量**与**运行时配置**两种方式：

- 构建时：`front/.env.local`，参考 `front/.env.example`。
- 运行时：部署后编辑 `front/public/runtime-config.js`，参考
  `front/public/runtime-config.example.js`，无需重新打包。

地图默认使用 Leaflet 与 OpenStreetMap 瓦片，可通过 `VITE_MAP_TILE_URL` 配置自托管底图。
后端使用本地 OSM / 园区路网规划取送路径，车辆按道路折线行驶。路网不可达时返回任务失败原因。
地图显示边界将业务 GCJ-02 坐标转换为 WGS-84，点选后转换回业务坐标。

## 开发命令

### 后端

| 命令 | 说明 |
| --- | --- |
| `mvn -pl fsd-bootstrap -am test` | 运行测试 |
| `mvn -pl fsd-bootstrap -am verify -Pquality` | Checkstyle / SpotBugs / JaCoCo 质量门禁 |
| `mvn -pl fsd-bootstrap spring-boot:run` | 启动后端（需先注入正确环境变量） |
| `mvn -pl fsd-bootstrap -am clean package -DskipTests` | 构建可执行 JAR |

### 前端

| 命令 | 说明 |
| --- | --- |
| `npm run dev` | Vite 开发服务（3000） |
| `npm run build` | TypeScript 检查并构建生产包 |
| `npm run typecheck` | 仅类型检查 |
| `npm run lint` | ESLint |
| `npm run test:e2e` | Playwright 端到端测试 |
| `npm run perf:all` | 构建 + Lighthouse + 路由性能测试 |

### 数据库与迁移

```bash
node scripts/db/check-migration-names.js   # 迁移命名守卫
node scripts/db/build-baseline.js          # 重建空库基线
node scripts/db/verify-baseline.js         # 基线与历史链结构比对
node scripts/db/verify-data-packs.js       # 数据包幂等与完整性校验
```

- 空库只执行 `back/sql/baseline/schema.sql`（当前 V67），不重放历史迁移。
- 存量库继续使用 `back/sql/migrations/` 的 Flyway 链。
- 新迁移使用 `V<YYYY.MM.DD.NN>__<snake_case>.sql`，已应用迁移不可修改。
- 园区、站点、路网与演示业务数据放在 `deploy/data-packs/`，不写入迁移。

完整规则见 [back/sql/README.md](back/sql/README.md)。

## 部署

### 单机 / Docker Compose

```bash
cd /opt/dispatchflow
cp .env.production .env && chmod 600 .env
# 编辑 .env：数据库、Redis、RabbitMQ、MQTT、管理端密钥、域名与地图 Key
bash scripts/deploy.sh
curl -fsS http://127.0.0.1:8080/internal/actuator/health
```

生产编排入口为 [docker-compose.prod.yml](docker-compose.prod.yml)，入口由宿主机 Nginx
终止 TLS 并反向代理到前端容器。部署前请阅读 [scripts/deploy.sh](scripts/deploy.sh)
中的前置检查与阻断项。

### Kubernetes

`deploy/k8s/` 提供基础设施、应用、数据种子与压测清单；镜像构建见
[.github/workflows/publish-container.yml](.github/workflows/publish-container.yml)。

### 发布包

GitHub Release 工作流会构建后端 JAR、前端静态包、SQL 基线与数据包，并上传
`DispatchFlow-<tag>-bundle.zip` 等产物。

## 接口与入口

| 类型 | 地址 |
| --- | --- |
| 调度工作台 | `http://localhost:3000/workbench` |
| 多园区总览 | `http://localhost:3000/gis/park-overview` |
| 车辆监控大屏 | `http://localhost:3000/vehicle-tracking` |
| 地图发布 | `http://localhost:3000/infrastructure/map-releases` |
| 移动下单 | `http://localhost:3000/mobile/order` |
| Swagger UI | `http://localhost:8080/swagger-ui.html`（需开启） |
| OpenAPI JSON | `http://localhost:8080/api-docs`（需开启） |
| 健康检查 | `http://localhost:8080/internal/actuator/health` |
| Prometheus 指标 | `http://localhost:8080/internal/actuator/prometheus` |

管理端点默认只暴露在内网；`/internal/actuator/**` 不要直接对公网开放。

## 数据与第三方组件

- **OpenStreetMap**：本地路网与部分地理数据来自 OSM，遵循
  [ODbL](https://www.openstreetmap.org/copyright)。再分发或衍生数据时请保留署名与许可。
- **地图与道路** 使用 Leaflet、OpenStreetMap 和园区本地路网。存量数据库可重复执行
  `back/sql/seed/park_legacy_map_cleanup.sql` 清理历史派生路段，再装载当前 OSM 路网种子。
  自托管瓦片时通过 `VITE_MAP_ATTRIBUTION` 配置对应署名。
- **演示数据**：`deploy/data-packs/demo-business` 为合成数据，不含真实订单、用户或车辆信息。
- **品牌与地点**：演示数据使用 `PARK-*` 与园区通用口径；底图上的公开地点名称仅用于演示，
  不包含真实客户订单、用户或车辆信息。

## 安全

- 不要在 Issue、日志或提交中暴露真实密钥、令牌、证书或生产地址。
- 漏洞请通过 GitHub **Security → Report a vulnerability** 私密报告，详见 [SECURITY.md](SECURITY.md)。
- 生产部署请修改默认密码、启用鉴权、收紧 CORS，并限制管理端点访问。

## 贡献

欢迎提交 Issue 与 Pull Request。请先阅读 [CONTRIBUTING.md](CONTRIBUTING.md) 与
[CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)。

## 版本记录

版本变更见 [CHANGELOG.md](CHANGELOG.md)。当前版本：`0.7.0`。

## License

[MIT License](LICENSE) © 2026 DispatchFlow Contributors
