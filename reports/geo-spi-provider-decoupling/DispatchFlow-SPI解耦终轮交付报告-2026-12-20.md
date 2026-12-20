# DispatchFlow 地图 / 路由 / 距离 SPI 解耦 —— 终轮交付报告（2026-12-20）

> 仓库：`/home/user/Doubao/chats/38456630089071362/scratch/DispatchFlow`（git 工作区改动，**未 commit、未 push、未建 PR、未部署**）
> 工具链：JDK 21.0.13.1 + Maven 3.9.16（解压在 `scratch/tools/`，本地仓库 `scratch/tools/m2`，离线 `-o` 运行）
> 合规边界：未写真实密钥；测试与演示均使用本地桩 / mock，未发起真实高德或外网请求；未新增 Maven / npm 依赖。

## 1. 本轮完成范围

按序完成四块，每块完成后跑对应编译 / 测试；未执行项不记为通过。

| 块 | 内容 | 状态 |
|---|---|---|
| ① 路由 provider 开关 + 有序 fallback 链 | `routing.provider` 配置选择（auto / amap / local-graph / openrouting 占位）、`List<RouteProvider>` 按配置过滤与逐级降级、异常跳下一跳；业务链路只依赖 SPI | 编译 + 测试通过（本机复核） |
| ② 健康状态兼容映射 / 数组化 + 路线缓存有界化 | 健康响应**追加** `providers` 数组，旧六字段名称 / 类型 / 语义原样保留；Amap 路线缓存由无界 `ConcurrentHashMap` 改为有界 LRU（保留 TTL 过期语义，无新依赖） | 编译 + 测试通过（本机复核） |
| ③ 前端中性 MapProvider 契约 + Leaflet 适配器 + 示意图降级链 | 扩展 `MapProviderId`；新增 Leaflet 栅格适配器与 `PARK_DIAGRAM` 示意图适配器；降级链 `LEAFLET → PARK_DIAGRAM`；AMAP 保留为可选第三方适配器，不进自动兜底；容器补 `resize()` 钩子；健康响应类型追加可选 `providers` 镜像 | 源码落地；类型检查 / 构建因离线缺依赖未执行（见 §5.2，如实记录） |
| ④ 离线无头演示入口 | 纯测试上下文的 SPI 装配快照（路由链 / 距离链 / 健康映射 / 缓存上限配置）+ 可复跑 shell 脚本；标注未演示的服务端链路与 GUI 环节 | 脚本独立复跑退出码 0，定向 24 例通过 |

## 2. 变更文件清单

### 2.1 后端 — main 源码（修改 9、删除 1、新增 8 + SPI 包 6）

**修改**
- `back/fsd-dispatch/src/main/java/com/fsd/dispatch/geo/RoadRouteService.java` — SPI 门面标记接口调整（前轮延续）。
- `back/fsd-dispatch/src/main/java/com/fsd/dispatch/geo/ChainedRoadRouteService.java` — 构造器追加 `GeoDispatchProperties`；`selectedProviders()` 按配置过滤；包私有 `matchesRouteProvider`（大小写不敏感、连字符 / 下划线 / 空白归一，`local-graph` ↔ `localGraph`）；`planDrivingRoute` 逐 provider try/catch，异常 WARN 跳下一跳，`InterruptedException` 恢复中断标记；原有校验、本地图、DB 路网绕行、直线兜底逻辑未改。
- `back/fsd-dispatch/src/main/java/com/fsd/dispatch/geo/DispatchGeoDistanceService.java` — 距离能力经 SPI 服务装配（前轮延续）。
- `back/fsd-dispatch/src/main/java/com/fsd/dispatch/geo/local/LocalPilotRoadGraphService.java` — 本地图 provider 适配 SPI（前轮延续）。
- `back/fsd-dispatch/src/main/java/com/fsd/dispatch/geo/amap/AmapRoadRouteService.java` — 无界缓存改为 access-order `LinkedHashMap` + 同步包装的有界 LRU；`putCache` 超容淘汰最久未访问条目；包私有 `cacheSize()`；HTTP 客户端、URL、解析逻辑未动。
- `back/fsd-dispatch/src/main/java/com/fsd/dispatch/config/AmapProperties.java` — `DrivingConfig.cacheMaxEntries = 512`。
- `back/fsd-admin-api/src/main/java/com/fsd/admin/service/RoadRouteHealthAdminService.java` — 遍历 `List<RouteProvider>` 的 `status()` 映射 `providers` 数组；旧字段映射逻辑与 detail 文案原样保留。
- `back/fsd-admin-api/src/main/java/com/fsd/admin/vo/RoadRouteHealthResponse.java` — 追加 `@Builder.Default List<RouteProviderHealthVO> providers`；旧六字段（`amapDriving / localGraph / amapSuccessCount / fallbackCount / localGraphSegments / detail`）不动。
- `back/fsd-bootstrap/src/main/resources/application.yml` — 新增 `route-provider: ${FSD_GEO_DISPATCH_ROUTE_PROVIDER:auto}`；`cache-max-entries: ${FSD_AMAP_DRIVING_CACHE_MAX_ENTRIES:512}`。

**删除**
- `back/fsd-dispatch/src/main/java/com/fsd/dispatch/geo/amap/AmapLogisticsDistanceService.java`（旧直连高德物流矩阵服务，由距离 provider 取代）。

**新增 — 适配器 / 编排**
- `back/fsd-dispatch/src/main/java/com/fsd/dispatch/config/GeoDispatchProperties.java` — `routeProvider = "auto"`；token 语义 auto / amap / local-graph / openrouting。
- `back/fsd-dispatch/src/main/java/com/fsd/dispatch/geo/DistanceProviderChain.java` — 距离 provider 链编排。
- `back/fsd-dispatch/src/main/java/com/fsd/dispatch/geo/amap/AmapDistanceProvider.java` — 高德距离适配器。
- `back/fsd-dispatch/src/main/java/com/fsd/dispatch/geo/local/LocalParkDistanceProvider.java` — 园区 haversine 本地兜底 provider（`local-park`）。
- `back/fsd-dispatch/src/main/java/com/fsd/dispatch/geo/openrouting/OpenRoutingRouteProvider.java` — `@Order(30)` 占位 provider；恒不可用，status 标记 `placeholder not configured`；**无 HttpClient、无外部 URL 常量**。

**新增 — SPI 包 `com.fsd.dispatch.geo.spi`（6）**
- `CoordinateBasis.java`（GCJ02 / WGS84 / PARK_PX）
- `ProviderStatus.java`（record：providerName / capability / available / successCount / fallbackCount / lastError / basis；能力常量 ROUTING / DISTANCE / GEOCODING）
- `DispatchDistanceProvider.java`
- `DistanceMatrixResult.java`
- `RouteProvider.java`（extends `RoadRouteService` 标记接口，避免门面 Bean 自注入循环）
- `GeoGeocodingProvider.java`（预留，暂无实现）

**新增 — admin VO**
- `back/fsd-admin-api/src/main/java/com/fsd/admin/vo/RouteProviderHealthVO.java` — 扁平健康视图（providerName / capability / available / successCount / fallbackCount / lastError / basis）；不把 SPI record 直接暴露进响应体。

### 2.2 后端 — 测试源码

**新增**
- `fsd-dispatch/.../geo/RouteProviderChainTest.java`（6 例：auto 首跳、amap 过滤、local-graph 过滤、异常回落、未知 token 空链、名称归一）
- `fsd-dispatch/.../geo/RouteProviderChainAssemblyTest.java`（2 例：轻量 Spring 上下文 `@Order` 排序 + 配置过滤）
- `fsd-dispatch/.../geo/openrouting/OpenRoutingRouteProviderTest.java`（2 例：不可用 / 空折线 / 反射无网络字段）
- `fsd-dispatch/.../geo/amap/AmapRoadRouteServiceCacheTest.java`（2 例：超容淘汰、空缓存；不触发 HTTP）
- `fsd-admin-api/.../service/RoadRouteHealthAdminServiceTest.java`（2 例：旧值一致、数组条数与 status 对应、不可用 provider `available=false`、空列表缺省）
- `fsd-admin-api/.../demo/GeoSpiOfflineDemoTest.java`（离线快照演示测试；桩 provider + 本地 haversine；落盘快照 JSON）
- 距离链既有测试：`DistanceProviderChainTest.java`、`DistanceProviderChainAssemblyTest.java`、`AmapDistanceProviderTest.java`、`LocalParkDistanceProviderTest.java`、`DispatchGeoDistanceServiceBlendTest.java`、`ChainedRoadRouteServiceDegradeTest.java`。

**修改 / 删除**
- 修改 `fsd-dispatch/.../dispatch/DispatchVehicleAssignServiceImplTest.java`；`ChainedRoadRouteServiceDegradeTest` 构造器补传 `new GeoDispatchProperties()`。
- 删除旧 `AmapLogisticsDistanceServiceTest.java`。

### 2.3 前端（`front/`）

**新增**
- `front/src/maps/providers/LeafletProvider.ts` — Leaflet 栅格适配器；`L.map` + 可配置 tileLayer；覆盖 `GeoMapHandle` 全部方法；`resize()` → `invalidateSize()`；坐标 `[lng,lat] ↔ [lat,lng]` 交换仅限 adapter 内部；marker 使用本地 SVG iconUrl。
- `front/src/maps/providers/DiagramProvider.ts` — `PARK_DIAGRAM` 示意图适配器；容器内 SVG 渲染，无瓦片、无外部请求；锚点常量判定可用性。

**修改**
- `front/src/maps/types.ts` — `MapProviderId = 'AMAP' | 'LEAFLET' | 'PARK_DIAGRAM'`；`GeoMapHandle` 增加 `resize()`；坐标基准注释（业务口径 GCJ-02 `[lng, lat]`，前端不做基准静默换算）。
- `front/src/maps/index.ts` — 降级链装配；`resolveGeoMapProvider()` 返回链上第一个可用 provider；`describeProviderChain()` 导出诊断；barrel 不再导出 adapter 实现类。
- `front/src/maps/config.ts` — 追加瓦片源 / URL / 署名运行时配置读取；缺省规则不变。
- `front/src/maps/amapProvider.ts` — handle 补 `resize()`；AMap 内部实现、补间动画、暗色样式未动。
- `front/src/components/map/AmapGeoMap.vue` — ResizeObserver 观测 host，尺寸变化调 `handle.resize()`；错误 / loading 文案就地中性化。
- `front/src/api/park.ts` — `RoadRouteHealth` 追加可选 `providers` 数组（字段与后端 VO 对齐）；旧六字段保留。
- `front/src/vite-env.d.ts` — 追加 `VITE_MAP_TILE_SOURCE / VITE_MAP_TILE_URL` 等键类型。

### 2.4 演示脚本

- `scripts/demo/geo-spi-offline-demo.sh`（可执行）— 离线 Maven 跑定向 SPI 测试，成功后输出快照 JSON；不调用 docker / npm / 外网 / 真实高德接口。

## 3. 测试命令与真实结果（本机复核）

### 3.1 环境前置

```bash
source /home/user/Doubao/chats/38456630089071362/scratch/tools/env.sh
cd /home/user/Doubao/chats/38456630089071362/scratch/DispatchFlow/back
```

### 3.2 编译

```bash
mvn -B -o -Dmaven.repo.local=/home/user/Doubao/chats/38456630089071362/scratch/tools/m2 \
  -pl fsd-common,fsd-dispatch,fsd-admin-api,fsd-bootstrap -am compile
```

结果：7 模块 **BUILD SUCCESS**（日志：`scratch/build-logs/health-cache-compile.log`、`offline-demo-compile.log`）。

### 3.3 全量后端测试

```bash
mvn -B -o -Dmaven.repo.local=…/scratch/tools/m2 -pl fsd-common,fsd-dispatch,fsd-admin-api -am test
```

| 模块 | Tests run | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|
| fsd-common | 8 | 0 | 0 | 0 |
| fsd-dispatch | 556 | 0 | 0 | 0 |
| fsd-admin-api | 109 | 0 | 0 | 0 |
| fsd-bootstrap 单元（既有定向） | 6 | 0 | 0 | 0 |
| **合计（可执行部分）** | **679** | **0** | **0** | **0** |

- 全量反应器日志：`scratch/build-logs/offline-demo-full-tests.log`（673 = 8 + 556 + 109，BUILD SUCCESS，无非零 Failures / Errors）；bootstrap 单元日志 `health-cache-bootstrap-unit-tests.log`（6 例 BUILD SUCCESS）。
- fsd-bootstrap 4 个 Spring Boot 集成测试**本轮未执行**：完整上下文在 300s 墙钟内未跑完（退出 143），离线缺 `maven-jar-plugin:3.4.2` 无法隔离单跑；该基线前序各轮也未纳入，**不计入通过数**。

### 3.4 离线演示脚本（独立复跑）

```bash
cd /home/user/Doubao/chats/38456630089071362/scratch/DispatchFlow
bash scripts/demo/geo-spi-offline-demo.sh
```

- 本机复跑：**退出码 0**；定向 24 例（fsd-dispatch 21 + fsd-admin-api 3），Failures 0 / Errors 0 / Skipped 0，BUILD SUCCESS。
- 日志：`scratch/build-logs/geo-spi-offline-demo.log`、`offline-demo-snapshot-test.log`。

### 3.5 前端验证状态（阻塞如实记录）

- `front/node_modules` 为空，`/runtime/cache/npm` 仅 12K 无包缓存，离线无法 `npm install`；`vue-tsc` / `vite` / `eslint` 二进制缺失。
- `npm run typecheck`、`npm run build`、`npm run lint` **均未执行**，不能视为通过。
- 已做静态一致性自检：import 路径可解析、barrel 导出与视图 import 一致、视图层未直接 import adapter / SDK 类型、新代码无 `any`、`package.json` / lock 未改；这些不能替代类型检查与打包结果。

## 4. 演示入口、产物与本地数据路径

### 4.1 可运行入口

| 项目 | 路径 / 命令 |
|---|---|
| 离线演示脚本 | `scripts/demo/geo-spi-offline-demo.sh` |
| 快照 JSON | `scratch/build-logs/geo-spi-demo-snapshot.json` |
| 快照演示测试源码 | `back/fsd-admin-api/src/test/java/com/fsd/admin/demo/GeoSpiOfflineDemoTest.java` |
| 定向测试类 | `GeoSpiOfflineDemoTest`、`RoadRouteHealthAdminServiceTest`、`AmapRoadRouteServiceCacheTest`、`ChainedRoadRouteServiceDegradeTest`、`RouteProviderChainTest`、`RouteProviderChainAssemblyTest`、`DistanceProviderChainTest`、`DistanceProviderChainAssemblyTest` |

### 4.2 快照内容（已落盘 JSON）

`generatedAt`、`routeConfigToken`、`routeChain`（按序 providerName / capability / available / successCount / fallbackCount / lastError / basis）、`distanceProviders`、`healthSnapshot`（旧六字段 + `providers` 数组）、`cacheBound`（maxEntries 512；currentEntries 跨模块不可见记 null，淘汰行为由 dispatch 单测断言）、`routeScenarios`（auto / local-graph / 未知 token 空链）、`distanceScenarios`（auto / local-park）。

场景样例（快照实测）：
- `auto`：路由链 3 个（amap、localGraph、openrouting），可用；
- `local-graph`：过滤后链 1 个（localGraph）；
- 未知 token：链 0 个，不可用；
- openrouting：`available=false`，`lastError="placeholder not configured"`，basis `WGS84`。

### 4.3 mock / 本地数据路径（测试不读取运行时资源，供对照口径）

- `back/fsd-bootstrap/src/main/resources/pilot_osm_geo.json`
- `data/map.corridor.osm`、`data/map.osm`、`data/map.expanded.osm`、`data/map.service.osm`
- `front/src/maps/parkStationAnchors.ts`、`front/src/maps/parkPilotGeo.ts`（前端锚点 / 站点常量，后端不消费）

### 4.4 未在本轮演示的环节（无头、离线，且脚本不启动）

- 完整 Spring Boot 服务启动（内嵌 Tomcat、应用上下文装配）；
- MySQL / Redis / MQTT 真实链路（MyBatis-Plus、StringRedisTemplate、消息 Broker）；
- 后端 HTTP 控制器、会话鉴权与管理端接口；
- 前端 GUI 页面、Leaflet 瓦片渲染与浏览器交互；
- docker compose 编排、npm 构建打包。

## 5. 剩余偏差与已知限制

### 5.1 后端

1. **距离侧仍为 `@Primary` 选择**：距离多 provider 尚未改成 `List<DispatchDistanceProvider>` 注入并移除 `@Primary` 的配置化开关（报告风险节已提示，待决策）。
2. **OpenRouting 仅占位**：无真实开源路由适配器骨架实现；路线服务 HTTP mock 测试（JDK HttpServer 隔离）尚未补。
3. **缓存**：TTL 仍为读路径惰性过期，无后台清扫；淘汰只按条目数；缓存当前条目数跨模块不可见（快照记 null）。
4. **健康服务本地图直注**：`RoadRouteHealthAdminService` 仍直接注入 `LocalPilotRoadGraphService`（D-5 偏差），本轮按要求未动。
5. **集成测试未跑**：4 个 bootstrap Spring Boot 集成测试未执行；真实 Spring Boot 启动、环境变量到配置属性的运行期绑定未在完整上下文观察。
6. 缓存命中指标未新增；未对 provider 运行期创建失败做二次候选重试（后端链为装配期可用性判定）。

### 5.2 前端

1. **选点抽象未拆分**：`AmapPointPicker.vue` 仍自建 loader / 地图实例 / 标记，绕过 `MapProvider` 接口（本轮明确排除）。
2. **示意图坐标口径**：当前为地理边界投影，非园区像素图纸（park-px）；圆半径为视口近似。
3. **Leaflet 行为缺口**：车头朝向（heading）未映射；marker 重建落位，无高德式 rAF 补间动画。
4. **配置 / 缓存缺口**：CSP 与 Service Worker 瓦片分源缓存、离线预缓存、OSM 署名 UI、env 样例键未落地。
5. **诊断未接入界面**：`describeProviderChain()` 已导出但未挂到视图；resolver 为静态判定，`createMap` 运行失败后不会自动重试下一候选。
6. **离线未编译验证**：类型检查 / lint / 打包未执行；`src/types/api.gen.ts` 未重新生成；"双 Key 齐备即 AMAP" 的旧缺省规则保留未改，以维持现有行为。

### 5.3 合规与待核验项

- 不绕过高德条款 / 配额，不缓存再分发高德几何 / POI；ODbL 署名待开源瓦片 / 路网引入时落实。
- Valhalla / Nominatim / PostGIS / MapLibre LICENSE 原文未核验；正式打包引入前须回仓库 LICENSE 复核。
- 坐标换算唯一真相源为 `fsd-common` 的 `Wgs84Gcj02Converter`；前端 / Python 不得复制第二份换算逻辑。
- 测试目录仅允许 127.0.0.1 环回 URL（既有 SSRF 守卫用例约束保持）。

## 6. 下一步建议（按优先级）

1. **恢复前端依赖后先补质量门**：`npm install` → `typecheck` → `lint` → `build`；修正 Leaflet 类型细节；补 Provider 契约单测与容器切换渲染测试（含 `resize()` / `fitViewToPoints` / 坐标交换边界）。
2. **拆分选点抽象**：抽出 `GeoMapPoint` / `GeoMapPickerHandle` 中性类型与容器，高德选点作为 adapter 之一；复用纯 builder 的服务区域判定。
3. **距离侧配置化**：将距离 provider 改为 `List<DispatchDistanceProvider>` 注入，与路由链同构的配置选择与有序降级；补距离 HTTP mock 测试。
4. **真实开源路由适配器**：在 `RouteProvider` SPI 后接入开源栅格 / 路由服务骨架；先本地 stub，再接真实实现；补路由 HTTP mock。
5. **服务端集成验证**：本地 stub MySQL / Redis 或 testcontainers 跑 bootstrap 集成上下文；健康端点契约测试（旧字段 + `providers` 数组序列化快照）。
6. **前端瓦片合规与离线**：CSP 瓦片主机白名单、署名 UI、离线预缓存策略；接入降级诊断状态到地图容器；复核 OSM / MapLibre LICENSE 后再打包对应资源。
7. **报告回填**：依赖恢复并跑通前端质量门后，把真实 typecheck / build 结果与剩余偏差变化回填本报告及 artifacts 副本。

## 附：支撑子报告（artifacts / github-research 同目录）

- `DispatchFlow-路线Provider配置选择与降级链落地报告-2026-12-20.md`
- `DispatchFlow-健康Provider数组与路线缓存有界化落地报告-2026-12-20.md`
- `frontend-provider-implementation-2026-12-20.md`（前端实现记录，artifacts 目录）
- `DispatchFlow-离线SPI演示快照与脚本落地报告-2026-12-20.md`
- `DispatchFlow-后端SPI解耦落地报告-2026-12-20.md`（早期基线）
