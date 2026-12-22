# DispatchFlow 前端

Vue 3 + TypeScript 实现的调度管理端、车辆监控大屏与移动下单端，支持 PWA 安装与
Capacitor Android 打包。

## 技术栈

- Vue 3.5、Vue Router 4、Pinia 2
- TypeScript 5.7、Vite 6
- Ant Design Vue 4.2
- Leaflet 与 OpenStreetMap，可配置自托管瓦片
- vite-plugin-pwa、Capacitor 8
- Playwright、ESLint、Prettier、Lighthouse

## 页面

| 路由 | 说明 |
| --- | --- |
| `/workbench` | 调度工作台：任务池、派车、改派、异常入口 |
| `/dashboard` | 调度看板 |
| `/orders` / `/tasks` | 订单与调度任务列表、详情 |
| `/vehicles` | 车辆管理与详情 |
| `/vehicle-tracking` | 车辆监控大屏 |
| `/exceptions` | 异常任务与处置 |
| `/gis/park-overview` | 多园区 GIS 总览 |
| `/infrastructure/*` | 园区、站点、路网、围栏、泊位、充电桩、换电柜、地图发布 |
| `/analytics/*` | 运营分析、充电报表、自定义报表、报表历史 |
| `/system/*` | 用户、操作日志、告警、调度策略、集成配置、健康检查 |
| `/digital-twin` | 数字孪生与轨迹回放 |
| `/mobile/order` | 移动下单 |
| `/mobile/orders` | 我的订单 |
| `/mobile/profile` | 我的 |

## 开发

```bash
npm install
npm run dev
```

开发服务默认运行在 `http://localhost:3000`，`/api` 代理到 `http://localhost:8080`。
代理目标可通过 `VITE_API_PROXY` 覆盖。

## 构建与检查

```bash
npm run build          # vue-tsc 类型检查 + 生产构建
npm run typecheck      # 仅类型检查
npm run lint           # ESLint
npm run format:check   # Prettier 检查
npm run preview        # 预览生产构建
```

生产构建产物在 `dist/`，由 Nginx 或容器静态服务托管。

## 配置

前端配置支持两种注入方式：

1. **构建时**：`front/.env.local`，参考 [.env.example](.env.example)。
2. **运行时**：部署后编辑 `public/runtime-config.js`，参考
   [runtime-config.example.js](public/runtime-config.example.js)，无需重新构建。

常用变量：

| 变量 | 说明 | 默认 |
| --- | --- | --- |
| `VITE_API_PROXY` | 开发代理目标 | `http://localhost:8080` |
| `VITE_ADMIN_AUTH_ENABLED` | 是否启用管理端登录守卫 | `true` |
| VITE_MAP_PROVIDER | 地图引擎 LEAFLET / PARK_DIAGRAM | LEAFLET |
| VITE_MAP_TILE_URL | XYZ 瓦片地址，可用自托管 URL | https://tile.openstreetmap.org/{z}/{x}/{y}.png |
| VITE_MAP_ATTRIBUTION | 瓦片署名 HTML | OpenStreetMap contributors |
| VITE_MAP_DEFAULT_CENTER | GCJ-02 地图中心，经度、纬度 | 园区中心 |
| VITE_MAP_DEFAULT_ZOOM | 默认缩放级别 | 15 |
| `VITE_MOBILE_API_KEY` | 移动下单 API Key（开发用） | 空 |

默认配置可直接显示底图。瓦片暂时不可用时，本地道路、围栏、站点和车辆图层继续渲染。
业务接口使用 GCJ-02，Leaflet 渲染与点选在地图边界转换 WGS-84。

## 测试

```bash
npm run test:e2e        # Playwright 端到端测试
npm run perf:lighthouse # Lighthouse 路由性能
npm run perf:nav        # Playwright 路由性能
npm run perf:all        # 构建 + Lighthouse + 路由性能
```

CI 会执行 ESLint、类型检查、生产构建与 Playwright 端到端测试。

## 目录结构

```text
front/
├── src/
│   ├── api/              接口封装
│   ├── components/       通用组件与业务组件
│   ├── composables/      组合式函数
│   ├── config/           运行时配置与导航
│   ├── layouts/          页面骨架
│   ├── maps/             地图图层、站点锚点与路线展示
│   ├── stores/           Pinia 状态
│   ├── styles/           全局样式与设计令牌
│   ├── utils/            请求、SSE、格式化等工具
│   └── views/            页面视图
├── scripts/e2e/          Playwright 用例
├── scripts/perf/         性能脚本
├── public/               runtime-config 与静态资源
├── android/              Capacitor Android 工程
└── vite.config.ts        Vite / PWA / 代理配置
```

## 移动端与 PWA

- 浏览器访问 `/mobile/order` 即可使用移动下单；支持安装到桌面。
- Android 工程位于 `android/`，使用 Capacitor 同步前端产物。
- 移动端身份与历史订单通过本地凭据 + 后端接口配合，服务端不可用时保留最近一次订单视图。

## 说明

- 地图底图、地理编码与在线路线属于可选增强；本地 OSM 路网可独立支撑调度与追踪。
- 生产环境的 CSP、缓存与反代配置见 [nginx.conf](nginx.conf)。
- 后端启动、数据库与迁移说明见 [../back/README.md](../back/README.md)。
