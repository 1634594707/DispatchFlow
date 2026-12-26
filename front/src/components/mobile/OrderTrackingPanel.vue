<template>
  <section class="tracking-panel">
    <div class="panel-head">
      <div>
        <span class="panel-title">{{ panelTitle }}</span>
        <span class="panel-sub">{{ order.orderNo }}</span>
      </div>
      <span class="stage-badge" :class="stageClass(order.runtimeStage)">
        {{ stageLabel(order.runtimeStage) }}
      </span>
    </div>

    <div v-if="connectionStale" class="connection-alert" role="status">
      <strong>追踪连接中断</strong>
      <span>当前显示最后一次成功获取的信息。</span>
    </div>
    <p v-if="lastUpdatedLabel" class="tracking-freshness">
      追踪信息最近更新于 {{ lastUpdatedLabel }}
    </p>

    <div v-if="activeOrders.length > 1" class="order-switch">
      <button
        v-for="item in activeOrders.slice(0, 5)"
        :key="item.orderId"
        type="button"
        class="order-chip"
        :class="{ active: order.orderId === item.orderId }"
        @click="$emit('selectOrder', item.orderId)"
      >
        {{ item.orderNo }}
      </button>
    </div>

    <!-- 图层读数用于追踪地图回归验收。 -->
    <div
      v-if="!isTerminalUnsuccessful"
      class="map-shell"
      data-testid="tracking-map-legend"
      :data-vehicle-markers="layerSummary?.vehicles ?? -1"
      :data-position-unknown="layerSummary?.positionUnknown ?? -1"
      :data-swap-markers="layerSummary?.swap ?? -1"
      :data-charging-markers="layerSummary?.charging ?? -1"
      :data-facility-points="layerSummary?.facilityPoints ?? -1"
      :data-fence-flash="fenceFlash ? 'on' : 'off'"
    >
      <div v-if="routeAnomalyText" class="route-anomaly">{{ routeAnomalyText }}</div>

      <div v-if="geoMapAvailable" class="map-wrap geo">
        <GeoMap
          class="geo-map"
          :center="mapCenter"
          :zoom="16"
          :markers="geoMarkers"
          :polylines="geoPolylines"
          :polygons="geoPolygons"
          :fit-view-points="fitViewPoints"
          :fit-view-on-change="Boolean(vehicle)"
          :show-level-switcher="false"
          :show-layer-switcher="false"
        />
      </div>
      <div v-else class="map-wrap geo-map-unconfigured" data-testid="tracking-map-unconfigured">
        <p>地理底图当前不可用，请检查地图配置。</p>
      </div>

      <div class="map-meta">
        <span v-if="remainingLabel" class="eta-pill">{{ remainingLabel }}</span>
        <router-link v-if="order.vehicleId" class="screen-link" :to="screenLink"
          >大屏跟车 →</router-link
        >
      </div>

      <!--
        ⚠ "位置未知"必须显式报出来：那是接口没给真经纬度的车 —— 不画点（也不许拿像素 x/y 换算，
        §7.5 逐行契约），但更不能静默消失："少画 1 台"和"这台车没有位置"在页面上得长得不一样。
        车队规模与补能点数量不在这里报：那是运营侧叙事，看 PC 大屏。
      -->
      <p v-if="layerSummary && layerSummary.positionUnknown > 0" class="map-legend">
        <span class="legend-item warn">{{ layerSummary.positionUnknown }} 台位置未知</span>
      </p>

      <!-- 对外规格（§4 T2-d）：静态文案，`t_vehicle` 没有续航/容量列，见 constants/vehicleSpec.ts -->
      <p v-if="vehicleSpec" class="vehicle-spec" data-testid="vehicle-spec">{{ vehicleSpec }}</p>
    </div>

    <div v-if="!isCompleted && !isTerminalUnsuccessful && order.estimatedArrivalTime" class="eta-info">
      <span class="eta-label">预计到达</span>
      <span class="eta-time">{{ formatTime(order.estimatedArrivalTime) }}</span>
    </div>

    <div v-if="!isTerminalUnsuccessful" class="summary-grid">
      <div class="summary-cell">
        <label>取货</label>
        <strong>{{ order.pickupStation.stationCode }}</strong>
        <span>{{ order.pickupStation.stationName }}</span>
      </div>
      <div class="summary-cell">
        <label>送货</label>
        <strong>{{ order.dropoffStation.stationCode }}</strong>
        <span>{{ order.dropoffStation.stationName }}</span>
      </div>
      <div class="summary-cell">
        <label>车辆</label>
        <strong>{{ order.vehicleCode || '待分配' }}</strong>
        <span>{{ currentTargetLabel }}</span>
      </div>
      <div class="summary-cell">
        <label>阶段</label>
        <strong>{{ stageLabel(order.runtimeStage) }}</strong>
        <span>{{ timelineHint }}</span>
      </div>
    </div>

    <div v-if="!isTerminalUnsuccessful" class="timeline">
      <div
        v-for="step in timelineSteps"
        :key="step.key"
        class="timeline-step"
        :class="{ active: step.active }"
      >
        <span class="dot" />
        <span>{{ step.label }}</span>
      </div>
    </div>

    <div
      v-if="isCompleted || isFailed || isCancelled"
      class="completed-cta"
      :class="{ 'terminal-failure': isFailed, 'terminal-cancelled': isCancelled }"
      role="status"
    >
      <p v-if="isFailed">配送未能完成。{{ order.failReasonMsg || '暂未提供失败原因，可联系园区调度员核对。' }}</p>
      <p v-else-if="isCancelled">此订单已取消，如仍需配送，可重新下单。</p>
      <p v-else>本单已送达，可继续下一单短驳配送。</p>
      <p v-if="isCompleted && order.finishTime" class="terminal-time">
        完成时间 {{ formatTime(order.finishTime) }}
      </p>
      <button type="button" class="cta-btn" @click="$emit('orderAgain')">
        {{ isCompleted ? '再下一单' : '重新下单' }}
      </button>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import GeoMap from '@/components/map/GeoMap.vue'
import { parkDeliveryStageLabel } from '@/constants/parkDelivery'
import type { GeoMapMarker, GeoMapPolygon, GeoMapPolyline } from '@/maps/types'
import type { ParkOrderSnapshot, ParkOrderTrackRow, ParkStation, ParkVehicleSnapshot } from '@/types/park'

/** 传给地图图层的 marker 计数（§4 T2-a/T2-c）：由页面算好，面板只负责把这行读数画出来。 */
interface TrackingLayerSummary {
  vehicles: number
  positionUnknown: number
  swap: number
  charging: number
  facilityPoints: number
}

const props = defineProps<{
  order: ParkOrderSnapshot
  /** `/admin/park/track` 的精简行（§16.3）：切换芯片只用到 orderId/orderNo，不需要整园快照。 */
  activeOrders: ParkOrderTrackRow[]
  vehicle: ParkVehicleSnapshot | null
  geoMapAvailable: boolean
  mapCenter: [number, number]
  geoMarkers: GeoMapMarker[]
  geoPolylines: GeoMapPolyline[]
  geoPolygons: GeoMapPolygon[]
  fitViewPoints: [number, number][]
  routeAnomalyText: string | null
  screenLink: { path: string; query: Record<string, string> }
  remainingLabel?: string | null
  lastUpdatedLabel?: string | null
  connectionStale?: boolean
  /** 传给地图图层的 marker 计数（§4 T2-a/T2-c），缺省则不画这行读数。 */
  layerSummary?: TrackingLayerSummary | null
  /** 车辆对外规格文案（§4 T2-d）。 */
  vehicleSpec?: string | null
  /** 围栏描边正在闪（§4 T2-f）：只作为 data 属性透出，样式在图层侧。 */
  fenceFlash?: boolean
}>()

defineEmits<{
  selectOrder: [orderId: number]
  orderAgain: []
}>()

const isCompleted = computed(() => props.order.runtimeStage === 'COMPLETED')
const isFailed = computed(() => props.order.runtimeStage === 'FAILED')
const isCancelled = computed(() => props.order.runtimeStage === 'CANCELLED')
const isTerminalUnsuccessful = computed(() => isFailed.value || isCancelled.value)

const panelTitle = computed(() => {
  switch (props.order.runtimeStage) {
    case 'PENDING_ASSIGNMENT':
    case 'PENDING_ASSIGN':
    case 'WAITING_DISPATCH':
      return '已接单，正在安排车辆'
    case 'HEADING_TO_PICKUP':
    case 'TO_PICKUP':
      return '车辆正在前往取货点'
    case 'LOADING':
      return '车辆已到达，请完成装货'
    case 'HEADING_TO_DROPOFF':
    case 'TO_DROPOFF':
      return '正在配送'
    case 'UNLOADING':
      return '车辆已到达送货点，请完成交接'
    case 'MANUAL_PENDING':
      return '配送遇到异常，调度员正在处理'
    case 'FAILED':
      return '配送失败'
    case 'CANCELLED':
      return '订单已取消'
    case 'COMPLETED':
      return '配送已完成'
    default:
      return parkDeliveryStageLabel(props.order.runtimeStage)
  }
})

const currentTarget = computed((): ParkStation | null => {
  const stage = props.order.runtimeStage
  if (['TO_DROPOFF', 'HEADING_TO_DROPOFF', 'UNLOADING', 'COMPLETED'].includes(stage)) {
    return props.order.dropoffStation
  }
  return props.order.pickupStation
})

const currentTargetLabel = computed(() => {
  if (!currentTarget.value) return '--'
  const toDropoff = ['TO_DROPOFF', 'HEADING_TO_DROPOFF', 'UNLOADING', 'COMPLETED'].includes(
    props.order.runtimeStage,
  )
  return `${toDropoff ? '送货' : '取货'} · ${currentTarget.value.stationCode}`
})

const timelineState = computed(() => {
  const stage = props.order.runtimeStage
  if (stage === 'FAILED' || stage === 'CANCELLED') return 0
  if (stage === 'COMPLETED') return 4
  if (['TO_DROPOFF', 'HEADING_TO_DROPOFF', 'UNLOADING'].includes(stage)) return 3
  if (['TO_PICKUP', 'HEADING_TO_PICKUP', 'LOADING'].includes(stage)) return 2
  return 1
})

const timelineSteps = computed(() => [
  { key: 'accepted', label: '已接单', active: timelineState.value >= 1 },
  { key: 'pickup', label: '前往取货', active: timelineState.value >= 2 },
  { key: 'delivery', label: '配送中', active: timelineState.value >= 3 },
  { key: 'done', label: '已送达', active: timelineState.value >= 4 },
])

const timelineHint = computed(() => {
  if (isCompleted.value) return '可继续下单'
  if (isFailed.value) return '配送未能完成，请查看处理说明'
  if (isCancelled.value) return '此订单已取消'
  if (props.order.runtimeStage === 'MANUAL_PENDING') return '调度员正在处理配送异常'
  if (props.order.runtimeStage === 'LOADING') return '车辆已到达取货点，请完成装货'
  if (props.order.runtimeStage === 'UNLOADING') return '车辆已到达送货点，请完成交接'
  if (timelineState.value >= 3) return '沿道路前往送货点'
  if (timelineState.value >= 2) return '沿道路前往取货点'
  return '已接单，正在安排车辆'
})

function stageLabel(stage: string) {
  return parkDeliveryStageLabel(stage)
}

function stageClass(stage: string) {
  if (stage === 'COMPLETED') return 'done'
  if (stage === 'CANCELLED') return 'cancelled'
  if (stage === 'FAILED' || stage === 'MANUAL_PENDING') return 'risk'
  if (stage === 'LOADING' || stage === 'UNLOADING') return 'hold'
  return 'run'
}

function formatTime(time: string): string {
  const date = new Date(time)
  if (Number.isNaN(date.getTime())) return time
  return date.toLocaleString('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  })
}
</script>

<style scoped lang="less">
.tracking-panel {
  padding: var(--fsd-space-4);
  border-block: 1px solid var(--fsd-border);
  background: var(--fsd-bg-base);
}

.panel-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
  position: relative;
}

.panel-title {
  display: block;
  font-family: var(--fsd-font-display);
  font-size: 16px;
  font-weight: 600;
  color: var(--fsd-text-heading);
  letter-spacing: -0.015em;
}

.panel-sub {
  display: block;
  margin-top: 4px;
  font-family: var(--fsd-font-mono);
  font-size: 11px;
  color: var(--fsd-text-tertiary);
  letter-spacing: -0.01em;
}

.stage-badge {
  flex-shrink: 0;
  padding: 4px 8px;
  border-radius: var(--fsd-radius-sm);
  font-size: 10px;
  font-weight: 600;
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.stage-badge.run {
  color: var(--fsd-accent);
  background: var(--fsd-accent-bg);
  border: 1px solid var(--fsd-accent-border);
}

.stage-badge.hold {
  color: var(--fsd-warning);
  background: var(--fsd-warning-bg);
  border: 1px solid color-mix(in srgb, var(--fsd-warning) 30%, transparent);
}

.stage-badge.done {
  color: var(--fsd-success);
  background: var(--fsd-success-bg);
  border: 1px solid color-mix(in srgb, var(--fsd-success) 30%, transparent);
}

.stage-badge.cancelled {
  color: var(--fsd-text-secondary);
  background: var(--fsd-bg-elevated);
  border: 1px solid var(--fsd-border);
}

.stage-badge.risk {
  color: var(--fsd-error);
  background: var(--fsd-error-bg);
  border: 1px solid color-mix(in srgb, var(--fsd-error) 30%, transparent);
}

.tracking-freshness {
  margin: -4px 0 12px;
  font-size: 11px;
  color: var(--fsd-text-secondary);
}

.connection-alert {
  display: grid;
  gap: var(--fsd-space-1);
  margin-bottom: var(--fsd-space-3);
  padding: var(--fsd-space-2) var(--fsd-space-3);
  border-left: 3px solid var(--fsd-warning);
  background: var(--fsd-warning-bg);
  color: var(--fsd-warning);
  font-size: var(--fsd-text-xs);
}

.connection-alert strong {
  color: var(--fsd-warning);
}

.order-switch {
  display: flex;
  gap: 6px;
  overflow-x: auto;
  margin-bottom: 12px;
  padding-bottom: 4px;
  scrollbar-width: none;

  &::-webkit-scrollbar {
    display: none;
  }
}

.order-chip {
  flex: 0 0 auto;
  min-height: var(--fsd-touch-target-min);
  padding: 0 12px;
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-bg-elevated);
  color: var(--fsd-text-secondary);
  font-family: var(--fsd-font-mono);
  font-size: 11px;
  font-weight: 600;
  transition:
    background-color var(--fsd-transition-base),
    border-color var(--fsd-transition-base),
    color var(--fsd-transition-base);

  &:hover {
    border-color: var(--fsd-border-active);
    color: var(--fsd-text-primary);
  }
}

.order-chip.active {
  border-color: var(--fsd-accent-border);
  background: var(--fsd-accent-selected);
  color: var(--fsd-accent-strong);
}

.map-shell {
  position: relative;
  padding: var(--fsd-space-2);
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-md);
  background: var(--fsd-bg-deep);
}

.route-anomaly {
  position: absolute;
  top: var(--fsd-space-3);
  left: 50%;
  z-index: 5;
  max-width: calc(100% - 2 * var(--fsd-space-3));
  padding: 6px var(--fsd-space-3);
  border-left: 3px solid var(--fsd-error);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-error-bg);
  color: var(--fsd-error);
  font-size: 11px;
  font-weight: var(--fsd-font-semibold);
  text-align: center;
  transform: translateX(-50%);
}

.map-wrap {
  position: relative;
  width: 100%;
  aspect-ratio: 16 / 11;
  border-radius: var(--fsd-radius-md);
  overflow: hidden;
  background: var(--fsd-bg-deep);
}

.geo-map {
  width: 100%;
  height: 100%;
  min-height: 220px;
}

/* 没有地理底图时不再退回园区示意图（示意场景已随 §园区调度删除）：明说什么条件下才有图。 */
.geo-map-unconfigured {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: var(--fsd-space-4);
  background: var(--fsd-bg-base);
  color: var(--fsd-text-secondary);
  font-size: 12px;
  line-height: 1.6;
  text-align: center;

  code {
    color: var(--fsd-accent);
  }
}

.map-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 12px;
}

/* 图层读数：点的颜色对齐 `stationLayers.ts` 的角色色，图例和地图图标才是同一件事。 */
.map-legend {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 8px;
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-bg-deep);
  color: var(--fsd-text-secondary);
  font-family: var(--fsd-font-mono);
  font-size: 10px;
  font-weight: var(--fsd-font-medium);

  &::before {
    width: 7px;
    height: 7px;
    border-radius: var(--fsd-radius-full);
    background: currentColor;
    content: '';
  }
}

.legend-item.vehicles {
  color: var(--fsd-accent);
}

.legend-item.warn {
  border-color: color-mix(in srgb, var(--fsd-warning) 40%, transparent);
  color: var(--fsd-warning);
}

.legend-item.swap {
  color: var(--fsd-warning);
}

.vehicle-spec {
  margin: 10px 0 0;
  color: var(--fsd-text-tertiary);
  font-size: 11px;
  letter-spacing: 0;
}

.eta-pill {
  padding: 4px 8px;
  border: 1px solid color-mix(in srgb, var(--fsd-success) 30%, transparent);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-success-bg);
  color: var(--fsd-success);
  font-size: 11px;
  font-weight: 600;
  font-family: var(--fsd-font-mono);
  letter-spacing: -0.01em;
}

.eta-info {
  display: flex;
  align-items: center;
  gap: var(--fsd-space-2);
  margin-top: var(--fsd-space-2);
  padding: var(--fsd-space-2) 0;
  border-block: 1px solid var(--fsd-border-split);
}

.eta-label {
  font-size: 11px;
  font-weight: 600;
  color: var(--fsd-warning);
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.eta-time {
  font-size: 13px;
  font-weight: 600;
  color: var(--fsd-text-heading);
  font-family: var(--fsd-font-mono);
  letter-spacing: -0.01em;
}

.screen-link {
  margin-left: auto;
  font-size: 12px;
  font-weight: 600;
  color: var(--fsd-accent);
  text-decoration: none;
  transition: color var(--fsd-transition-fast);

  &:hover {
    color: var(--fsd-accent-strong);
  }
}

.summary-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  margin-top: var(--fsd-space-3);
  border-top: 1px solid var(--fsd-border-split);
  border-left: 1px solid var(--fsd-border-split);
}

.summary-cell {
  min-width: 0;
  padding: var(--fsd-space-3);
  border-right: 1px solid var(--fsd-border-split);
  border-bottom: 1px solid var(--fsd-border-split);
}

.summary-cell label {
  display: block;
  font-size: 10px;
  color: var(--fsd-text-tertiary);
  margin-bottom: 4px;
  letter-spacing: 0.06em;
  text-transform: uppercase;
  font-weight: 600;
}

.summary-cell strong {
  display: block;
  font-size: 14px;
  color: var(--fsd-text-primary);
  font-weight: 600;
  font-family: var(--fsd-font-display);
  letter-spacing: -0.015em;
}

.summary-cell span {
  display: block;
  margin-top: 2px;
  font-size: 11px;
  color: var(--fsd-text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.timeline {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 4px;
  margin-top: 14px;
  position: relative;

  &::before {
    content: '';
    position: absolute;
    top: 18px;
    left: 12%;
    right: 12%;
    height: 2px;
    background: var(--fsd-border);
    z-index: 0;
  }
}

.timeline-step {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 8px 4px;
  border-radius: var(--fsd-radius-sm);
  font-size: 10px;
  color: var(--fsd-text-tertiary);
  text-align: center;
  font-weight: 500;
  position: relative;
  z-index: 1;
  transition: color var(--fsd-transition-fast);
}

.timeline-step.active {
  color: var(--fsd-accent-strong);
  font-weight: var(--fsd-font-semibold);
}

.dot {
  width: 10px;
  height: 10px;
  border: 2px solid var(--fsd-border-active);
  border-radius: var(--fsd-radius-full);
  background: var(--fsd-bg-elevated);
  transition:
    background-color var(--fsd-transition-base),
    border-color var(--fsd-transition-base);
}

.timeline-step.active .dot {
  border-color: var(--fsd-accent);
  background: var(--fsd-accent);
}

.completed-cta {
  margin-top: var(--fsd-space-3);
  padding: var(--fsd-space-3);
  border-left: 3px solid var(--fsd-success);
  background: var(--fsd-success-bg);
}

.completed-cta p {
  margin: 0 0 12px;
  font-size: 13px;
  color: var(--fsd-text-secondary);
  line-height: 1.5;
}

.completed-cta.terminal-failure {
  border-left-color: var(--fsd-error);
  background: var(--fsd-error-bg);
}

.completed-cta.terminal-cancelled {
  border-left-color: var(--fsd-border-active);
  background: var(--fsd-bg-elevated);
}

.completed-cta .terminal-time {
  margin-top: -6px;
  font-family: var(--fsd-font-mono);
  font-size: 11px;
}

.cta-btn {
  width: 100%;
  min-height: 48px;
  border: 0;
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-action-primary);
  color: var(--fsd-text-on-action);
  font-size: var(--fsd-text-base);
  font-weight: var(--fsd-font-semibold);
  letter-spacing: -0.005em;
  cursor: pointer;
  transition: background-color var(--fsd-transition-base);

  &:hover {
    background: var(--fsd-action-primary-hover);
  }

  &:active {
    background: var(--fsd-action-primary-active);
  }
}
</style>
