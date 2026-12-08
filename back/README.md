# DispatchFlow 后端

基于 Java 21 与 Spring Boot 3.3 的模块化单体，承载订单、车辆、调度、园区地理、
地图发布、路线预检、异常处置与运营分析等能力。

## 模块

| 模块 | 职责 |
| --- | --- |
| `fsd-common` | 公共枚举、异常、API 响应模型、安全与坐标工具 |
| `fsd-order` | 订单受理、订单状态与查询 |
| `fsd-vehicle` | 车辆占用、执行回报与运行态 |
| `fsd-dispatch` | 调度任务、自动/人工派车、Fleet、仿真、园区设施、路网、地图发布、地址预检、Outbox 与异常 |
| `fsd-admin-api` | 管理端聚合 API、鉴权拦截、SSE 事件流、运营分析与系统管理 |
| `fsd-bootstrap` | Spring Boot 启动模块、配置装配与 Flyway 基线入口 |

`back/config/`、`back/mqtt/`、`back/observability/` 与 `back/scripts/` 存放运行配置、
MQTT 集成、可观测性资源与运维脚本，不是独立 Maven 模块。

## 环境要求

- JDK 21
- Maven 3.9+
- Docker 24+（本地基础设施与一键演示）
- MySQL 8.4、Redis 7.4、RabbitMQ 3.13（可由 Compose 提供）

## 快速启动

### 使用 Compose（推荐）

在仓库根目录：

```bash
docker compose up -d
```

会启动 MySQL、Redis、RabbitMQ、数据包装载与后端，API 默认在 `http://localhost:8080`。
需要演示订单时设置 `LOAD_DEMO_DATA=1`。

### 从源码启动

先启动基础设施：

```bash
docker compose up -d mysql redis rabbitmq
```

再使用开发入口启动后端：

```bash
# Linux / macOS（会校验目标地址必须是回环地址）
bash ../scripts/dev/run-backend-local.sh

# Windows
.\run-dev.ps1
```

不要直接执行 `mvn spring-boot:run`。`application.yml` 中的数据库与消息默认值是刻意
不可用的占位值，开发脚本会注入本地容器对应的配置；这样配置错误时会快速失败，而不是
静默连接到非预期实例。

手动构建与启动：

```bash
mvn -pl fsd-bootstrap -am clean install -DskipTests
mvn -pl fsd-bootstrap spring-boot:run
```

## 配置

配置优先级：环境变量 > 仓库根 `.env` > `application.yml` 默认值。

| 变量 | 说明 | 默认 |
| --- | --- | --- |
| `SERVER_PORT` | HTTP 端口 | `8080` |
| `DB_HOST` / `DB_PORT` / `DB_NAME` | MySQL 连接 | `127.0.0.1:3307/fsd_core` |
| `DB_USERNAME` / `DB_PASSWORD` | MySQL 账号 | `root` / 占位值 |
| `REDIS_HOST` / `REDIS_PORT` | Redis 连接 | `127.0.0.1:6380` |
| `RABBITMQ_HOST` / `RABBITMQ_PORT` | RabbitMQ 连接 | `127.0.0.1:5673` |
| `FSD_ADMIN_AUTH_ENABLED` | 管理端鉴权开关 | `true` |
| `FSD_ADMIN_TOKEN_HMAC_KEY` | 会话令牌 HMAC 密钥 | 空 |
| `FSD_CORS_ALLOWED_ORIGINS` | 允许的前端来源 | 空 |
| `FSD_AMAP_WEB_SERVICE_KEY` | 高德 Web 服务 Key | 空 |
| `FSD_AMAP_DRIVING_ENABLED` | 是否允许在线驾车路径规划 | `true` |
| `MOBILE_ORDER_REQUIRE_KEY` | 移动下单 API Key 开关 | `true` |
| `FSD_MOBILE_ORDER_UNSAFE_NO_AUTH` | 显式允许匿名移动下单 | `false` |

生产环境请使用 `.env.production` 中的键位并填入真实值；`.env` 不进入版本库。
字段加密、MQTT、VDA5050、报表邮件等配置见 `application.yml` 中的注释。

### 数据库与迁移

- 空库只执行 `sql/baseline/schema.sql`（当前 V67），不会重放 V01–V67 历史迁移。
- 存量库由 Flyway 按 `sql/migrations/` 自动升级。
- 新迁移使用 `V<YYYY.MM.DD.NN>__<snake_case>.sql`，已应用迁移不可修改。
- 园区、站点、路网与演示业务数据位于 `deploy/data-packs/`，不写入迁移。

```bash
node scripts/db/check-migration-names.js
node scripts/db/build-baseline.js
node scripts/db/verify-baseline.js
node scripts/db/verify-data-packs.js
```

完整规则见 [sql/README.md](sql/README.md)。

## 测试与质量门禁

```bash
# 单元 / 集成测试
mvn -pl fsd-bootstrap -am test

# Checkstyle / SpotBugs / JaCoCo
mvn -pl fsd-bootstrap -am verify -Pquality
```

CI 还会执行文档链接检查、迁移命名检查与前端构建。测试报告位于各模块
`target/surefire-reports/`，覆盖率报告位于 `target/site/jacoco/`。

## API 与运维入口

| 入口 | 地址 |
| --- | --- |
| OpenAPI JSON | `/api-docs`（`SPRINGDOC_API_DOCS_ENABLED=true`） |
| Swagger UI | `/swagger-ui.html`（`SPRINGDOC_SWAGGER_UI_ENABLED=true`） |
| 健康检查 | `/internal/actuator/health` |
| Prometheus | `/internal/actuator/prometheus` |

管理端点默认只绑定内网用途，不要直接暴露到公网。

## Docker

```bash
# 仅后端镜像
docker build -t dispatchflow-backend .

# 全栈（仓库根目录）
docker compose up -d
```

生产编排使用仓库根目录的 [docker-compose.prod.yml](../docker-compose.prod.yml)，
发布包模板位于 [deploy/release](../deploy/release)。

## 常见问题

| 现象 | 处理 |
| --- | --- |
| 启动报 `Migration checksum mismatch` | 有人修改了已应用迁移；恢复原文件，或用新迁移表达变更。确认无需保留后执行 `flyway repair`。 |
| 连不上数据库 | 本地默认端口是 `3307`，不是 `3306`；确认 Compose 服务已就绪。 |
| 车辆/园区接口 404 | 直接 `spring-boot:run` 只启动了部分模块；使用 `-pl fsd-bootstrap -am` 构建全部模块。 |
| 地图没有底图 | 未配置高德 Key 时会回退到园区示意图，属于预期行为。 |
| 下单返回匿名鉴权错误 | 检查 `MOBILE_ORDER_REQUIRE_KEY` 与 `FSD_MOBILE_ORDER_UNSAFE_NO_AUTH`，两把开关必须同时满足预期。 |
