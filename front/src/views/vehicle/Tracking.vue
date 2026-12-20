<template>
  <div class="tracking-page" :class="`screen-mode-${screenMode}`">
    <!-- V5-T2: SSE 连接状态指示器 -->
    <div class="sse-status-bar" :class="`sse-${sseStatus}`">
      <span class="sse-status-dot"></span>
      <span class="sse-status-text">{{ sseStatusLabel }}</span>
      <span v-if="sseStatus === 'reconnecting'" class="sse-status-retry">自动重连中...</span>
    </div>

    <SkeletonLoader v-if="showSkeleton" preset="tracking" />
    <template v-else>
      <AmapGeoMap
        v-if="showGeoMap"
        class="map-container geo-map-layer"
        :center="geoMapCenter"
        :markers="geoMarkers"
        :polygons="geoPolygons"
        :polylines="geoPolylines"
        :circles="geoCircles"
        :zoom="geoMapZoom"
        :fit-view-points="geoFitViewPoints"
        :fit-view-on-change="Boolean(selectedId)"
        @marker-click="selectGeoMarker"
      />
      <div v-else class="map-container geo-map-layer geo-map-unconfigured">
        <div class="geo-map-unconfigured__body">
          <p class="geo-map-unconfigured__title">短驳地理图未加载</p>
          <p class="geo-map-unconfigured__hint">
            生产环境需配置高德 JS Key 与安全密钥。构建时写入
            <code>VITE_AMAP_KEY</code> / <code>VITE_AMAP_SECURITY_CODE</code>，或部署后编辑
            <code>runtime-config.js</code>（无需重新打包）。
          </p>
          <p class="geo-map-unconfigured__hint">
            若 Key 已配置仍空白，请在高德控制台将该 Key 的「Web端(JS
            API)」域名白名单加入当前站点域名。
          </p>
          <router-link class="geo-map-unconfigured__link" to="/system/config-check"
            >打开试点配置自检 →</router-link
          >
        </div>
      </div>

      <div v-if="apiError" class="api-alert">
        <span class="api-alert-dot"></span>
        <span>{{ apiError }}</span>
        <button type="button" class="api-alert-retry" @click="bootstrapData">重试</button>
      </div>

      <div v-if="showGeoMap && roadRouteWarning" class="api-alert road-route-warning">
        <span class="api-alert-dot warning"></span>
        <span>{{ roadRouteWarning }}</span>
      </div>

      <aside class="side-panel" :class="{ collapsed: panelCollapsed }">
        <button
          class="panel-toggle"
          type="button"
          :title="panelCollapsed ? '展开面板' : '收起面板'"
          :aria-label="panelCollapsed ? '展开面板' : '收起面板'"
          @click="panelCollapsed = !panelCollapsed"
        >
          <LeftOutlined v-if="!panelCollapsed" />
          <RightOutlined v-else />
        </button>

        <div v-if="!panelCollapsed" class="panel-content">
          <header class="panel-header">
            <div class="header-row">
              <div class="header-title-wrap">
                <span class="live-badge" :class="{ live: backendOnline, stream: streamConnected }">
                  <span class="live-pulse"></span>
                  {{ streamConnected ? 'STREAM' : backendOnline ? 'LIVE' : 'OFFLINE' }}
                </span>
                <h1 class="header-title">无人车监控</h1>
              </div>
              <div class="header-actions">
                <router-link class="mobile-entry" to="/mobile/order" title="移动下单"
                  >下单</router-link
                >
                <button
                  class="refresh-btn"
                  :class="{ spinning: refreshing }"
                  title="刷新"
                  @click="manualRefresh"
                >
                  <ReloadOutlined />
                </button>
              </div>
            </div>
            <p class="header-sub">
              <span class="header-sub-line">{{ activeParkName }} · {{ currentTime }}</span>
              <span v-if="streamConnected && lastStreamLatencyMs != null" class="stream-latency">
                推送延迟 {{ formatStreamLatency(lastStreamLatencyMs) }}
              </span>
            </p>
            <div class="header-controls">
              <p class="map-scope-hint geo">
                <span class="pilot-badge">当前：园区运营范围</span>
                实际服务边界 · L1 自动派单分区 · 贴路轨迹
              </p>
              <!-- §7.6/§7.2②：没有真实经纬度的车不再用园区像素换算成假坐标画在图上，而是明说数量 -->
              <p v-if="geoVehiclesUnknown.length" class="map-scope-hint geo">
                <span class="pilot-badge">位置未知 {{ geoVehiclesUnknown.length }} 台</span>
                未回传真实经纬度，已从地理图层剔除
              </p>
              <span class="mode-toggle">
                大屏：
                <a-segmented v-model:value="screenMode" size="small" :options="screenModeOptions" />
              </span>
              <span class="mode-toggle">
                模式：{{ peakModeLabel }}
                <a-switch
                  v-if="authStore.isAdmin"
                  v-model:checked="peakEnabled"
                  size="small"
                  checked-children="高峰"
                  un-checked-children="日常"
                  @change="(v) => onPeakModeChange(Boolean(v))"
                />
                <a-switch
                  v-model:checked="opsMode"
                  size="small"
                  checked-children="运维"
                  un-checked-children="常规"
                  @change="loadOpsSnapshot"
                />
              </span>
            </div>
            <DemoModePanel
              class="demo-mode-header"
              :demo-mode="demoMode"
              :remaining-label="demoRemainingLabel"
              :error-message="demoErrorMessage"
              @start="demo.startDemo()"
              @stop="demo.stopDemo()"
              @next="demo.nextDemoOrder()"
            />
          </header>

          <div v-if="screenMode === 'situation'" class="panel-toolbar panel-toolbar-situation">
            <!-- V5-N3: 预测性告警 SOC 区域 -->
            <div class="toolbar-field">
              <span class="toolbar-label">预警</span>
              <a-badge :count="predictiveLowSocVehicles.length" :overflow-count="99" size="small">
                <a-button
                  size="small"
                  :type="predictiveLowSocVehicles.length > 0 ? 'primary' : 'default'"
                  :danger="predictiveLowSocVehicles.length > 0"
                  @click="predictiveDrawerVisible = true"
                >
                  <template #icon><BellOutlined /></template>
                  SOC 预测
                </a-button>
              </a-badge>
            </div>
          </div>

          <div v-if="screenMode === 'incident'" class="incident-toolbar">
            <div class="incident-toolbar-head">
              <span class="incident-title">事件处置</span>
              <span class="incident-hint">优先处理异常车辆与关联订单</span>
            </div>
            <div class="incident-actions">
              <a-badge :count="predictiveLowSocVehicles.length" :overflow-count="99" size="small">
                <a-button
                  size="small"
                  type="primary"
                  danger
                  @click="predictiveDrawerVisible = true"
                >
                  <template #icon><BellOutlined /></template>
                  低电预警
                </a-button>
              </a-badge>
              <a-button size="small" @click="filterByStatus('LOW_BATTERY')">筛选低电</a-button>
              <router-link to="/field-ops/work-orders">
                <a-button size="small">现场工单</a-button>
              </router-link>
              <a-button size="small" @click="filterByStatus('OFFLINE')">离线车辆</a-button>
            </div>
          </div>

          <div class="stat-strip">
            <button
              class="stat-item total"
              :class="{ active: activeFilter === 'all' }"
              @click="filterByStatus('all')"
            >
              <span class="stat-value">{{ sceneVehicles.length }}</span>
              <span class="stat-label">全部</span>
            </button>
            <button
              class="stat-item online"
              :class="{ active: activeFilter === 'ONLINE' }"
              @click="filterByStatus('ONLINE')"
            >
              <span class="stat-value">{{ onlineCount }}</span>
              <span class="stat-label">在线</span>
            </button>
            <button
              class="stat-item busy"
              :class="{ active: activeFilter === 'BUSY' }"
              @click="filterByStatus('BUSY')"
            >
              <span class="stat-value">{{ busyCount }}</span>
              <span class="stat-label">执行中</span>
            </button>
            <button
              class="stat-item charging"
              :class="{ active: activeFilter === 'CHARGING' }"
              @click="filterByStatus('CHARGING')"
            >
              <span class="stat-value">{{ chargingCount }}</span>
              <span class="stat-label">充电</span>
            </button>
            <button
              class="stat-item low-battery"
              :class="{ active: activeFilter === 'LOW_BATTERY' }"
              @click="filterByStatus('LOW_BATTERY')"
            >
              <span class="stat-value">{{ lowBatteryCount }}</span>
              <span class="stat-label">低电量</span>
            </button>
          </div>

          <div v-if="screenMode === 'situation'" class="filter-bar">
            <button
              v-for="item in extraFilterOptions"
              :key="item.value"
              class="filter-chip"
              :class="{ active: activeFilter === item.value }"
              @click="filterByStatus(item.value)"
            >
              {{ item.label }}
            </button>
            <button
              class="filter-chip filter-chip-layer"
              :class="{ active: showL0Circles }"
              @click="toggleL0Circles"
            >
              L0 双圈
            </button>
          </div>

          <div
            v-if="screenMode === 'incident' && opsMode && opsSnapshot"
            class="ops-panel ops-panel-incident"
          >
            <section class="panel-section">
              <div class="section-head"><span class="section-title">低电簇</span></div>
              <div v-for="c in opsSnapshot.lowBatteryClusters" :key="c.gridKey" class="ops-line">
                {{ c.gridKey }} · {{ c.vehicleCount }} 台 · 最低 {{ c.minSoc }}%
              </div>
            </section>
            <section class="panel-section">
              <div class="section-head"><span class="section-title">离线 &gt;5min</span></div>
              <div v-for="v in opsSnapshot.offlineVehicles" :key="v.vehicleId" class="ops-line">
                {{ v.vehicleCode }} · {{ v.offlineMinutes }} 分
              </div>
            </section>
            <section class="panel-section">
              <div class="section-head"><span class="section-title">枢纽排队</span></div>
              <div v-for="t in opsSnapshot.hubQueuedTasks" :key="t.taskId" class="ops-line">
                {{ t.hubStationName }} · {{ t.taskNo }}
              </div>
            </section>
          </div>

          <div class="panel-body">
            <section class="panel-section">
              <div class="section-head">
                <span class="section-title">车辆</span>
                <span class="section-count">{{ filteredVehicles.length }}</span>
              </div>
              <div class="card-list">
                <button
                  v-for="vehicle in filteredVehicles"
                  :key="vehicle.vehicleId"
                  class="info-card vehicle-card"
                  :class="{
                    selected: selectedId === vehicle.vehicleId,
                    offline: vehicle.onlineStatus === 'OFFLINE',
                  }"
                  @click="focusVehicle(vehicle)"
                >
                  <div class="vehicle-card-head">
                    <div class="vehicle-id-block">
                      <strong>{{ vehicle.vehicleCode }}</strong>
                      <span class="vehicle-name">{{ vehicle.vehicleName }}</span>
                      <span class="link-mode-pill" :class="linkModeClass(vehicle.linkMode)">
                        {{ linkModeLabel(vehicle.linkMode, vehicle.vehicleCode) }}
                      </span>
                    </div>
                    <span
                      class="status-dot"
                      :class="vehicle.onlineStatus === 'ONLINE' ? 'dot-online' : 'dot-offline'"
                    ></span>
                  </div>
                  <div class="vehicle-card-meta">
                    <span class="meta-dispatch">{{ dispatchLabel(vehicle.dispatchStatus) }}</span>
                    <span class="stage-pill" :class="stageClass(vehicle.runtimeStage)">
                      {{ stageLabel(vehicle.runtimeStage) }}
                    </span>
                    <span class="meta-battery" :class="{ low: vehicle.lowBattery }"
                      >{{ vehicle.batteryLevel }}%</span
                    >
                  </div>
                  <div
                    v-if="vehicle.targetCode || vehicle.charging || vehicle.lowBattery"
                    class="card-tags"
                  >
                    <span v-if="vehicle.targetCode" class="mini-tag target-tag">
                      {{ targetLabel(vehicle.targetType) }} {{ vehicle.targetCode }}
                    </span>
                    <span v-if="vehicle.charging" class="mini-tag charging-tag">充电中</span>
                    <span v-if="vehicle.lowBattery" class="mini-tag risk-tag">低电量</span>
                  </div>
                </button>
                <div v-if="filteredVehicles.length === 0" class="empty-state">
                  <InboxOutlined />
                  <span>暂无车辆</span>
                </div>
              </div>
            </section>

            <section class="panel-section panel-section-orders">
              <div class="section-head">
                <span class="section-title">订单链路</span>
                <span class="section-count">{{ parkOrders.length }}{{ parkOrdersTruncated ? '+' : '' }}</span>
              </div>
              <div class="card-list order-list">
                <div
                  v-for="order in parkOrders.slice(0, 8)"
                  :key="order.orderId"
                  class="info-card order-card"
                >
                  <div class="order-card-head">
                    <router-link :to="`/orders/${order.orderId}`" class="order-link">
                      {{ order.orderNo || `ORDER-${order.orderId}` }}
                    </router-link>
                    <span class="stage-pill" :class="stageClass(order.runtimeStage)">
                      {{ stageLabel(order.runtimeStage) }}
                    </span>
                  </div>
                  <div class="route-line">
                    <span>{{ order.pickupStation.stationCode }}</span>
                    <span class="route-arrow">→</span>
                    <span>{{ order.dropoffStation.stationCode }}</span>
                  </div>
                  <div class="order-card-foot">
                    <span>{{ order.vehicleCode || '待分配' }}</span>
                    <span>{{ formatOrderTime(order.updatedAt) }}</span>
                  </div>
                </div>
                <div v-if="parkOrders.length === 0" class="empty-state">
                  <InboxOutlined />
                  <span>暂无订单</span>
                </div>
              </div>
            </section>
          </div>

          <footer class="panel-footer">
            <span>低电量 {{ lowBatteryCount }} 台</span>
            <span class="footer-time">{{ currentTime }}</span>
          </footer>
        </div>
      </aside>

      <div v-if="!selectedVehicle" class="legend">
        <div class="legend-item"><span class="legend-dot station-a"></span><span>取货站</span></div>
        <div class="legend-item"><span class="legend-dot station-b"></span><span>送货站</span></div>
        <div class="legend-item">
          <span class="legend-dot parking"></span><span>停车/充电位</span>
        </div>
        <div class="legend-item">
          <span class="legend-dot legend-dot-charging"></span><span>充电状态</span>
        </div>
        <div class="legend-item">
          <span class="legend-dot legend-dot-busy"></span><span>订单链路</span>
        </div>
      </div>

      <div v-if="selectedVehicle" class="detail-mask" @click.self="selectedId = null">
        <div class="detail-card">
          <div class="detail-header">
            <div>
              <div class="detail-code">{{ selectedVehicle.vehicleCode }}</div>
              <div class="detail-name">{{ selectedVehicle.vehicleName }}</div>
            </div>
            <button class="detail-close" @click="selectedId = null">
              <CloseOutlined />
            </button>
          </div>
          <div class="detail-body">
            <div class="detail-row">
              <span>在线状态</span>
              <StatusBadge :status="selectedVehicle.onlineStatus" type="online" />
            </div>
            <div class="detail-row">
              <span>数据年龄</span>
              <span
                class="detail-flag"
                :class="{ danger: selectedVehicle.telemetryStale }"
                :title="'超过服务端阈值后车辆不可派车'"
              >
                {{ telemetryAgeLabel(selectedVehicle) }}
              </span>
            </div>
            <div class="detail-row">
              <span>调度状态</span>
              <StatusBadge :status="selectedVehicle.dispatchStatus" type="dispatch" />
            </div>
            <div class="detail-row">
              <span>运行阶段</span>
              <span class="stage-pill" :class="stageClass(selectedVehicle.runtimeStage)">
                {{ stageLabel(selectedVehicle.runtimeStage) }}
              </span>
            </div>
            <div class="detail-row">
              <span>电量</span>
              <span>{{ selectedVehicle.batteryLevel }}%</span>
            </div>
            <div class="detail-row">
              <span>目标点</span>
              <span>{{ formatVehicleTarget(selectedVehicle) }}</span>
            </div>
            <div class="detail-row">
              <span>充电状态</span>
              <span class="detail-flag" :class="{ active: selectedVehicle.charging }">
                {{ selectedVehicle.charging ? '充电中' : '未充电' }}
              </span>
            </div>
            <div class="detail-row">
              <span>电量风险</span>
              <span class="detail-flag" :class="{ danger: selectedVehicle.lowBattery }">
                {{ selectedVehicle.lowBattery ? '低电量' : '正常' }}
              </span>
            </div>
            <div class="detail-row">
              <span>坐标</span>
              <span>{{ selectedVehicle.x.toFixed(0) }}, {{ selectedVehicle.y.toFixed(0) }}</span>
            </div>
            <div
              v-if="selectedVehicle.longitude != null && selectedVehicle.latitude != null"
              class="detail-row"
            >
              <span>经纬度</span>
              <span
                >{{ Number(selectedVehicle.longitude).toFixed(6) }},
                {{ Number(selectedVehicle.latitude).toFixed(6) }}</span
              >
            </div>
            <div v-if="selectedVehicle.currentTaskId" class="detail-row">
              <span>当前任务</span>
              <router-link :to="`/tasks/${selectedVehicle.currentTaskId}`" class="detail-link">
                #{{ selectedVehicle.currentTaskId }}
              </router-link>
            </div>
            <div v-if="selectedVehicle.currentOrderId" class="detail-row">
              <span>当前订单</span>
              <router-link :to="`/orders/${selectedVehicle.currentOrderId}`" class="detail-link">
                #{{ selectedVehicle.currentOrderId }}
              </router-link>
            </div>
          </div>
        </div>
      </div>
    </template>

    <!-- V5-N3: SOC 预测告警抽屉 -->
    <a-drawer
      v-model:open="predictiveDrawerVisible"
      title="SOC 趋势预测"
      placement="right"
      width="360"
    >
      <template v-if="predictiveLowSocVehicles.length === 0">
        <div class="empty-state">
          <InboxOutlined />
          <span>暂无预测告警</span>
        </div>
      </template>
      <template v-else>
        <div class="predictive-list">
          <div
            v-for="alert in predictiveLowSocVehicles"
            :key="alert.vehicleId"
            class="predictive-card"
            :class="`trend-${alert.trend}`"
            @click="selectedPredictiveVehicleId = alert.vehicleId"
          >
            <div class="predictive-head">
              <strong>{{ alert.vehicleCode }}</strong>
              <span class="predictive-soc">{{ alert.currentSoc }}%</span>
            </div>
            <div class="predictive-meta">
              <span class="predictive-minutes"
                >预计 {{ alert.predictedMinutes }} 分钟后低于 30%</span
              >
              <span class="trend-indicator">
                <ArrowUpOutlined
                  v-if="alert.trend === 'stable'"
                  style="color: var(--fsd-success)"
                />
                <ArrowRightOutlined
                  v-else-if="alert.trend === 'slight_decline'"
                  style="color: var(--fsd-warning)"
                />
                <ArrowDownOutlined v-else style="color: var(--fsd-error)" />
                {{
                  alert.trend === 'stable'
                    ? '稳定'
                    : alert.trend === 'slight_decline'
                      ? '缓慢下降'
                      : '快速下降'
                }}
              </span>
            </div>
          </div>
        </div>
      </template>
      <template v-if="selectedPredictiveVehicleId != null">
        <a-divider>趋势详情</a-divider>
        <div class="trend-detail">
          <p>车辆 {{ selectedPredictiveVehicleId }}</p>
          <p>
            趋势方向：
            <ArrowUpOutlined
              v-if="getVehicleTrend(selectedPredictiveVehicleId) === 'stable'"
              style="color: var(--fsd-success)"
            />
            <ArrowRightOutlined
              v-else-if="getVehicleTrend(selectedPredictiveVehicleId) === 'slight_decline'"
              style="color: var(--fsd-warning)"
            />
            <ArrowDownOutlined v-else style="color: var(--fsd-error)" />
            {{
              getVehicleTrend(selectedPredictiveVehicleId) === 'stable'
                ? '稳定 ↑'
                : getVehicleTrend(selectedPredictiveVehicleId) === 'slight_decline'
                  ? '缓慢下降 →'
                  : '快速下降 ↓'
            }}
          </p>
        </div>
      </template>
    </a-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  CloseOutlined,
  InboxOutlined,
  LeftOutlined,
  ReloadOutlined,
  RightOutlined,
  BellOutlined,
  ArrowUpOutlined,
  ArrowRightOutlined,
  ArrowDownOutlined,
} from '@ant-design/icons-vue'
import dayjs from 'dayjs'
import relativeTime from 'dayjs/plugin/relativeTime'
import 'dayjs/locale/zh-cn'
import StatusBadge from '@/components/common/StatusBadge.vue'
import SkeletonLoader from '@/components/common/SkeletonLoader.vue'
import AmapGeoMap from '@/components/map/AmapGeoMap.vue'
import DemoModePanel from '@/components/demo/DemoModePanel.vue'
import {
  getParkGeofences,
  getParkLayout,
  getParkOrders,
  getParkVehicles,
  getRoadRouteHealth,
} from '@/api/park'
import type { RoadRouteHealth } from '@/api/park'
import {
  basePositionFromStations,
  collectRouteFitPoints,
  defaultMapCenter,
  isGeoMapAvailable,
  toAvGeoMarker,
  buildGeoPolylines,
  buildGeofencePolygons,
  buildOperationalStationMarkers,
  splitVehiclesByBasePresence,
  vehicleGeoPosition,
  shortVehicleCode,
  L0_COVERAGE_CIRCLES,
  PARK_BASE_STATION_CODE,
  PARK_BASE_CHARGE_STATION_CODE,
} from '@/maps'
import {
  filterGeoDeliverySimVehicles,
  isGeoDeliverySimVehicle,
  isGeoDeliveryStation,
} from '@/maps/stationLayers'
import type { GeoMapMarker, GeoMapPolygon, GeoMapPolyline, GeoMapCircle } from '@/maps'
// 位置解析与三分法统一走 @/maps 一份实现（§7.2② 像素兜底已删；§6.3 图层收敛）。
import { routeAnomalyWarning } from '@/maps/routeValidation'
import { getFleetTelemetryStreamUrl } from '@/api/dispatch'
import { fetchPeakMode, updatePeakMode, fetchOpsSnapshot, type OpsSnapshot } from '@/api/vertical'
import { useParkScopeStore } from '@/stores/parkScope'
import { useAuthStore } from '@/stores/auth'
import { useDemoMode } from '@/composables/useDemoMode'
import { createSSEClient } from '@/utils/sseClient'
import type { SSEClient } from '@/types/stream'
import { usePredictiveAlert } from '@/composables/usePredictiveAlert'
import type {
  ParkGeofence,
  ParkLayout,
  ParkOrderSnapshot,
  ParkVehicleSnapshot,
} from '@/types/park'

dayjs.extend(relativeTime)
dayjs.locale('zh-cn')

const route = useRoute()
const parkScope = useParkScopeStore()
const authStore = useAuthStore()
const peakEnabled = ref(false)
const peakTemplateCode = ref('DAILY')
const opsMode = ref(false)
const opsSnapshot = ref<OpsSnapshot | null>(null)

type ScreenMode = 'situation' | 'incident'
const screenMode = ref<ScreenMode>('situation')
const screenModeOptions = [
  { label: '态势', value: 'situation' as ScreenMode },
  { label: '事件', value: 'incident' as ScreenMode },
]

// V5-N3: 预测性告警
const predictiveAlertStore = usePredictiveAlert()
const predictiveLowSocVehicles = computed(() => predictiveAlertStore.predictLowSocVehicles.value)
const predictiveDrawerVisible = ref(false)
const selectedPredictiveVehicleId = ref<number | null>(null)

function getVehicleTrend(vehicleId: number) {
  return predictiveAlertStore.getVehicleTrend(vehicleId)
}

// 「园区调度」场景已整条删除（示意底图 park-map.svg、A/B 工位、PARK-* 仿真池都不在了）：
// 这台监控页只剩园区短驳地理一个场景，因此不再有场景开关与 `fsd_tracking_scene` 持久化。
const geoMapAvailable = isGeoMapAvailable()
const geoMapZoom = 15

const showGeoMap = computed(() => geoMapAvailable)

const demo = useDemoMode(() => parkScope.resolveLayoutParkId())
const demoMode = computed(() => demo.demoMode.value)
const demoRemainingLabel = computed(() => demo.remainingLabel.value)
const demoErrorMessage = computed(() => demo.lastError.value)

const geoVehiclesOnMap = computed(() => filterGeoDeliverySimVehicles(filteredVehicles.value))
/**
 * 基地点从接口站点里取（`PARK-IDLE-01` 的坐标）。§6.4 之前它写死在 `parkStationAnchors.ts`，
 * 而 `t_park.anchor_lng/lat` 是**画布锚点**（相差约 273 m），不能拿来当基地用。
 */
const geoBasePosition = computed(() =>
  basePositionFromStations(parkLayout.value?.stations ?? []),
)
const geoOnMapSplit = computed(() =>
  splitVehiclesByBasePresence(geoVehiclesOnMap.value, geoBasePosition.value),
)
// 基地在场数沿用旧口径：按未筛选的全量地理车统计（标记 tooltip 用），在路上/未知按当前筛选结果
const geoVehiclesAtBase = computed(
  () =>
    splitVehiclesByBasePresence(
      filterGeoDeliverySimVehicles(vehicles.value),
      geoBasePosition.value,
    ).atBase,
)
const geoVehiclesOnRoad = computed(() => geoOnMapSplit.value.onRoad)
const geoVehiclesUnknown = computed(() => geoOnMapSplit.value.unknown)

const panelCollapsed = ref(false)
const activeFilter = ref('all')
const selectedId = ref<number | null>(null)
const selectedGeoMarkerId = ref<string | null>(null)
const refreshing = ref(false)
const showL0Circles = ref(
  route.query.l0 === '1' ||
    route.query.l0circles === '1' ||
    localStorage.getItem('fsd_tracking_l0_circles') === 'true',
)
const currentTime = ref(dayjs().format('HH:mm:ss'))
const vehicles = ref<ParkVehicleSnapshot[]>([])
const parkOrders = ref<ParkOrderSnapshot[]>([])
// 整园订单读的是一个候选窗（P0-3），最多 20 条上屏：窗被填满时这个数不代表积压量，
// 面板上那个计数要用"+"说清楚，否则大屏会把"20+"读成"20"。
const parkOrdersTruncated = ref(false)
const parkLayout = ref<ParkLayout | null>(null)
const parkGeofences = ref<ParkGeofence[]>([])
const apiError = ref('')
const backendOnline = ref(false)
const streamConnected = ref(false)
const sseReconnecting = ref(false)
const sseStatus = computed(() => {
  if (streamConnected.value) return 'connected'
  if (sseReconnecting.value) return 'reconnecting'
  return 'disconnected'
})
const sseStatusLabel = computed(() => {
  if (streamConnected.value) return '已连接'
  if (sseReconnecting.value) return '重连中'
  return '已断连'
})
const showSkeleton = computed(() => vehicles.value.length === 0 && apiError.value === '')
const lastStreamAt = ref<string | null>(null)
const lastStreamLatencyMs = ref<number | null>(null)
let sseClient: SSEClient | null = null
let fallbackPollTimer: ReturnType<typeof setInterval> | null = null

const effectiveParkId = computed(() => parkScope.resolveLayoutParkId())

/** 单一场景：这页监控的就是园区试点，园区名不再随场景变化（原 'park' 场景已删）。 */
const activeParkName = '园区短驳试点'

const peakModeLabel = computed(() =>
  peakEnabled.value
    ? `高峰 · ${peakTemplateCode.value === 'PARK_PROMO' ? '园区大促' : peakTemplateCode.value}`
    : '日常生产',
)

async function loadPeakModeState() {
  const parkId = effectiveParkId.value
  if (!parkId) return
  try {
    const state = (await fetchPeakMode(parkId)).data
    peakEnabled.value = state.mode === 'PEAK'
    peakTemplateCode.value = state.templateCode || 'DAILY'
  } catch {
    peakEnabled.value = false
  }
}

async function onPeakModeChange(checked: boolean) {
  const parkId = effectiveParkId.value
  if (!parkId || !authStore.isAdmin) return
  await updatePeakMode({
    parkId,
    mode: checked ? 'PEAK' : 'NORMAL',
    templateCode: peakTemplateCode.value,
  })
}

async function loadOpsSnapshot() {
  if (!opsMode.value) {
    opsSnapshot.value = null
    return
  }
  try {
    opsSnapshot.value = (await fetchOpsSnapshot(effectiveParkId.value ?? undefined)).data
  } catch {
    opsSnapshot.value = null
  }
}

let clockTimer: ReturnType<typeof setInterval> | null = null

const extraFilterOptions = [
  { label: '全部', value: 'all' },
  { label: '仿真车', value: 'SIM' },
  { label: '真实车', value: 'REAL' },
  { label: 'VDA5050', value: 'VDA5050' },
  { label: '低电量', value: 'LOW_BATTERY' },
  { label: '离线', value: 'OFFLINE' },
]

const stageLabels: Record<string, string> = {
  IDLE_PATROL: '空闲巡航',
  STANDBY: '待命中',
  TO_PICKUP: '前往取货',
  HEADING_TO_PICKUP: '前往取货',
  LOADING: '装货中',
  TO_DROPOFF: '配送中',
  HEADING_TO_DROPOFF: '配送中',
  UNLOADING: '卸货中',
  TO_CHARGING: '前往充电',
  CHARGING: '充电中',
  RETURNING_TO_STANDBY: '返回待命',
  PENDING_ASSIGNMENT: '待分配',
  MANUAL_PENDING: '人工介入',
  COMPLETED: '已完成',
  FAILED: '失败',
  OFFLINE: '离线',
}

const sceneVehicles = computed(() => filterGeoDeliverySimVehicles(vehicles.value))

const onlineCount = computed(
  () => sceneVehicles.value.filter((vehicle) => vehicle.onlineStatus === 'ONLINE').length,
)
const busyCount = computed(
  () => sceneVehicles.value.filter((vehicle) => vehicle.dispatchStatus === 'BUSY').length,
)
const chargingCount = computed(
  () => sceneVehicles.value.filter((vehicle) => vehicle.charging).length,
)
const lowBatteryCount = computed(
  () => sceneVehicles.value.filter((vehicle) => vehicle.lowBattery).length,
)

const filteredVehicles = computed(() => {
  const scopedVehicles = sceneVehicles.value
  switch (activeFilter.value) {
    case 'ONLINE':
      return scopedVehicles.filter((vehicle) => vehicle.onlineStatus === 'ONLINE')
    case 'OFFLINE':
      return scopedVehicles.filter((vehicle) => vehicle.onlineStatus === 'OFFLINE')
    case 'BUSY':
      return scopedVehicles.filter((vehicle) => vehicle.dispatchStatus === 'BUSY')
    case 'CHARGING':
      return scopedVehicles.filter((vehicle) => vehicle.charging)
    case 'LOW_BATTERY':
      return scopedVehicles.filter((vehicle) => vehicle.lowBattery)
    case 'SIM':
      return scopedVehicles.filter(isGeoDeliverySimVehicle)
    case 'REAL':
      return scopedVehicles.filter((vehicle) => vehicle.linkMode === 'REAL')
    case 'VDA5050':
      return scopedVehicles.filter((vehicle) => vehicle.linkMode === 'VDA5050')
    default:
      return scopedVehicles
  }
})

const geoMapCenter = computed((): [number, number] => {
  const layout = parkLayout.value
  if (layout?.centerLng != null && layout?.centerLat != null) {
    return [Number(layout.centerLng), Number(layout.centerLat)]
  }
  return defaultMapCenter()
})

const geoMarkers = computed((): GeoMapMarker[] => {
  // 画"可服务的点"：按启停状态筛，不再按站点编码前缀筛（§6.4）。
  // 实测等价：库里 CHG-02…05 全是 INACTIVE，所以 `status !== 'INACTIVE'` 与旧的
  // `!startsWith('PARK-CHG-') || code === 'PARK-CHG-01'` 给出同一批 12 个点；
  // 用 `!== 'INACTIVE'` 而不是 `=== 'ACTIVE'` 是为了容忍不带 status 的旧后端/mock（缺字段就照旧画出来，
  // 而不是把整层点悄悄藏掉）。基地那一侧由下面 CHG-01 的"N 辆车在场"徽标代表，IDLE-01 不重复画。
  const visibleStations = (parkLayout.value?.stations ?? []).filter(
    (station) =>
      isGeoDeliveryStation(station) &&
      station.status !== 'INACTIVE' &&
      station.stationCode !== PARK_BASE_STATION_CODE,
  )
  const stationMarkers = buildOperationalStationMarkers(visibleStations, {
    selectedId: selectedGeoMarkerId.value,
  }).map((marker) => {
    const baseStation = visibleStations.find(
      (station) => station.stationCode === PARK_BASE_CHARGE_STATION_CODE,
    )
    if (!baseStation || marker.id !== `station-${baseStation.stationId}`) return marker
    return {
      ...marker,
      label: `调度基地 · ${geoVehiclesAtBase.value.length} 辆车在场`,
      labelDirection: 'right' as const,
      labelOffset: [10, 0] as [number, number],
    }
  })

  return [
    ...stationMarkers,
    ...geoVehiclesOnRoad.value.flatMap((vehicle) => {
      const position = vehicleGeoPosition(vehicle)
      if (!position) return []
      const marker = toAvGeoMarker(String(vehicle.vehicleId), position, {
        onlineStatus: vehicle.onlineStatus,
        dispatchStatus: vehicle.dispatchStatus,
        charging: vehicle.charging,
        lowBattery: vehicle.lowBattery,
        batteryStatus: vehicle.batteryStatus,
        heading: vehicle.heading ?? null,
        label: `${shortVehicleCode(vehicle.vehicleCode)} · ${vehicle.batteryLevel}%`,
      })
      const selected =
        selectedId.value === vehicle.vehicleId || selectedGeoMarkerId.value === marker.id
      return [{ ...marker, selected, showLabel: selected }]
    }),
  ]
})

const geoPolygons = computed((): GeoMapPolygon[] => buildGeofencePolygons(parkGeofences.value))

const geoPolylines = computed((): GeoMapPolyline[] =>
  buildGeoPolylines(geoVehiclesOnRoad.value, { focusVehicleId: selectedId.value }),
)

const geoCircles = computed((): GeoMapCircle[] => (showL0Circles.value ? L0_COVERAGE_CIRCLES : []))

const selectedVehicle = computed(() => {
  if (!selectedId.value) return null
  return sceneVehicles.value.find((vehicle) => vehicle.vehicleId === selectedId.value) || null
})

const roadRouteHealth = ref<RoadRouteHealth | null>(null)

const geoFitViewPoints = computed((): [number, number][] => {
  if (!showGeoMap.value) return []
  const routePoints = collectRouteFitPoints(geoVehiclesOnRoad.value, {
    focusVehicleId: selectedId.value,
  })
  if (routePoints.length >= 2) return routePoints
  // §6.3 视野策略：无在途路径可跟时，初始视野按**可派单围栏（PARK-ZONE-*）并集**，
  // 不再按 `DEFAULT-BOUNDARY` —— 那是 §13.34 重画后的 4.74 km² 展示包络，按它定视野
  // 等于用"看得见的范围"决定"看得清的范围"，车仍会被压到一小撮。
  const dispatchablePoints = parkGeofences.value
    .filter(
      (fence) =>
        fence.status === 'ACTIVE' &&
        fence.fenceCode?.startsWith('PARK-ZONE-') &&
        (fence.polygon?.length ?? 0) >= 3,
    )
    .flatMap((fence) =>
      (fence.polygon ?? []).map((point) => [Number(point[0]), Number(point[1])] as [number, number]),
    )
  if (dispatchablePoints.length >= 3) return dispatchablePoints
  // 兜底才回到展示包络：可派单围栏尚未加载时，宁可给一个宽视野也不要停在默认缩放
  const serviceEnvelope = parkGeofences.value.find(
    (fence) =>
      fence.scopeCode === 'L1_CANDIDATE_ENVELOPE' && fence.fenceCode === 'DEFAULT-BOUNDARY',
  )
  return (
    serviceEnvelope?.polygon?.map(
      (point) => [Number(point[0]), Number(point[1])] as [number, number],
    ) ?? []
  )
})

function selectGeoMarker(marker: GeoMapMarker) {
  selectedGeoMarkerId.value = marker.id
  if (marker.markerType !== 'vehicle') {
    selectedId.value = null
    return
  }
  const vehicleId = Number(marker.id)
  if (Number.isFinite(vehicleId)) selectedId.value = vehicleId
}

const roadRouteWarning = computed(() => {
  const anomaly = routeAnomalyWarning(geoVehiclesOnMap.value)
  if (anomaly) return anomaly
  const health = roadRouteHealth.value
  if (health && !health.amapDriving && !health.localGraph) {
    return '道路路径不可用：请配置 FSD_AMAP_WEB_SERVICE_KEY 或检查本地路网。'
  }
  const busyVehicles = geoVehiclesOnMap.value.filter((v) => v.dispatchStatus === 'BUSY')
  const hasStraightLine = busyVehicles.some(
    (v) => v.plannedRouteGeo && v.plannedRouteGeo.length === 2 && v.routeSource === 'STRAIGHT_LINE',
  )
  const hasLowVertices = busyVehicles.some(
    (v) => v.plannedRouteGeo && v.plannedRouteGeo.length > 0 && v.plannedRouteGeo.length < 4,
  )
  if (hasStraightLine) return '当前为直线模式，请配置高德 Web 服务 Key 或本地路网。'
  if (hasLowVertices) return '计划路径顶点不足（< 4），路线可能不贴路。'
  if (health?.fallbackCount && health.fallbackCount > 0 && !health.amapDriving) {
    return `本地路网兜底中（近 1h 直线降级 ${health.fallbackCount} 次）。`
  }
  return ''
})

function stageLabel(stage: string) {
  return stageLabels[stage] || stage || '未知'
}

function stageClass(stage: string) {
  if (stage === 'IDLE_PATROL' || stage === 'STANDBY' || stage === 'COMPLETED') return 'stage-idle'
  if (
    stage === 'TO_PICKUP' ||
    stage === 'HEADING_TO_PICKUP' ||
    stage === 'TO_DROPOFF' ||
    stage === 'HEADING_TO_DROPOFF'
  ) {
    return 'stage-moving'
  }
  if (stage === 'LOADING' || stage === 'UNLOADING') return 'stage-loading'
  if (stage === 'TO_CHARGING' || stage === 'CHARGING' || stage === 'RETURNING_TO_STANDBY')
    return 'stage-charging'
  if (stage === 'FAILED' || stage === 'MANUAL_PENDING' || stage === 'OFFLINE') return 'stage-risk'
  return 'stage-default'
}

function targetLabel(targetType: string | null) {
  switch (targetType) {
    case 'PICKUP':
      return '取货'
    case 'DROPOFF':
      return '送货'
    case 'CHARGING':
      return '充电'
    case 'STANDBY':
      return '待命'
    default:
      return '目标'
  }
}

function formatVehicleTarget(vehicle: ParkVehicleSnapshot) {
  if (!vehicle.targetCode) return '--'
  return `${targetLabel(vehicle.targetType)} ${vehicle.targetCode}`
}

function telemetryAgeLabel(vehicle: ParkVehicleSnapshot) {
  if (vehicle.telemetryAgeSeconds == null) return '无上报'
  const threshold = vehicle.telemetryStaleThresholdSeconds
  const base = `${vehicle.telemetryAgeSeconds}s / 阈值 ${threshold ?? '-'}s`
  return vehicle.telemetryStale ? `${base}（不可派车）` : base
}

function linkModeLabel(mode?: string, vehicleCode?: string) {
  if (mode === 'REAL') return 'REAL'
  if (mode === 'VDA5050') return 'VDA5050'
  if (vehicleCode?.startsWith('PARK-AV-')) return '短驳仿真'
  return '园区仿真'
}

function linkModeClass(mode?: string) {
  if (mode === 'REAL') return 'link-real'
  if (mode === 'VDA5050') return 'link-vda5050'
  return 'link-sim'
}

function dispatchLabel(status: string) {
  if (status === 'IDLE') return '空闲'
  if (status === 'BUSY') return '忙碌'
  return status || '未知'
}

function filterByStatus(status: string) {
  activeFilter.value = status
}

function formatOrderTime(value: string | null) {
  if (!value) return '--'
  return dayjs(value).fromNow()
}

function toggleL0Circles() {
  showL0Circles.value = !showL0Circles.value
  localStorage.setItem('fsd_tracking_l0_circles', String(showL0Circles.value))
}

/** 选中车辆：地理图层由 `fit-view-points` / `selected` 自行跟随，这里只改选中态。 */
function focusVehicle(vehicle: ParkVehicleSnapshot) {
  selectedId.value = vehicle.vehicleId
}

function applyRouteFocus() {
  const vehicleIdRaw = route.query.vehicleId
  const orderIdRaw = route.query.orderId

  let vehicleId = vehicleIdRaw != null ? Number(vehicleIdRaw) : null
  if ((vehicleId == null || Number.isNaN(vehicleId)) && orderIdRaw != null) {
    const orderId = Number(orderIdRaw)
    const order = parkOrders.value.find((item) => item.orderId === orderId)
    vehicleId = order?.vehicleId ?? null
  }
  if (vehicleId == null || Number.isNaN(vehicleId)) return

  const vehicle = vehicles.value.find((item) => item.vehicleId === vehicleId)
  if (vehicle) {
    focusVehicle(vehicle)
  } else {
    selectedId.value = vehicleId
  }
}

async function fetchLayout() {
  const parkId = effectiveParkId.value
  if (!parkId) return
  const response = await getParkLayout(parkId)
  parkLayout.value = response.data
}

async function fetchVehicles() {
  const response = await getParkVehicles({ parkId: effectiveParkId.value })
  vehicles.value = response.data || []
}

function formatStreamLatency(ms: number) {
  if (ms < 1000) return `${Math.round(ms)}ms`
  return `${(ms / 1000).toFixed(1)}s`
}

function applyStreamPayload(data: {
  ts?: string
  vehicles?: ParkVehicleSnapshot[]
  parkId?: number
}) {
  const layoutParkId = effectiveParkId.value
  if (data.parkId != null && layoutParkId != null && data.parkId !== layoutParkId) {
    return
  }
  if (data.ts) {
    lastStreamAt.value = data.ts
    const parsed = Date.parse(data.ts)
    if (!Number.isNaN(parsed)) {
      lastStreamLatencyMs.value = Math.max(0, Date.now() - parsed)
    }
  }
  if (data.vehicles && Array.isArray(data.vehicles)) {
    vehicles.value = data.vehicles
    streamConnected.value = true
    sseReconnecting.value = false
    backendOnline.value = true
    apiError.value = ''
  }
}

function initSSEStream() {
  if (sseClient) {
    sseClient.stop()
  }

  sseClient = createSSEClient({
    url: () => getFleetTelemetryStreamUrl(effectiveParkId.value),
    eventName: 'telemetry',
    onMessage: applyStreamPayload,
    onOpen: () => {
      streamConnected.value = true
      sseReconnecting.value = false
      backendOnline.value = true
      apiError.value = ''
      stopFallbackPoll()
    },
    onError: () => {
      streamConnected.value = false
      sseReconnecting.value = true
    },
    onClose: () => {
      streamConnected.value = false
      sseReconnecting.value = true
      startFallbackPoll()
    },
    maxRetries: 10,
    baseDelay: 1000,
    maxDelay: 30000,
  })

  sseClient.start()
}

function startFallbackPoll() {
  if (fallbackPollTimer) return
  // 页面隐藏时暂停轮询（与统一 realtime store 的可见性策略一致，路线图 4.3）
  if (document.hidden) return
  fallbackPollTimer = setInterval(() => {
    fetchVehicles()
      .then(() => {
        backendOnline.value = true
      })
      .catch(() => {
        backendOnline.value = false
      })
    fetchOrders().catch(() => undefined)
  }, 3000)
}

function handleVisibilityForPoll() {
  if (document.hidden) {
    stopFallbackPoll()
  } else {
    startFallbackPoll()
  }
}

document.addEventListener('visibilitychange', handleVisibilityForPoll)

function stopFallbackPoll() {
  if (fallbackPollTimer) {
    clearInterval(fallbackPollTimer)
    fallbackPollTimer = null
  }
}

async function fetchOrders() {
  const response = await getParkOrders()
  parkOrders.value = response.data?.items ?? []
  parkOrdersTruncated.value = response.data?.truncated ?? false
}

async function fetchGeofences() {
  const parkId = effectiveParkId.value
  if (!parkId) {
    parkGeofences.value = []
    return
  }
  try {
    const response = await getParkGeofences(parkId)
    parkGeofences.value = response.data || []
  } catch {
    parkGeofences.value = []
  }
}

async function fetchRoadRouteHealth() {
  if (!showGeoMap.value) return
  try {
    const response = await getRoadRouteHealth()
    roadRouteHealth.value = response.data ?? null
  } catch {
    roadRouteHealth.value = null
  }
}

async function bootstrapData() {
  apiError.value = ''
  try {
    if (parkScope.parks.length === 0) {
      await parkScope.loadParks()
    }
    parkScope.ensureValidSelection()
    await fetchLayout()
    await Promise.all([
      fetchVehicles(),
      fetchOrders(),
      fetchGeofences(),
      loadPeakModeState(),
      fetchRoadRouteHealth(),
    ])
    backendOnline.value = true
  } catch {
    backendOnline.value = false
    apiError.value = '无法连接调度后端（localhost:8080），请启动后点击重试'
  }
}

async function handleParkChange() {
  try {
    await fetchLayout()
    await Promise.all([fetchVehicles(), fetchOrders(), fetchGeofences()])
    initSSEStream()
  } catch {
    apiError.value = '切换园区失败，请确认后端服务正常'
  }
}

async function manualRefresh() {
  refreshing.value = true
  try {
    await Promise.all([fetchVehicles(), fetchOrders()])
    backendOnline.value = true
    apiError.value = ''
  } catch {
    backendOnline.value = false
  } finally {
    setTimeout(() => {
      refreshing.value = false
    }, 500)
  }
}

watch(
  () => parkScope.scopeVersion,
  async () => {
    await handleParkChange()
  },
)

onMounted(async () => {
  await bootstrapData()
  applyRouteFocus()
  initSSEStream()
  clockTimer = setInterval(() => {
    currentTime.value = dayjs().format('HH:mm:ss')
  }, 1000)
})

onUnmounted(() => {
  if (sseClient) {
    // 阶段八 8.2：使用 destroy() 而非 stop()，明确表达组件卸载时的最终清理
    sseClient.destroy()
    sseClient = null
  }
  stopFallbackPoll()
  document.removeEventListener('visibilitychange', handleVisibilityForPoll)
  if (clockTimer) clearInterval(clockTimer)
})
</script>

<style scoped lang="less">
.tracking-page {
  position: absolute;
  inset: 0;
  overflow: hidden;
  background: var(--fsd-surface-page);
}

.screen-mode-incident {
  .side-panel .panel-content {
    border-left-color: color-mix(in srgb, var(--fsd-error) 35%, transparent);
  }

  .stat-item.low-battery .stat-value,
  .vehicle-card.offline .vehicle-id-block strong {
    color: var(--fsd-error);
  }
}

.incident-toolbar {
  padding: 10px 14px;
  margin: 0 12px 8px;
  border-radius: 10px;
  border: 1px solid color-mix(in srgb, var(--fsd-error) 25%, transparent);
  background: color-mix(in srgb, var(--fsd-error) 8%, transparent);
}

.incident-toolbar-head {
  display: flex;
  flex-direction: column;
  gap: 2px;
  margin-bottom: 8px;
}

.incident-title {
  font-size: 13px;
  font-weight: 700;
  color: var(--fsd-error);
}

.incident-hint {
  font-size: 11px;
  color: var(--fsd-text-secondary);
}

.incident-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.ops-panel-incident {
  border: 1px solid color-mix(in srgb, var(--fsd-error) 20%, transparent);
  background: color-mix(in srgb, var(--fsd-error) 5%, transparent);
}

.map-container {
  width: 100%;
  height: 100%;
}

.geo-map-layer {
  position: absolute;
  inset: 0;
  z-index: 1;
}

.geo-map-unconfigured {
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--fsd-surface-page);
}

.geo-map-unconfigured__body {
  max-width: 420px;
  padding: var(--fsd-space-5);
  border-left: 3px solid var(--fsd-error);
  border-radius: var(--fsd-radius-md);
  background: var(--fsd-surface-raised);
  text-align: center;
}

.geo-map-unconfigured__title {
  margin: 0 0 12px;
  font-size: 16px;
  font-weight: 700;
  color: var(--fsd-error);
}

.geo-map-unconfigured__hint {
  margin: 0 0 8px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--fsd-text-secondary);

  code {
    color: var(--fsd-accent);
  }
}

.geo-map-unconfigured__link {
  display: inline-block;
  margin-top: 12px;
  font-size: 13px;
  color: var(--fsd-accent);
  text-decoration: none;

  &:hover {
    text-decoration: underline;
  }
}

.side-panel {
  position: absolute;
  top: 16px;
  left: 16px;
  bottom: 16px;
  width: 400px;
  z-index: 1000;
}

.side-panel.collapsed {
  width: 0;
  overflow: visible;
}

.panel-toggle {
  position: absolute;
  top: 16px;
  right: -14px;
  z-index: 2;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: 1px solid var(--fsd-border);
  border-left: 0;
  border-radius: 0 var(--fsd-radius-sm) var(--fsd-radius-sm) 0;
  background: var(--fsd-surface-raised);
  color: var(--fsd-text-secondary);
  cursor: pointer;
  transition:
    color var(--fsd-transition-base),
    border-color var(--fsd-transition-base),
    background-color var(--fsd-transition-base);

  &:hover {
    color: var(--fsd-accent-strong);
    border-color: var(--fsd-accent-border);
    background: var(--fsd-bg-hover);
  }
}

.side-panel.collapsed .panel-toggle {
  right: auto;
  left: 16px;
  border-right: 0;
  border-left: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-sm) 0 0 var(--fsd-radius-sm);
}

.panel-content {
  display: flex;
  flex-direction: column;
  gap: 0;
  min-height: 0;
  height: 100%;
  padding: var(--fsd-space-4);
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-md);
  background: var(--fsd-surface-raised);
  box-shadow: var(--fsd-shadow-popover);
}

.panel-header {
  display: flex;
  flex-direction: column;
  align-items: stretch;
  gap: 6px;
}

.section-head,
.detail-header,
.detail-row,
.panel-footer,
.route-line,
.header-row,
.header-actions,
.vehicle-card-head,
.vehicle-card-meta,
.order-card-head,
.order-card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.header-row {
  gap: 10px;
  min-width: 0;
}

.header-title-wrap {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: 1;
  min-width: 0;
}

.header-actions {
  gap: 6px;
  flex-shrink: 0;
}

.api-alert {
  position: absolute;
  top: 18px;
  left: 50%;
  z-index: 1100;
  display: flex;
  align-items: center;
  gap: var(--fsd-space-2);
  max-width: calc(100% - 32px);
  padding: var(--fsd-space-2) var(--fsd-space-3);
  border-left: 3px solid var(--fsd-error);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-surface-overlay);
  color: var(--fsd-text-primary);
  font-size: var(--fsd-text-sm);
  box-shadow: var(--fsd-shadow-popover);
  transform: translateX(-50%);
}

.api-alert-dot {
  width: 8px;
  height: 8px;
  flex: 0 0 auto;
  border-radius: var(--fsd-radius-full);
  background: var(--fsd-error);
}

.api-alert-dot.warning {
  background: var(--fsd-warning);
}

.road-route-warning {
  top: 64px;
  border-left-color: var(--fsd-warning);
  color: var(--fsd-warning);
}

.api-alert-retry {
  min-height: 32px;
  padding: 4px 10px;
  border: 1px solid var(--fsd-warning);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-warning-bg);
  color: var(--fsd-warning);
  cursor: pointer;
}

.header-title {
  margin: 0;
  color: var(--fsd-text-primary);
  font-size: 16px;
  font-weight: 700;
  letter-spacing: -0.02em;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  min-width: 0;
}

.header-sub {
  margin: 0;
  color: var(--fsd-text-secondary);
  font-size: 12px;
  line-height: 1.5;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 10px;

  .stream-latency {
    color: var(--fsd-success);
    font-variant-numeric: tabular-nums;
  }
}

.header-sub-line {
  min-width: 0;
}

.header-controls {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
  margin-top: 10px;
}

.demo-mode-header {
  margin-top: 10px;
  width: 100%;
}

.map-scope-hint {
  margin: 0;
  width: 100%;
  font-size: 11px;
  line-height: 1.45;
  color: var(--fsd-warning);
}

.pilot-badge {
  display: inline-block;
  margin-right: 8px;
  padding: 2px 8px;
  border-radius: 4px;
  font-size: 11px;
  font-weight: 600;
  color: var(--fsd-success);
  background: var(--fsd-success-bg);
  border: 1px solid color-mix(in srgb, var(--fsd-success) 35%, transparent);
}

.map-scope-hint.geo {
  color: var(--fsd-accent);
}

.mode-toggle {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
  color: var(--fsd-text-secondary);
}

.live-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 3px 10px;
  border-radius: 999px;
  border: 1px solid color-mix(in srgb, var(--fsd-error) 28%, transparent);
  background: color-mix(in srgb, var(--fsd-error) 8%, transparent);
  color: var(--fsd-error);
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0.12em;
}

.live-badge.live {
  border-color: color-mix(in srgb, var(--fsd-success) 30%, transparent);
  background: color-mix(in srgb, var(--fsd-success) 8%, transparent);
  color: var(--fsd-success);
}

.live-badge.stream {
  border-color: color-mix(in srgb, var(--fsd-accent) 40%, transparent);
  background: var(--fsd-accent-selected);
  color: var(--fsd-accent);
}

.live-pulse {
  width: 6px;
  height: 6px;
  border-radius: 999px;
  background: currentColor;
}

.panel-toolbar {
  margin-top: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--fsd-border);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.toolbar-field {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
}

.toolbar-label {
  color: var(--fsd-text-secondary);
  font-size: 12px;
  flex-shrink: 0;
  width: 36px;
}

.mobile-entry {
  padding: 6px 10px;
  border-radius: 8px;
  background: var(--fsd-accent-bg);
  border: 1px solid var(--fsd-accent-border);
  color: var(--fsd-accent);
  text-decoration: none;
  font-size: 11px;
  font-weight: 500;
  white-space: nowrap;
  flex-shrink: 0;
  transition:
    background-color var(--fsd-transition-base),
    border-color var(--fsd-transition-base);

  &:hover {
    background: color-mix(in srgb, var(--fsd-accent) 16%, transparent);
    color: var(--fsd-accent);
  }
}

.refresh-btn,
.detail-close {
  width: 34px;
  height: 34px;
  border: 1px solid var(--fsd-border);
  border-radius: 8px;
  background: color-mix(in srgb, var(--fsd-bg-deep) 60%, transparent);
  color: var(--fsd-text-secondary);
  cursor: pointer;
  transition:
    color var(--fsd-transition-base),
    border-color var(--fsd-transition-base);

  &:hover {
    color: var(--fsd-accent);
    border-color: var(--fsd-accent-border);
  }
}

.refresh-btn.spinning {
  border-color: var(--fsd-accent);
  color: var(--fsd-accent);
}

.stat-strip {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 6px;
  margin-top: 12px;
}

.stat-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  padding: 8px 4px;
  border: 1px solid var(--fsd-border);
  border-radius: 10px;
  background: color-mix(in srgb, var(--fsd-bg-deep) 45%, transparent);
  color: var(--fsd-text-primary);
  cursor: pointer;
  transition:
    border-color var(--fsd-transition-base),
    background var(--fsd-transition-base);
  text-align: center;
}

.stat-item:hover {
  border-color: var(--fsd-border);
  background: var(--fsd-bg-hover);
}

.stat-item.active {
  border-color: var(--fsd-accent-border);
  background: var(--fsd-accent-bg);
}

.stat-item.online.active {
  border-color: color-mix(in srgb, var(--fsd-success) 35%, transparent);
  background: color-mix(in srgb, var(--fsd-success) 8%, transparent);
}

.stat-item.busy.active {
  border-color: color-mix(in srgb, var(--fsd-accent) 35%, transparent);
  background: color-mix(in srgb, var(--fsd-accent) 8%, transparent);
}

.stat-item.charging.active {
  border-color: color-mix(in srgb, var(--fsd-warning) 35%, transparent);
  background: color-mix(in srgb, var(--fsd-warning) 8%, transparent);
}

.stat-item.low-battery.active {
  border-color: color-mix(in srgb, var(--fsd-error) 40%, transparent);
  background: color-mix(in srgb, var(--fsd-error) 8%, transparent);
}

.stat-item .stat-value {
  font-size: 18px;
  font-weight: 700;
  font-family: 'JetBrains Mono', monospace;
  line-height: 1.2;
}

.stat-item.total .stat-value {
  color: var(--fsd-text-primary);
}

.stat-item.online .stat-value {
  color: var(--fsd-success);
}

.stat-item.busy .stat-value {
  color: var(--fsd-info);
}

.stat-item.low-battery .stat-value {
  color: var(--fsd-error);
}

.stat-item.charging .stat-value {
  color: var(--fsd-warning);
}

.stat-item .stat-label {
  font-size: 10px;
  color: var(--fsd-text-secondary);
  letter-spacing: 0.02em;
}

.filter-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
  padding-bottom: 12px;
}

.filter-chip {
  min-height: 32px;
  padding: 5px 10px;
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-surface-status);
  color: var(--fsd-text-secondary);
  cursor: pointer;
  font-size: 11px;
  line-height: 1.2;
  transition:
    border-color var(--fsd-transition-base),
    color var(--fsd-transition-base),
    background-color var(--fsd-transition-base);

  &:hover {
    color: var(--fsd-text-primary);
    border-color: var(--fsd-border);
  }
}

.filter-chip.active {
  border-color: var(--fsd-accent-border);
  background: var(--fsd-accent-bg);
  color: var(--fsd-accent);
}

.filter-chip-layer {
  margin-left: auto;
}

.panel-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  margin-top: 4px;
  padding-right: 2px;
  display: flex;
  flex-direction: column;
  gap: 0;
}

.panel-section {
  padding-top: 14px;
}

.panel-section-orders {
  margin-top: 4px;
  padding-top: 16px;
  border-top: 1px solid var(--fsd-border);
}

.section-head {
  margin-bottom: 8px;
  gap: 8px;
  justify-content: flex-start;
}

.section-title {
  color: var(--fsd-text-secondary);
  font-size: 12px;
  font-weight: 600;
  letter-spacing: 0.04em;
}

.section-count {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 20px;
  height: 20px;
  padding: 0 6px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--fsd-bg-deep) 80%, transparent);
  border: 1px solid var(--fsd-border);
  color: var(--fsd-text-tertiary);
  font-size: 11px;
  font-family: 'JetBrains Mono', monospace;
  font-weight: 600;
}

.card-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.order-list {
  padding-bottom: 4px;
}

.info-card {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid var(--fsd-border);
  border-radius: 10px;
  background: color-mix(in srgb, var(--fsd-bg-deep) 45%, transparent);
  text-align: left;
  color: var(--fsd-text-primary);
  transition:
    border-color var(--fsd-transition-base),
    background var(--fsd-transition-base);
}

.vehicle-card {
  cursor: pointer;

  &:hover {
    border-color: var(--fsd-border);
    background: var(--fsd-bg-hover);
  }
}

.vehicle-card.selected {
  border-color: var(--fsd-accent);
  border-left: 3px solid var(--fsd-accent);
  background: var(--fsd-accent-selected);
}

.vehicle-card.offline {
  opacity: 0.68;
}

.vehicle-id-block {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;

  strong {
    font-family: 'JetBrains Mono', monospace;
    font-size: 13px;
    color: var(--fsd-text-primary);
  }
}

.vehicle-name {
  color: var(--fsd-text-tertiary);
  font-size: 11px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vehicle-card-meta {
  margin-top: 8px;
  gap: 6px;
  flex-wrap: wrap;
  justify-content: flex-start;
}

.meta-dispatch {
  color: var(--fsd-text-secondary);
  font-size: 11px;
}

.meta-battery {
  margin-left: auto;
  font-family: 'JetBrains Mono', monospace;
  font-size: 11px;
  color: var(--fsd-text-secondary);
}

.meta-battery.low {
  color: var(--fsd-warning);
}

.route-line {
  margin-top: 6px;
  gap: 6px;
  justify-content: flex-start;
  color: var(--fsd-text-secondary);
  font-size: 12px;
  font-family: 'JetBrains Mono', monospace;
}

.order-card-foot {
  margin-top: 6px;
  font-size: 11px;
  color: var(--fsd-text-tertiary);
}

.card-tags {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
  margin-top: 8px;
}

.mini-tag,
.detail-flag {
  display: inline-flex;
  align-items: center;
  padding: 3px 8px;
  border-radius: 999px;
  font-size: 10px;
  line-height: 1;
}

.mini-tag {
  border: 1px solid var(--fsd-border-split);
}

.target-tag {
  background: color-mix(in srgb, var(--fsd-accent) 10%, transparent);
  color: var(--fsd-accent);
}

.charging-tag,
.detail-flag.active {
  background: var(--fsd-warning-bg);
  color: var(--fsd-warning);
}

.risk-tag,
.detail-flag.danger {
  background: color-mix(in srgb, var(--fsd-error) 14%, transparent);
  color: var(--fsd-error);
}

.status-dot {
  width: 10px;
  height: 10px;
  border-radius: 999px;
}

.dot-online {
  background: var(--fsd-success);
}
.dot-offline {
  background: var(--fsd-error);
}

.link-mode-pill {
  margin-left: 6px;
  padding: 1px 6px;
  border-radius: 999px;
  font-size: 9px;
  font-weight: 700;
  letter-spacing: 0.04em;
  vertical-align: middle;
}

.link-sim {
  background: color-mix(in srgb, var(--fsd-accent) 14%, transparent);
  color: var(--fsd-accent);
}

.link-real {
  background: color-mix(in srgb, var(--fsd-warning) 16%, transparent);
  color: var(--fsd-warning);
}

.link-vda5050 {
  background: color-mix(in srgb, var(--fsd-accent) 16%, transparent);
  color: var(--fsd-accent);
}

.stage-pill {
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 10px;
  font-weight: 700;
}

.stage-idle {
  background: var(--fsd-success-bg);
  color: var(--fsd-success);
}

.stage-moving {
  background: var(--fsd-accent-selected);
  color: var(--fsd-info);
}

.stage-loading {
  background: var(--fsd-warning-bg);
  color: var(--fsd-warning);
}

.stage-charging {
  background: color-mix(in srgb, var(--fsd-warning) 10%, transparent);
  color: var(--fsd-warning);
}

.stage-risk {
  background: var(--fsd-error-bg);
  color: var(--fsd-error);
}

.stage-default {
  background: var(--fsd-neutral-bg);
  color: var(--fsd-text-secondary);
}

.order-card-head {
  gap: 8px;
  min-width: 0;
}

.order-link,
.detail-link {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--fsd-text-primary);
  text-decoration: none;
  font-family: 'JetBrains Mono', monospace;
  font-size: 12px;
}

.route-arrow {
  color: var(--fsd-accent);
}

.empty-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 18px 10px;
  color: var(--fsd-text-secondary);
}

.panel-footer {
  flex-shrink: 0;
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px solid var(--fsd-border);
  color: var(--fsd-text-tertiary);
  font-size: 11px;
}

.footer-time {
  font-family: 'JetBrains Mono', monospace;
  color: var(--fsd-text-secondary);
}

.legend {
  position: absolute;
  right: var(--fsd-space-3);
  bottom: var(--fsd-space-3);
  z-index: 1000;
  display: flex;
  flex-wrap: wrap;
  gap: var(--fsd-space-2);
  padding: var(--fsd-space-2) var(--fsd-space-3);
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-surface-overlay);
  box-shadow: var(--fsd-shadow-popover);
}

.legend-item {
  display: flex;
  align-items: center;
  gap: 6px;
  color: var(--fsd-text-secondary);
  font-size: 11px;
}

.legend-dot {
  width: 8px;
  height: 8px;
  border-radius: 999px;
  flex-shrink: 0;
}

.legend-dot.station-a {
  background: var(--fsd-success);
}

.legend-dot.station-b {
  background: var(--fsd-error);
}

.legend-dot.parking {
  background: var(--fsd-accent);
}

.legend-dot.legend-dot-charging {
  background: var(--fsd-warning);
}

.legend-dot.legend-dot-busy {
  background: var(--fsd-info);
}

.detail-mask {
  position: absolute;
  inset: 0;
  display: flex;
  justify-content: flex-end;
  padding: 24px;
  pointer-events: none;
  z-index: 1100;
}

.detail-card {
  width: min(320px, 100%);
  pointer-events: auto;
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-lg);
  background: var(--fsd-surface-overlay);
  box-shadow: var(--fsd-shadow-popover);
}

.detail-header {
  padding: var(--fsd-space-4);
  border-bottom: 1px solid var(--fsd-border-split);
}

.detail-code {
  color: var(--fsd-text-primary);
  font-family: 'JetBrains Mono', monospace;
  font-size: 16px;
  font-weight: 700;
}

.detail-name {
  margin-top: 4px;
  color: var(--fsd-text-secondary);
  font-size: 13px;
}

.detail-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px 18px 18px;
  color: var(--fsd-text-primary);
}

.detail-row span:first-child {
  color: var(--fsd-text-secondary);
}

@media (max-width: 1200px) {
  .side-panel {
    width: 320px;
  }

  .stat-strip {
    grid-template-columns: repeat(2, 1fr);
  }

  .filter-chip-layer {
    margin-left: 0;
  }
}
.ops-panel {
  padding: 8px 12px;
  border-bottom: 1px solid var(--fsd-border-split);
  max-height: 220px;
  overflow: auto;
}
.ops-line {
  font-size: 12px;
  color: var(--fsd-text-secondary);
  padding: 2px 0;
}

/* V5-T2: SSE 连接状态指示器 */
.sse-status-bar {
  position: absolute;
  top: 0;
  right: 0;
  left: 0;
  z-index: 100;
  display: flex;
  align-items: center;
  gap: var(--fsd-space-2);
  padding: 4px var(--fsd-space-4);
  font-size: var(--fsd-text-xs);
  transition:
    background-color var(--fsd-transition-base),
    color var(--fsd-transition-base);
}

.sse-status-dot {
  width: 8px;
  height: 8px;
  border-radius: var(--fsd-radius-full);
  flex-shrink: 0;
}

.sse-status-text {
  font-weight: 600;
  font-size: 11px;
  text-transform: uppercase;
  letter-spacing: 0.04em;
}

.sse-status-retry {
  font-size: 11px;
  opacity: 0.7;
}

.sse-connected {
  background: var(--fsd-accent-selected);
  color: var(--fsd-accent-strong);
}

.sse-connected .sse-status-dot {
  background: var(--fsd-accent);
}

.sse-reconnecting {
  background: var(--fsd-warning-bg);
  color: var(--fsd-warning);
}

.sse-reconnecting .sse-status-dot {
  background: var(--fsd-warning);
}

.sse-disconnected {
  background: var(--fsd-error-bg);
  color: var(--fsd-error);
}

.sse-disconnected .sse-status-dot {
  background: var(--fsd-error);
}

/* V5-N3: 预测性告警 */
.predictive-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.predictive-card {
  padding: var(--fsd-space-3);
  border-bottom: 1px solid var(--fsd-border-split);
  background: transparent;
  cursor: pointer;
  transition: background-color var(--fsd-transition-base);

  &:hover {
    background: var(--fsd-bg-hover);
  }

  &.trend-rapid_decline {
    border-left: 3px solid var(--fsd-error);
  }

  &.trend-slight_decline {
    border-left: 3px solid var(--fsd-warning);
  }

  &.trend-stable {
    border-left: 3px solid var(--fsd-success);
  }
}

.predictive-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 6px;

  strong {
    font-family: 'JetBrains Mono', monospace;
    font-size: 14px;
    color: var(--fsd-text-primary);
  }
}

.predictive-soc {
  font-family: 'JetBrains Mono', monospace;
  font-size: 16px;
  font-weight: 700;
  color: var(--fsd-warning);
}

.predictive-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.predictive-minutes {
  font-size: 12px;
  color: var(--fsd-text-secondary);
}

.trend-indicator {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 11px;
  color: var(--fsd-text-secondary);
}

.trend-detail {
  padding: 12px;
  border-radius: 8px;
  background: color-mix(in srgb, var(--fsd-bg-deep) 45%, transparent);
  font-size: 13px;
  color: var(--fsd-text-secondary);

  p {
    margin: 4px 0;
  }
}
</style>
