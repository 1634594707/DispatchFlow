#!/usr/bin/env bash
# =============================================================================
# DispatchFlow 离线无头 SPI 演示入口（geo-spi-offline-demo）
#
# 演示范围（纯测试上下文，JUnit + Mockito / 本地桩，无容器、无外部服务）：
#   1. 路由 provider 配置选择（auto / local-graph / 未知 token）与有序降级链；
#   2. 距离 provider 链（本地 haversine 兜底）；
#   3. 健康响应旧六字段 + providers 数组映射；
#   4. Amap 路线缓存上限配置（条目数淘汰行为由 dispatch 模块单测断言）。
#
# 未演示环节（本机无头、离线，且本轮不启动）：
#   - 完整 Spring Boot 服务启动（内嵌 Tomcat、应用上下文装配）；
#   - MySQL / Redis / MQTT 真实链路（含 MyBatis-Plus、StringRedisTemplate、RabbitMQ）；
#   - 后端 HTTP 控制器、会话鉴权与管理端接口；
#   - 前端 GUI 页面、Leaflet 瓦片渲染与浏览器交互；
#   - docker compose 编排、npm 构建打包。
#
# mock / 本地数据路径（测试不读取这些运行时资源，仅列出以便对照演示口径）：
#   - back/fsd-bootstrap/src/main/resources/pilot_osm_geo.json
#   - data/map.corridor.osm、data/map.osm、data/map.expanded.osm、data/map.service.osm
#   - front/src/maps/parkStationAnchors.ts（前端锚点常量，本轮后端不消费）
#
# 本脚本不调用 docker、npm、外网或真实高德接口；Maven 以离线模式（-o）运行。
# =============================================================================
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
# 工具链路径可用环境变量覆盖；缺省时回退到本机离线工具链位置。
ENV_SH="${FSD_TOOLS_ENV_SH:-/home/user/Doubao/chats/38456630089071362/scratch/tools/env.sh}"
M2_REPO="${FSD_MAVEN_REPO:-/home/user/Doubao/chats/38456630089071362/scratch/tools/m2}"
BUILD_LOG_DIR="${FSD_BUILD_LOG_DIR:-/home/user/Doubao/chats/38456630089071362/scratch/build-logs}"
SNAPSHOT="$BUILD_LOG_DIR/geo-spi-demo-snapshot.json"
DEMO_LOG="$BUILD_LOG_DIR/geo-spi-offline-demo.log"

mkdir -p "$BUILD_LOG_DIR"

# shellcheck source=/dev/null
source "$ENV_SH"

cd "$ROOT/back"

echo "[1/2] 离线编译并运行定向 SPI 演示测试（无 DB / Redis / MQTT / 外网请求）"
mvn -B -o -Dmaven.repo.local="$M2_REPO" \
  -pl fsd-dispatch,fsd-admin-api -am test \
  -Dfsd.geo.demo.snapshot="$SNAPSHOT" \
  -Dtest='GeoSpiOfflineDemoTest,RoadRouteHealthAdminServiceTest,AmapRoadRouteServiceCacheTest,ChainedRoadRouteServiceDegradeTest,RouteProviderChainTest,RouteProviderChainAssemblyTest,DistanceProviderChainTest,DistanceProviderChainAssemblyTest' \
  -Dsurefire.failIfNoSpecifiedTests=false 2>&1 | tee "$DEMO_LOG"

echo
echo "[2/2] 演示快照 JSON：$SNAPSHOT"
cat "$SNAPSHOT"

echo
echo "演示完成。完整服务启动、数据库/缓存/消息链路与前端页面未在本脚本中演示。"
