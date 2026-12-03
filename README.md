# DispatchFlow

[![CI](https://github.com/1634594707/DispatchFlow/actions/workflows/ci.yml/badge.svg)](https://github.com/1634594707/DispatchFlow/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-21-orange.svg)](back/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.12-6DB33F.svg)](back/pom.xml)
[![Vue](https://img.shields.io/badge/Vue-3.5-42B883.svg)](front/package.json)
[![TypeScript](https://img.shields.io/badge/TypeScript-5.7-3178C6.svg)](front/package.json)
[![version](https://img.shields.io/badge/version-0.6.0-blue.svg)](CHANGELOG.md)

DispatchFlow 是面向园区短驳配送场景的无人车调度平台：移动端下单 → 调度派车 → 车辆执行 → 全程监控与运营分析。

在线演示：[aplicity.online](https://www.aplicity.online)

## 功能范围

| 模块 | 说明 |
| --- | --- |
| 订单与任务 | 移动端下单、订单查询、调度任务创建、任务列表与详情、改派与取消 |
| 调度工作台 | 任务池、自动派车、手动派车、改派、批量撤销、异常重新派单、暂停派单全局开关 |
| 车辆管理 | 车辆列表、车辆详情、车辆回报、8 状态运行态监控（在线/配送/前往充电/装卸/等待/充电/偏离/离线/手动接管） |
| 园区基础设施 | 园区、站点、服务位、路网、地理围栏、停车位、充电桩、换电柜 |
| 路线安全 | 起终点吸附、车辆包络碰撞校验、建筑障碍物膨胀、路线审计、路线健康指标 |
| 能源与异常 | 充电会话、换电会话、异常记录、异常处置、告警聚合 |
| 运营分析 | 运营概览、充电报表、自定义报表、报表历史、调度助手 |
| 系统管理 | 登录认证、用户管理、系统健康、集成配置、操作日志、通知设置 |
| GIS 总览 | L0/L1/L2 三层地图与数字孪生轨迹回放 |
| Fleet 集成 | SIM / REAL 车辆链路、VDA5050 MQTT 配置与模拟脚本 |

## 技术栈

| 层级 | 技术 |
| --- | --- |
| 前端 | Vue 3.5、TypeScript 5.7、Vite 6、Ant Design Vue 4.2、Pinia、高德地图 JS API、Capacitor 6 |
| 后端 | Java 21、Spring Boot 3.3.12、MyBatis-Plus、Flyway、SpringDoc OpenAPI |
| 数据与消息 | MySQL、Redis、RabbitMQ、Mosquitto MQTT |
| 工程化 | Maven 多模块、ESLint、vue-tsc、Playwright、JaCoCo、Checkstyle、SpotBugs |
| 部署与运维 | Docker Compose、GitHub Actions、Prometheus |

## 系统架构

```text
┌──────────────────────┐
│ front Vue SPA        │
│ 管理端 / 监控 / 移动端 │
└──────────┬───────────┘
           │ HTTP / SSE
┌──────────▼───────────┐
│ fsd-admin-api        │
│ 管理端聚合 API        │
└──────────┬───────────┘
           │
┌──────────▼────────────────────────────────────────────┐
│ back Maven modules                                     │
│ fsd-order / fsd-vehicle / fsd-dispatch / fsd-common    │
└──────────┬──────────────────────┬─────────────────────┘
           │                      │
┌──────────▼───────────┐  ┌───────▼────────┐
│ MySQL                │  │ Redis          │
│ 业务状态与 Flyway 迁移 │  │ 运行态缓存      │
└──────────────────────┘  └───────┬────────┘
                                  │
                         ┌────────▼────────┐
                         │ RabbitMQ / MQTT │
                         │ 事件与车辆集成    │
                         └─────────────────┘
```

> 数据口径：MySQL 是唯一真相，Redis 只放带 TTL 的运行态缓存（可随时从 MySQL 重建）。

## 项目结构

```text
DispatchFlow/
├── back/                         后端 Maven 多模块工程
│   ├── fsd-common/               公共枚举、异常、响应模型、安全配置
│   ├── fsd-order/                订单域
│   ├── fsd-vehicle/              车辆域
│   ├── fsd-dispatch/             调度、Fleet、园区设施、地理与 MAPF
│   ├── fsd-admin-api/            管理端聚合 API
│   ├── fsd-bootstrap/            Spring Boot 启动模块
│   └── sql/migrations/           Flyway 迁移脚本（V1 → V66）
├── front/                        Vue 管理端与监控前端
│   ├── android/                  Capacitor Android 移动端工程
│   ├── src/views/                页面视图（含移动端页面）
│   └── scripts/e2e/              Playwright 端到端测试
├── data/                         OSM、CARLA 与园区地理数据
├── docs/                         项目路线图与治理文档
├── scripts/                      开发、验收、CARLA 与部署脚本（deploy.sh 为生产部署入口）
└── docker-compose.yml            本地编排入口（docker-compose.prod.yml 为生产编排）
```

## 快速启动

环境要求：JDK 21、Maven 3.9+、Node.js 20+、Docker 24+。

### 1. 启动后端与基础设施

```bash
docker compose up -d
```

默认后端 API 地址为 `http://localhost:8080`。

如需源码方式启动后端：

```bash
cd back
mvn -pl fsd-bootstrap -am clean install -DskipTests
mvn -pl fsd-bootstrap spring-boot:run
```

### 2. 启动前端

```bash
cd front
npm install
npm run dev
```

默认前端地址为 `http://localhost:3000`，开发代理将 `/api` 转发到后端服务。

### 3. 登录

| 角色 | 用户名 | 密码 | 权限 |
| --- | --- | --- | --- |
| 系统管理员 | admin | admin123 | 完整权限 |
| 调度员 | operator | operator123 | 派车、改派、异常处理 |
| 观察员 | viewer | viewer123 | 只读 |

> 生产环境请务必修改默认密码。

### 4. 生产部署

```bash
cd /opt/dispatchflow
cp .env.production .env && chmod 600 .env
bash scripts/deploy.sh
curl -fsS http://127.0.0.1:8080/internal/actuator/health
```

完整前置与阻断项说明见 `scripts/deploy.sh` 内注释。

## 开发命令

### 后端

| 命令 | 说明 |
| --- | --- |
| `mvn -pl fsd-bootstrap -am test` | 运行后端测试 |
| `mvn -pl fsd-bootstrap -am verify -Pquality` | 质量门禁（Checkstyle / SpotBugs / JaCoCo） |
| `mvn -pl fsd-bootstrap spring-boot:run` | 启动后端 |

### 前端

| 命令 | 说明 |
| --- | --- |
| `npm run dev` | 启动 Vite 开发服务 |
| `npm run build` | TypeScript 检查并构建生产包 |
| `npm run lint` | 运行 ESLint |
| `npm run test:e2e` | 运行 Playwright 端到端测试 |

CI（GitHub Actions）覆盖后端测试与质量门禁、前端构建与端到端测试、文档链接检查。

## 接口与入口

| 类型 | 地址 |
| --- | --- |
| 前端首页 | `http://localhost:3000` |
| 调度工作台 | `http://localhost:3000/workbench` |
| 园区 GIS 总览 | `http://localhost:3000/gis/park` |
| 车辆监控 | `http://localhost:3000/vehicle-tracking` |
| 移动下单 | `http://localhost:3000/mobile/order` |
| API 文档 | `http://localhost:8080/swagger-ui.html` |

## 相关文档

| 文件 | 说明 |
| --- | --- |
| [back/README.md](back/README.md) | 后端模块、启动、测试与 Docker 说明 |
| [front/README.md](front/README.md) | 前端页面、开发、构建与环境说明 |
| [CHANGELOG.md](CHANGELOG.md) | 版本变更记录 |
| [CONTRIBUTING.md](CONTRIBUTING.md) | 贡献流程 |
| [SECURITY.md](SECURITY.md) | 安全问题报告方式 |

## License

[MIT License](LICENSE) © 2026 DispatchFlow Contributors
