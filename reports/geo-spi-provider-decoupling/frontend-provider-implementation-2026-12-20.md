# 前端地图 Provider 解耦 · 第三块实现记录（2026-12-20）

## 1. 范围与约束

- 仓库前端根：`/home/user/Doubao/chats/38456630089071362/scratch/DispatchFlow/front`（Vue 3.5 + TS 5.7 + Vite 6，包名 `dispatchflow-web`）。
- 本轮落地：契约类型扩展、Leaflet 栅格适配器、示意图兜底适配器、有序降级链装配、容器尺寸自适应、健康 `providers` 可选类型。
- 约束遵守：未 commit/push/部署；未写密钥；未新增 npm 依赖；未改动后端请求/响应契约字段；未抽取 `AmapPointPicker` 选点抽象（列入剩余偏差）；高德适配器内部实现、补间动画与暗色样式未重写。

## 2. 变更文件清单

### 2.1 新增（2）

| 文件 | 说明 |
|---|---|
| `front/src/maps/providers/LeafletProvider.ts` | Leaflet 开源栅格适配器，实现 `MapProvider` / `GeoMapHandle`；坐标 `[lng,lat] ↔ [lat,lng]` 交换仅限文件内部；marker 本地 `iconUrl` 构建 `L.icon`，无图标时降级 `L.circleMarker`；瓦片 URL 读运行时配置，不写死 CDN |
| `front/src/maps/providers/DiagramProvider.ts` | `PARK_DIAGRAM` 示意图兜底适配器；容器内 SVG 渲染 marker / polygon / polyline / circle；不请求瓦片或外部服务；以本地锚点常量判定可用性 |

### 2.2 修改（7）

| 文件 | 改动 |
|---|---|
| `front/src/maps/types.ts` | `MapProviderId` 扩展 `'LEAFLET'`（既有 `AMAP` / `PARK_DIAGRAM` 保留）；`GeoMapHandle` 增加 `resize(): void`；补充 GCJ-02 `[lng,lat]` 基准注释，前端不做基准换算 |
| `front/src/maps/amapProvider.ts` | 返回的 handle 补 `resize()`（映射高德 `resize()`，缺失时 no-op）；其余 AMap 内部实现、补间、暗色样式保持不动 |
| `front/src/maps/config.ts` | `getMapConfig()` 追加 `tileSource / tileUrl / attribution` 运行时配置读取；缺省 provider 规则保持不变 |
| `front/src/maps/index.ts` | 装配降级链 `LeafletProvider → DiagramProvider`；`AMAP` 仅候选链单独判定；导出 `resolveGeoMapProvider()` 与 `describeProviderChain()`（可用性诊断）；barrel 不再导出 adapter 实现类；保留配置/鉴权 helper 与全部 builder 导出 |
| `front/src/vite-env.d.ts` | `ImportMetaEnv` 与 `DispatchFlowRuntimeConfig` 追加 `VITE_MAP_TILE_SOURCE / VITE_MAP_TILE_URL / VITE_MAP_ATTRIBUTION` |
| `front/src/components/map/AmapGeoMap.vue` | 新增 `ResizeObserver` 观测 host，尺寸变化调 `handle.resize()`；两处动态错误文案中性化（`地图底图未配置或当前 provider 不可用`、`地图加载失败`）；组件名/CSS 前缀本轮保留以避免大面积 churn |
| `front/src/api/park.ts` | `RoadRouteHealth` 追加可选 `providers?: RouteProviderHealthEntry[]`（字段 `providerName/capability/available/successCount/fallbackCount/lastError/basis`，与后端 `RouteProviderHealthVO` 对齐）；旧六个标量字段全部保留不改 |

## 3. 适配器与链设计要点

### 3.1 降级链

- 非 AMAP 候选顺序：`LEAFLET`（开源栅格）→ `PARK_DIAGRAM`（园区示意图）；解析函数返回链上第一个 `isAvailable()` 的 provider，全不可用返回 `null`。
- `AMAP` 不进入自动兜底链路；仅当配置 provider 为 AMAP 时候选列表为 `[AmapProvider]`，由其自身 `isAvailable()`（双 Key 齐备）判定。
- `describeProviderChain()` 导出各 provider 可用性诊断，供容器/自检页展示降级状态（本轮尚未接入 UI 渲染，见偏差 R-5）。

### 3.2 坐标口径

- 业务视图与 builder 始终只见 GCJ-02 `[lng, lat]`；Leaflet `[lat, lng]` 交换在 `LeafletProvider` 内部完成，点击回调回传原始 `[lng, lat]`。
- `DiagramProvider` 接收通用地理点位并投影到 SVG 视口；不消费 schematic 像素 `x/y`；像素级园区图纸仍由现有 canvas 组件承担。
- 前端不做 GCJ-02 ↔ WGS-84 转换；基准换算归属后端。

### 3.3 瓦片源

- `VITE_MAP_TILE_URL` 为空时 Leaflet 以空背景渲染点位与矢量图层；`VITE_MAP_ATTRIBUTION` 作为瓦片署名；无远程 CDN 硬编码。

### 3.4 契约满足核对（静态）

两个新 provider 与 `AmapProvider` 均实现：`id / isAvailable / createMap`，handle 方法 `destroy / setCenter / setZoom / setMarkers / setPolygons / setPolylines / setCircles / fitViewToPoints / resize`。视图层（`src/components`、`src/views`）无任何 adapter 类导入。

## 4. 执行命令与真实结果（离线）

环境现状：`front/node_modules` 为空（`node_modules/.bin` 0 项）；`/runtime/cache/npm` 仅有空日志目录，无包缓存；Node v22.23.4 / npm 10.9.9。

| 命令 | 真实结果 |
|---|---|
| `npm run typecheck`（`vue-tsc --noEmit`） | 未执行类型检查：`sh: 1: vue-tsc: not found`（依赖未安装，二进制缺失） |
| `npm run build`（`vue-tsc --noEmit && vite build`） | 同上阻塞：`vue-tsc: not found`；Vite 打包阶段未到达 |
| `npm install` | 挂起无输出（离线、无 registry 可达、缓存为空），已停止；未生成 `node_modules` |
| ESLint | `node_modules/.bin` 为空，`eslint` 二进制不可用，未运行 |

> 上述类型检查 / 构建 / lint **均未通过执行验证**；下文静态自检不能替代 vue-tsc 与打包结果。

### 4.1 静态一致性自检（脚本：agent workspace `scratch/static-check.cjs`）

- 括号 / 花括号配平：9 个改动文件全部平衡。
- 相对 import 路径：全部解析到存在的 `.ts` 文件；`@/config/runtime` 别名与 `vite.config.ts` / `tsconfig.json` 一致。
- barrel 导出与视图命名 import 交叉核对：`getMapConfig / resolveGeoMapProvider / isAmapConfigured / getAmapWhitelistHosts / filterGeoDeliveryOrders` 均可在 `index.ts` 找到导出。
- 新 provider 代码无 `: any` / `as any`；`package.json`、`package-lock.json` 未改动；未引入新依赖。
- 无其他 `GeoMapHandle` 手写实现或测试 stub 缺失 `resize()`；`scripts/` 内无 handle mock。

## 5. 剩余偏差（不在本轮处理）

| # | 偏差 | 说明 |
|---|---|---|
| R-1 | 选点组件未抽象 | `AmapPointPicker.vue` 仍直连高德全局、未走 `GeoMapPickerHandle`；通用选点容器 + 适配器拆分留待后续阶段 |
| R-2 | 示意图像素口径 | `DiagramProvider` 为通用几何兜底，按经纬度边界等矩形投影；与园区像素图纸（roadNodes/segments、等距投影）不保证逐点对齐；`GeoMapCircle.radiusMeters` 在示意图上为视口比例近似，非真实米制 |
| R-3 | Leaflet 未映射车头朝向 | Leaflet 核心 `L.Marker` 无旋转；`heading` 暂未作用于图标；marker 位置变化采用重建落位，未保留高德式 rAF 补间 |
| R-4 | 瓦片策略与署名 UI 未落地 | CSP 瓦片域放行、SW 瓦片缓存分源、离线预缓存与 OSM 署名常驻 UI 属后续阶段；`runtime-config.example.js` / `.env.example` 尚未追加 TILE 配置键 |
| R-5 | 诊断未接入界面 | `describeProviderChain()` 已导出，但容器与 `ConfigCheck.vue` 尚未渲染降级链诊断；解析器可用性为静态判定，未在 `createMap` 运行失败后自动重试下一 provider |
| R-6 | 环境离线导致未编译验证 | 待 `npm install` 恢复后，需跑 `typecheck` / `build` / `lint`；`api.gen.ts` 为生成文件，离线未重新生成（`getRoadRouteHealth` 的类型以 `api/park.ts` 接口为准） |
| R-7 | AMAP 自动选中规则保留 | 现有"无显式 provider 但双 Key 齐备 → AMAP"的缺省规则未改动以保持行为；自动兜底链路本身已排除 AMAP。若要求 AMAP 必须显式 `VITE_MAP_PROVIDER=AMAP`，需后续调整 `config.ts` 缺省分支 |

## 6. 下一步建议

1. 依赖恢复后执行 `npm run typecheck` → `npm run lint` → `npm run build`，修正 vue-tsc 报出的 Leaflet 类型细节（重点：`L.icon` / `circleMarker` 选项、`zIndex` 选项类型）。
2. 补 Provider 契约测试（StubProvider + 两新 adapter 门面映射）与容器切换渲染测试；e2e 瓦片请求拦截规则从高德域扩展到新瓦片源。
3. 拆分 `AmapPointPicker` 为通用容器 + 选点适配器；落地 CSP / SW 瓦片分源缓存与署名。
4. 将 `describeProviderChain()` 接入 `ConfigCheck.vue` 与地图空态；考虑 resolver 在 `createMap` 抛错时回退下一候选 provider。
