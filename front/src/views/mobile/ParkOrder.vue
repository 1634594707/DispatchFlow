<template>
  <div class="mobile-order-page">
    <header class="mobile-header">
      <div class="header-row">
        <div class="brand-seal" aria-hidden="true">找</div>
        <div class="header-brand">
          <span class="header-eyebrow">园区无人车配送</span>
          <h1>叫车送货</h1>
        </div>
      </div>
      <div class="header-stats">
        <span v-if="orderableStationCount !== null">{{ orderableStationCount }} 个服务点</span>
        <span>{{ activeOrderCount }} 单配送中</span>
        <span
          class="service-open"
          :class="{ 'service-open--paused': Boolean(pauseReason) }"
          :title="serviceHoursHint"
        >{{ serviceOpenLabel }}</span>
      </div>
    </header>

    <main class="mobile-main">
      <p v-if="trackingNotice" class="tracking-notice" role="status">{{ trackingNotice }}</p>
      <section
        v-if="pendingSubmission || submissionHistory.length"
        class="submission-recovery"
        aria-label="待确认的提交"
      >
        <template v-if="pendingSubmission">
          <p>
            <strong>上次提交结果未确认</strong>
            （{{ formatSubmissionTime(pendingSubmission.savedAt) }}）。恢复时会复用原幂等键：
            服务端已建单则返回原订单，不会重复占用车辆。
          </p>
          <div class="submission-actions">
            <button
              type="button"
              class="primary"
              :disabled="restoringKey !== null"
              @click="restoreSubmission(pendingSubmission)"
            >
              {{ restoringKey ? '恢复中…' : '恢复提交' }}
            </button>
            <button type="button" :disabled="restoringKey !== null" @click="startNewSubmission">
              开始新单
            </button>
          </div>
        </template>
        <details v-if="submissionHistory.length" class="submission-history">
          <summary>历史未确认提交（{{ submissionHistory.length }}）</summary>
          <ul>
            <li v-for="entry in submissionHistory" :key="entry.key">
              <span>{{ formatSubmissionTime(entry.savedAt) }} · 键 {{ entry.key.slice(0, 8) }}…</span>
              <button
                type="button"
                :disabled="restoringKey !== null"
                @click="restoreSubmission(entry)"
              >
                恢复核对
              </button>
            </li>
          </ul>
        </details>
      </section>
      <QuickOrderPanel
        ref="quickOrderPanelRef"
        :stations="stations"
        :submitting="submitting"
        :park-locked="isSinglePark"
        :park-name="lockedParkName"
        :park-id="form.parkId"
        :pickup-endpoint="pickupEndpoint"
        :dropoff-endpoint="dropoffEndpoint"
        :rejection="rejection"
        :precheck="precheckResult"
        :precheck-loading="precheckLoading"
        :pause-reason="pauseReason"
        :priority="form.priority || 'P1'"
        :order-priority="form.orderPriority || 'NORMAL'"
        :weight="form.weight"
        :remark="form.remark || ''"
        :loading-parks="loadingParks"
        :loading-stations="loadingStations"
        :has-tracked-order="Boolean(trackedOrder)"
        :park-options="parkOptions"
        :map-center="orderMapCenter"
        :service-areas="orderServiceAreas"
        @update:park-id="handleParkIdUpdate"
        @update:pickup-endpoint="pickupEndpoint = $event"
        @update:dropoff-endpoint="dropoffEndpoint = $event"
        @update:weight="form.weight = $event"
        @update:remark="form.remark = $event"
        @quick-fill="quickFillDefaults"
        @submit-custom="submitOrder"
      />

      <OrderTrackingPanel
        v-if="trackedOrder"
        ref="trackingPanelRef"
        :order="trackedOrder"
        :active-orders="activeOrders"
        :vehicle="trackedVehicle"
        :geo-map-available="geoMapAvailable"
        :map-center="trackingMapCenter"
        :geo-markers="trackingGeoMarkers"
        :geo-polylines="trackingGeoPolylines"
        :geo-polygons="trackingGeoPolygons"
        :fit-view-points="trackingFitViewPoints"
        :layer-summary="trackingLayerSummary"
        :vehicle-spec="PILOT_VEHICLE_SPEC"
        :fence-flash="serviceFenceFlash"
        :route-anomaly-text="routeAnomalyText"
        :screen-link="trackingScreenLink"
        :remaining-label="remainingDeliveryLabel"
        :last-updated-label="trackingLastUpdatedLabel"
        :connection-stale="trackingConnectionStale"
        @select-order="selectTrackedOrder"
        @order-again="scrollToQuickOrder"
      />
    </main>

    <MobileTabBar :active-order-count="activeOrderCount" />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import axios from 'axios'
import { message } from 'ant-design-vue'
import { readRuntimeConfigValue } from '@/config/runtime'
import OrderTrackingPanel from '@/components/mobile/OrderTrackingPanel.vue'
import QuickOrderPanel from '@/components/mobile/QuickOrderPanel.vue'
import MobileTabBar from '@/components/mobile/MobileTabBar.vue'
import {
  createParkOrder,
  getParkGeofences,
  getParkLayout,
  getParkStations,
  getParkTrack,
  listParks,
  precheckParkOrder,
} from '@/api/park'
import {
  buildGeofencePolygons,
  buildGeoPolylines,
  buildRoadGeoPolylines,
  buildStationGeoMarkers,
  buildVehicleGeoMarkers,
  collectRouteFitPoints,
  countVehiclesWithUnknownPosition,
  findMobileOrderStation,
  filterMobileOrderStations,
  isGeoMapAvailable,
  isGeoDeliveryTrackRow,
  pilotMapCenter,
  serviceAreaShape,
  syncDefaultOrderStations,
  vehicleGeoPosition,
} from '@/maps'
import { formatDeliveryEta, formatDistance, polylineLengthMeters } from '@/maps/geoDistance'
import { buildGeoTrackingLink } from '@/constants/parkDelivery'
import { PILOT_VEHICLE_SPEC } from '@/constants/vehicleSpec'
import {
  describeOrderRejection,
  describePrecheckRejection,
  endpointPayload,
  isCompleteEndpoint,
  needsServiceAreaGuidance,
} from '@/constants/orderEndpoints'
import type { OrderRejection } from '@/constants/orderEndpoints'
import { routeAnomalyWarning } from '@/maps/routeValidation'
import { resolveMobileClientId } from '@/utils/mobileIdentity'
import type {
  ParkGeofence,
  ParkLayout,
  ParkOrderCreateRequest,
  ParkOrderEndpoint,
  ParkOrderPrecheckResult,
  ParkOrderSnapshot,
  ParkOrderTrackRow,
  ParkStation,
  ParkSummary,
  ParkVehicleSnapshot,
} from '@/types/park'

const loadingParks = ref(false)
const loadingStations = ref(false)
const parks = ref<ParkSummary[]>([])
const submitting = ref(false)
const stations = ref<ParkStation[]>([])
/**
 * 追踪页的数据面从"两条整园读"收成一条 `GET /admin/park/track`（§16.3）：
 * 原来是 `orders`+`vehicles` 两个整园接口，一次轮询实测搬 209 KB，其中 35 台车各带三条折线占大头，
 * 而用户要看的只有"我这一单 + 派给我这一单的这台车"。整园读法原样保留给大屏与工作台。
 */
const trackedOrder = ref<ParkOrderSnapshot | null>(null)
const trackedVehicle = ref<ParkVehicleSnapshot | null>(null)
const recentOrders = ref<ParkOrderTrackRow[]>([])
const activeOrderCount = ref(0)
const parkLayout = ref<ParkLayout | null>(null)
const parkGeofences = ref<ParkGeofence[]>([])
const trackedOrderId = ref<number | null>(null)
/** ORDER_NOT_FOUND / PARK_SCOPE_DENIED 这类"这一单已经问不到"的明确状态，需要常驻提示。 */
const trackingNotice = ref('')
const mobileApiKey = ref('')
const geoMapAvailable = isGeoMapAvailable()
const trackingPanelRef = ref<InstanceType<typeof OrderTrackingPanel> | null>(null)
const quickOrderPanelRef = ref<InstanceType<typeof QuickOrderPanel> | null>(null)
const route = useRoute()
const lastTrackingUpdatedAt = ref<Date | null>(null)
const trackingFailureCount = ref(0)
/** 拒单引导用的"围栏描边闪一次"开关（§4 T2-f）：只有样式，不改几何。 */
const serviceFenceFlash = ref(false)
let pollTimer: ReturnType<typeof setTimeout> | null = null
let fenceFlashTimer: ReturnType<typeof setTimeout> | null = null
let pollingStopped = false
/** 轮询单飞：同一时刻只有一个追踪请求，避免"页面初始化"和"下单后刷新"各起一条定时器链。 */
let pollInFlight = false
let pendingTrackingRefresh = false
/** 每次钉单/发起请求递增；迟到的旧响应按序号丢弃，防止 A 单结果覆盖刚切换的 B 单。 */
let trackedRequestSeq = 0

/**
 * 位置轮询基准间隔（§4 T2-e）。原值是散在表达式里的字面量 3000；改成 1500 ms 让追踪页的跳变
 * 更连贯（演示节奏，见路线图 §2 T0-c）。失败退避仍是 `base × 2^失败次数`，封顶 30 s 不动。
 * 代价：`/admin/park/*` 匿名路径不过限流 ⇒ 下单页静置时 QPS×2，演示时长内可接受，
 * 上生产常开要先看网关日志。
 */
const TRACKING_POLL_BASE_MS = 1500
/** 切换芯片最多显示 5 个，取 8 条候选留一点余量；这个数直接决定追踪读的精简行条数。 */
const RECENT_ORDER_LIMIT = 8
/** 描边高亮的持续时间：一个"闪一下"的量级，不做循环动画。 */
const FENCE_FLASH_MS = 900

function resolveDefaultMobileApiKey() {
  return (
    sessionStorage.getItem('fsd_mobile_api_key')?.trim() ||
    readRuntimeConfigValue('VITE_MOBILE_API_KEY') ||
    ''
  )
}

/** P1-01：结果未确认的下单请求本地留档，刷新后可按原幂等键恢复，而不是生成新键重下。 */
interface PendingSubmission {
  key: string
  payload: ParkOrderCreateRequest
  savedAt: string
}

const PENDING_SUBMISSION_KEY = 'fsd_mobile_pending_order_submission'
const SUBMISSION_HISTORY_KEY = 'fsd_mobile_order_submission_history'
const SUBMISSION_HISTORY_LIMIT = 5

function normalizeStoredSubmission(value: unknown): PendingSubmission | null {
  if (!value || typeof value !== 'object') return null
  const candidate = value as Partial<PendingSubmission>
  const payload = candidate.payload as ParkOrderCreateRequest | undefined
  if (typeof candidate.key !== 'string' || !payload?.idempotencyKey) return null
  return {
    key: candidate.key,
    payload,
    savedAt: typeof candidate.savedAt === 'string' ? candidate.savedAt : new Date().toISOString(),
  }
}

function loadPendingSubmission(): PendingSubmission | null {
  try {
    const raw = localStorage.getItem(PENDING_SUBMISSION_KEY)
    return raw ? normalizeStoredSubmission(JSON.parse(raw)) : null
  } catch {
    return null
  }
}

function loadSubmissionHistory(): PendingSubmission[] {
  try {
    const raw = localStorage.getItem(SUBMISSION_HISTORY_KEY)
    const parsed: unknown = raw ? JSON.parse(raw) : []
    if (!Array.isArray(parsed)) return []
    return parsed
      .map((item) => normalizeStoredSubmission(item))
      .filter((item): item is PendingSubmission => item !== null)
  } catch {
    return []
  }
}

const pendingSubmission = ref<PendingSubmission | null>(loadPendingSubmission())
const submissionHistory = ref<PendingSubmission[]>(loadSubmissionHistory())
const restoringKey = ref<string | null>(null)

function persistSubmissions() {
  try {
    if (pendingSubmission.value) {
      localStorage.setItem(PENDING_SUBMISSION_KEY, JSON.stringify(pendingSubmission.value))
    } else {
      localStorage.removeItem(PENDING_SUBMISSION_KEY)
    }
    if (submissionHistory.value.length > 0) {
      localStorage.setItem(SUBMISSION_HISTORY_KEY, JSON.stringify(submissionHistory.value))
    } else {
      localStorage.removeItem(SUBMISSION_HISTORY_KEY)
    }
  } catch {
    // 隐私模式/配额满时退化为仅本次会话可恢复，不能因此阻断下单。
  }
}

function archiveSubmission(entry: PendingSubmission) {
  if (submissionHistory.value.some((item) => item.key === entry.key)) return
  submissionHistory.value = [entry, ...submissionHistory.value].slice(0, SUBMISSION_HISTORY_LIMIT)
}

function savePendingSubmission(payload: ParkOrderCreateRequest) {
  // 上一笔未确认的提交不能被新提交覆盖：先转入历史，保证它仍可独立恢复核对。
  if (pendingSubmission.value && pendingSubmission.value.key !== payload.idempotencyKey) {
    archiveSubmission(pendingSubmission.value)
  }
  pendingSubmission.value = { key: payload.idempotencyKey, payload, savedAt: new Date().toISOString() }
  persistSubmissions()
}

function removeSubmissionRecord(key: string) {
  if (pendingSubmission.value?.key === key) pendingSubmission.value = null
  submissionHistory.value = submissionHistory.value.filter((item) => item.key !== key)
  persistSubmissions()
}

function formatSubmissionTime(iso: string) {
  const date = new Date(iso)
  return Number.isNaN(date.getTime())
    ? iso
    : date.toLocaleString('zh-CN', { hour12: false, month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' })
}

/** 结果未知 = 请求没有拿到任何 HTTP 响应（断网/超时）。服务端拒绝属于"结果已知"。 */
function isUnknownSubmissionError(error: unknown) {
  return axios.isAxiosError(error) && !error.response
}

async function restoreSubmission(entry: PendingSubmission) {
  if (restoringKey.value) return
  restoringKey.value = entry.key
  try {
    const response = await createParkOrder(entry.payload, mobileApiKey.value)
    removeSubmissionRecord(entry.key)
    rejection.value = null
    trackingNotice.value = ''
    pinTrackedOrder(response.data.orderId)
    message.success(
      response.data.replayed
        ? '已找回上次提交的原订单，不会重复占用车辆'
        : '上次提交已确认建单，已开始追踪原订单',
    )
    form.idempotencyKey = createIdempotencyKey()
    void refreshTrackingSnapshot()
    await nextTick()
    trackingPanelRef.value?.$el.scrollIntoView({ behavior: 'smooth', block: 'start' })
  } catch (err: unknown) {
    if (isUnknownSubmissionError(err)) {
      message.error('仍未连接到服务端，提交结果继续保持待确认')
      return
    }
    // 服务端明确拒绝：这笔提交不会建单，移出待确认列表并展示拒因。
    removeSubmissionRecord(entry.key)
    const described = describeOrderRejection(err)
    rejection.value = described
    message.warning(`上次提交已被服务端拒绝：${described.headline}`)
  } finally {
    restoringKey.value = null
  }
}

function startNewSubmission() {
  if (!pendingSubmission.value) return
  archiveSubmission(pendingSubmission.value)
  pendingSubmission.value = null
  persistSubmissions()
  form.idempotencyKey = createIdempotencyKey()
  message.info('已开始新单；上次提交保留在「历史未确认提交」中，可恢复核对结果')
}

const form = reactive<Omit<ParkOrderCreateRequest, 'pickupStationId' | 'dropoffStationId'>>({
  idempotencyKey: createIdempotencyKey(),
  parkId: undefined,
  externalOrderNo: '',
  routeId: undefined,
  priority: 'P1',
  orderPriority: 'NORMAL',
  weight: undefined,
  remark: '',
})

/** 端点：站点与地图坐标二选一，互斥由 OrderEndpointInput 在切换时清空来保证。 */
const pickupEndpoint = ref<ParkOrderEndpoint | null>(null)
const dropoffEndpoint = ref<ParkOrderEndpoint | null>(null)
const rejection = ref<OrderRejection | null>(null)
/** P1-03：只读地址预检结果；营业提示、下单按钮和提交复核共用这一份结论。 */
const precheckResult = ref<ParkOrderPrecheckResult | null>(null)
const precheckLoading = ref(false)
let precheckSeq = 0
let precheckTimer: ReturnType<typeof setTimeout> | null = null

const PRECHECK_REJECT_CODES = new Set([
  'ORDER_ENDPOINT_OUT_OF_SERVICE_AREA',
  'ORDER_ENDPOINT_SNAP_FAILED',
  'ORDER_ENDPOINT_UNREACHABLE',
  'ORDER_ROAD_GRAPH_EMPTY',
  'ORDER_ENDPOINT_MISSING',
])

const pauseReason = computed(() =>
  precheckResult.value?.dispatchPaused ? precheckResult.value.pauseReason || '园区已暂停新派单' : null,
)
const serviceOpenLabel = computed(() => (pauseReason.value ? '暂停派单' : '今日可下单'))
const serviceHoursHint = computed(() =>
  pauseReason.value ? pauseReason.value : precheckResult.value?.serviceHours || '以园区已发布时段为准',
)

/** 幂等键：每个下单意图一个，仅在下单成功后换新键。 */
function createIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return 'mob-' + Date.now() + '-' + Math.random().toString(36).slice(2, 10)
}

/** P2-01：下单归属（浏览器持久 UUID），与「我的订单」共用同一个解析器。 */
const mobileClientId = ref(resolveMobileClientId())

const parkOptions = computed(() =>
  parks.value.map((park) => ({
    value: park.parkId,
    label: park.parkName,
  })),
)

const isSinglePark = computed(() => parks.value.length <= 1)

const lockedParkName = computed(() => {
  const park = parks.value.find((item) => item.parkId === form.parkId)
  return park?.parkName || '园区 L1 试点'
})

const orderableStations = computed(() => filterMobileOrderStations(stations.value))

/** 点选地图的初始视野：园区中心，缺省回落到试点常量。 */
const orderMapCenter = computed<[number, number]>(() => {
  const layout = parkLayout.value
  if (layout?.centerLng != null && layout?.centerLat != null) {
    return [Number(layout.centerLng), Number(layout.centerLat)]
  }
  return pilotMapCenter()
})

// 站点数只在真拿到数据后显示：写死的 8 是设施形态 v2 之前的口径（那时确实有 8 个可下单 PARK 站），
// 现在生产可下单的是 1 座总仓库，列表没回来前宁可什么都不显示，也不报一个假数。
const orderableStationCount = computed<number | null>(() =>
  orderableStations.value.length > 0 ? orderableStations.value.length : null,
)

const visibleRecentOrders = computed(() => recentOrders.value.filter(isGeoDeliveryTrackRow))

/**
 * 切换芯片用的候选。⚠ 它是被 `recentLimit` 截过的列表，**不能**拿来当"配送中数量"——
 * 那个数走服务端的 `activeOrderCount`（模板里那两处已改），否则单多时页头会少报。
 */
const activeOrders = computed(() =>
  visibleRecentOrders.value.filter((row) => !['COMPLETED', 'FAILED'].includes(row.runtimeStage)),
)

const trackingMapCenter = computed((): [number, number] => {
  const vehiclePosition = trackedVehicle.value ? vehicleGeoPosition(trackedVehicle.value) : null
  if (vehiclePosition) return vehiclePosition
  if (trackedOrder.value) {
    const pickup = trackedOrder.value.pickupStation
    if (pickup.coordLng != null && pickup.coordLat != null) {
      return [Number(pickup.coordLng), Number(pickup.coordLat)]
    }
  }
  if (parkLayout.value?.centerLng != null && parkLayout.value?.centerLat != null) {
    return [Number(parkLayout.value.centerLng), Number(parkLayout.value.centerLat)]
  }
  return pilotMapCenter()
})

/**
 * 追踪地图图层 = **乘客视角**：本单取送点 + 派给这一单的那台车 + 路线，别的都不画。
 *
 * <p>为什么不画整支车队、也不画 35 个换电柜/6 根充电桩（对齐美团/顺风车的读法）：这一页给用户看的是
 * "我的车到哪了"。车队规模与补能网络是**运营侧**的叙事，它们在大屏（`/vehicle-tracking?mode=geo`）
 * 与 PC 工作台上完整保留；手机端同屏 57 个 marker 里 35 个是基础设施，把唯一有用的那个点埋掉了。
 *
 * <p>⚠ 坐标只消费接口现成返回值（`vehicleGeoPosition`：没有真经纬度就返回 null）。SIM 行是像素坐标、
 * 真车行是 GCJ-02，这是逐行契约（§7.5），前端不许换算、不许兜底；拿不到坐标的车不画点，
 * 但必须计入 `trackingLayerSummary.positionUnknown`，不能安静消失。
 */
const trackedVehicleList = computed(() => (trackedVehicle.value ? [trackedVehicle.value] : []))

const trackingVehicleMarkers = computed(() =>
  buildVehicleGeoMarkers(trackedVehicleList.value, {
    selectedId: trackedVehicle.value?.vehicleId ?? null,
  }),
)

const trackingGeoMarkers = computed(() => {
  const markers = trackedOrder.value
    ? buildStationGeoMarkers([
        {
          id: 'pickup',
          station: trackedOrder.value.pickupStation,
          label: `取 ${trackedOrder.value.pickupStation.stationCode}`,
        },
        {
          id: 'dropoff',
          station: trackedOrder.value.dropoffStation,
          label: `送 ${trackedOrder.value.dropoffStation.stationCode}`,
        },
      ])
    : []
  markers.push(...trackingVehicleMarkers.value)
  return markers
})

/**
 * 图层小结用于地图下方的读数和 e2e 业务标记数量校验。
 * swap/charging/facilityPoints 在移动端恒为 0 —— 这三个字段留着不是装饰，是把"设施没回到这张图上"
 * 变成可断言的判据（v14 钉的就是它等于 0）。
 */
const trackingLayerSummary = computed(() => ({
  vehicles: trackingVehicleMarkers.value.length,
  positionUnknown: countVehiclesWithUnknownPosition(trackedVehicleList.value),
  swap: 0,
  charging: 0,
  facilityPoints: 0,
}))

const trackingGeoPolylines = computed(() => [
  ...buildRoadGeoPolylines(parkLayout.value?.roadGeoSegments),
  ...buildGeoPolylines(trackedVehicleList.value),
])

/**
 * 路线异常提示的范围从"整园车队"收到"派给我这一单的这台车"（§16.3 的连带变化）：
 * 乘客视角下"另外 3 辆车路线异常"不是他需要的信息，而整园车队读法已经不在这一页了。
 * 大屏/工作台保留整园口径。
 */
const routeAnomalyText = computed(() => routeAnomalyWarning(trackedVehicleList.value))

const trackingGeoPolygons = computed(() =>
  buildGeofencePolygons(
    parkGeofences.value.filter((fence) => fence.dispatchable === true || fence.fenceType === 'RESTRICTED'),
    { flashOutline: serviceFenceFlash.value },
  ),
)

const orderServiceAreas = computed(() =>
  // 判据是围栏的 `dispatchable`，与后端拒单用的同一个字段 —— 不在这层再加"按前缀筛"之类的口径，
  // 否则会出现"地图上亮着、点下去被后端拒"，而那种不一致用户只会算到界面头上。
  serviceAreaShape(parkGeofences.value),
)

const trackingFitViewPoints = computed((): [number, number][] => {
  if (!trackedVehicle.value) return []
  const points = collectRouteFitPoints([trackedVehicle.value], {
    focusVehicleId: trackedVehicle.value.vehicleId,
  })
  if (points.length >= 2) return points
  if (trackedOrder.value) {
    const pickup = trackedOrder.value.pickupStation
    const dropoff = trackedOrder.value.dropoffStation
    if (pickup.coordLng != null && dropoff.coordLng != null) {
      return [
        [Number(pickup.coordLng), Number(pickup.coordLat)],
        [Number(dropoff.coordLng), Number(dropoff.coordLat)],
      ]
    }
  }
  return points
})

const trackingScreenLink = computed(() =>
  buildGeoTrackingLink(trackedOrder.value?.orderId, trackedOrder.value?.vehicleId),
)

const trackingLastUpdatedLabel = computed(() => {
  if (!lastTrackingUpdatedAt.value) return null
  return lastTrackingUpdatedAt.value.toLocaleTimeString('zh-CN', {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
  })
})

const trackingConnectionStale = computed(() => trackingFailureCount.value >= 3)

const remainingDeliveryLabel = computed(() => {
  const vehicle = trackedVehicle.value
  if (!vehicle || trackedOrder.value?.runtimeStage === 'COMPLETED') return null

  const planned = vehicle.plannedRouteGeo
  if (planned && planned.length >= 2) {
    const path = planned.map(
      (point) =>
        [Number(point.longitude ?? point.x), Number(point.latitude ?? point.y)] as [number, number],
    )
    const meters = polylineLengthMeters(path)
    if (meters > 0) return `剩余 ${formatDistance(meters)} · ${formatDeliveryEta(meters)}`
  }

  const order = trackedOrder.value
  if (order?.pickupStation.coordLng != null && order.dropoffStation.coordLng != null) {
    const path: [number, number][] = [
      [Number(order.pickupStation.coordLng), Number(order.pickupStation.coordLat)],
      [Number(order.dropoffStation.coordLng), Number(order.dropoffStation.coordLat)],
    ]
    const meters = polylineLengthMeters(path)
    return `全程约 ${formatDistance(meters)} · ${formatDeliveryEta(meters)}`
  }

  return null
})

const lastToastStage = ref<string | null>(null)

watch(
  () => trackedOrder.value?.runtimeStage,
  (stage, previous) => {
    if (!stage || stage === lastToastStage.value) return
    if (stage === 'COMPLETED' && previous !== 'COMPLETED') {
      message.success({ content: '货物已送达，无人车返回待命区', duration: 5 })
    }
    if (stage === 'HEADING_TO_DROPOFF' && previous === 'LOADING') {
      message.info('已取货，正在沿道路配送至送货点')
    }
    lastToastStage.value = stage
  },
)

// 取送点或园区变化时防抖预检，让用户提交前就能看到实际交接点与拒因
watch(
  [() => form.parkId, pickupEndpoint, dropoffEndpoint],
  () => {
    if (precheckTimer) clearTimeout(precheckTimer)
    precheckTimer = setTimeout(() => {
      precheckTimer = null
      void runPrecheck()
    }, 350)
  },
  { deep: true },
)

function stationIdOf(endpoint: ParkOrderEndpoint | null): number | undefined {
  return endpoint?.kind === 'station' ? endpoint.stationId : undefined
}

/**
 * 回填默认可下单站点。已经点了坐标的那一端不能被站点覆盖 —— 用户选的是"送到我这个位置"，
 * 静默换成服务点就是路线图 §7 明令禁止的那种兜底。
 *
 * ⚠ **两端各自独立回填**：设施形态 v2 之后货的起点只有总仓库一座，**库里已经没有"送货服务点"了**
 * （终点一律是用户选的坐标）。原来这里是"两端都算出来才回填"，于是总仓库也一起不填 ——
 * 页面表现为"取货点空着、推荐线路点了没反应"。
 */
function applyDefaultStations() {
  const synced = syncDefaultOrderStations(stations.value, {
    pickupStationId: stationIdOf(pickupEndpoint.value),
    dropoffStationId: stationIdOf(dropoffEndpoint.value),
  })
  if (synced.pickupStationId && (pickupEndpoint.value == null || pickupEndpoint.value.kind === 'station')) {
    pickupEndpoint.value = { kind: 'station', stationId: synced.pickupStationId }
  }
  if (synced.dropoffStationId && (dropoffEndpoint.value == null || dropoffEndpoint.value.kind === 'station')) {
    dropoffEndpoint.value = { kind: 'station', stationId: synced.dropoffStationId }
  }
}

/**
 * P2-01：从「我的订单」复用旧单取送点。优先复用真实坐标；坐标缺省时退回站点 ID，
 * 由提交前的 `ensureValidOrderStations` 再校验一次可下单性。
 */
async function applyReuseEndpoints() {
  const query = route.query
  const reuseParkId = Number(query.reuseParkId)
  if (reuseParkId > 0 && form.parkId !== reuseParkId) {
    // 旧单可能属于另一个园区：先切园区并重取站点/布局，再回填取送点。
    await handleParkIdUpdate(reuseParkId)
  }
  const pickupLng = Number(query.reusePickupLng)
  const pickupLat = Number(query.reusePickupLat)
  const dropoffLng = Number(query.reuseDropoffLng)
  const dropoffLat = Number(query.reuseDropoffLat)
  if ([pickupLng, pickupLat, dropoffLng, dropoffLat].every(Number.isFinite)) {
    pickupEndpoint.value = { kind: 'coord', lng: pickupLng, lat: pickupLat }
    dropoffEndpoint.value = { kind: 'coord', lng: dropoffLng, lat: dropoffLat }
    return
  }
  const pickupStationId = Number(query.reusePickupStationId)
  const dropoffStationId = Number(query.reuseDropoffStationId)
  if (pickupStationId > 0) {
    pickupEndpoint.value = { kind: 'station', stationId: pickupStationId }
  }
  if (dropoffStationId > 0) {
    dropoffEndpoint.value = { kind: 'station', stationId: dropoffStationId }
  }
}

/**
 * 一键填回默认取货点。⚠ 不再宣称"送货点也填好了"—— 设施 v2 之后没有可下单的送货服务点，
 * 送货端必须由用户在地图上点（或手输坐标），所以没填上时要**明说还缺什么**。
 */
function quickFillDefaults() {
  if (!stations.value.length) {
    message.warning('站点尚未加载，请稍后重试')
    return
  }
  pickupEndpoint.value = null
  dropoffEndpoint.value = null
  applyDefaultStations()
  if (dropoffEndpoint.value == null) {
    message.info('取货点已设为发货仓库，请在地图上点一个送货位置')
  } else {
    message.success('已填入默认取货点与送货点，可直接提交')
  }
  scrollToQuickOrder()
}

/** 站点端要仍然在可下单列表里；坐标端由后端判据负责，前端不重复判。 */
function ensureValidOrderStations(): boolean {
  const orderable = orderableStations.value
  for (const endpoint of [pickupEndpoint.value, dropoffEndpoint.value]) {
    if (endpoint?.kind !== 'station') continue
    if (!findMobileOrderStation(stations.value, { stationId: endpoint.stationId }, orderable)) {
      message.warning('服务点列表已更新，请重新选择取送货点后再下单')
      return false
    }
  }
  return true
}

async function fetchParks() {
  loadingParks.value = true
  try {
    const response = await listParks()
    parks.value = response.data || []
    if (!form.parkId) {
      const defaultPark = parks.value.find((park) => park.defaultPark) || parks.value[0]
      if (defaultPark) form.parkId = defaultPark.parkId
    }
  } finally {
    loadingParks.value = false
  }
}

async function fetchStations() {
  if (!form.parkId) {
    stations.value = []
    return
  }
  loadingStations.value = true
  try {
    const response = await getParkStations(form.parkId)
    stations.value = response.data || []
    applyDefaultStations()
  } finally {
    loadingStations.value = false
  }
}

async function fetchLayout() {
  if (!form.parkId) return
  const response = await getParkLayout(form.parkId)
  parkLayout.value = response.data
}

async function fetchGeofences() {
  if (!form.parkId) {
    parkGeofences.value = []
    return
  }
  const response = await getParkGeofences(form.parkId)
  parkGeofences.value = response.data || []
}

async function handleParkIdUpdate(parkId: number) {
  if (form.parkId === parkId) return
  form.parkId = parkId
  pickupEndpoint.value = null
  dropoffEndpoint.value = null
  rejection.value = null
  form.routeId = undefined
  await Promise.all([fetchStations(), fetchLayout(), fetchGeofences()])
}

/** 业务错误码：HTTP 4xx 已被 request 拦截器转成 ApiError；原始 AxiosError 则读 response.data.code。 */
function errorCodeOf(error: unknown): string | null {
  if (!error || typeof error !== 'object') return null
  const candidate = error as { code?: string; response?: { data?: { code?: string } } }
  if (candidate.code && !candidate.code.startsWith('ERR_')) return candidate.code
  return candidate.response?.data?.code ?? null
}

/** 钉住要追踪的单：递增序号让在途的旧响应失效（A→B 快速切换时 A 的结果不能覆盖 B）。 */
function pinTrackedOrder(orderId: number | null) {
  trackedOrderId.value = orderId
  trackedRequestSeq += 1
}

function selectTrackedOrder(orderId: number) {
  if (trackedOrderId.value === orderId) return
  trackingNotice.value = ''
  trackingFailureCount.value = 0
  pinTrackedOrder(orderId)
  void refreshTrackingSnapshot()
}

/**
 * 一次追踪读：order + vehicle + 最近几单（§16.3）。
 *
 * <p>网络失败时**保留**原单号与最后更新时间：断线只意味着这一拍没读到，恢复后继续问原单；
 * 只有服务端明确回答 ORDER_NOT_FOUND / PARK_SCOPE_DENIED 才放开钉子并提示用户重新选择。
 * 返回 false 表示这次响应已过期（用户已切换订单），调用方不得更新"最后更新时间"。
 */
async function fetchTrack(requestSeq: number, requestedOrderId: number | null): Promise<boolean> {
  const response = await getParkTrack({
    silent: true,
    parkId: form.parkId,
    orderId: requestedOrderId,
    recentLimit: RECENT_ORDER_LIMIT,
  })
  if (requestSeq !== trackedRequestSeq || trackedOrderId.value !== requestedOrderId) {
    return false
  }
  const data = response.data
  trackedOrder.value = data?.order ?? null
  trackedVehicle.value = data?.vehicle ?? null
  recentOrders.value = data?.recentOrders ?? []
  activeOrderCount.value = data?.activeCount ?? 0
  if (data?.order) {
    trackedOrderId.value = data.order.orderId
    trackingNotice.value = ''
  }
  return true
}

function scheduleTrackingRefresh() {
  if (pollingStopped) return
  const delay = Math.min(TRACKING_POLL_BASE_MS * 2 ** trackingFailureCount.value, 30000)
  if (pollTimer) clearTimeout(pollTimer)
  pollTimer = setTimeout(() => {
    pollTimer = null
    void refreshTrackingSnapshot()
  }, delay)
}

async function refreshTrackingSnapshot() {
  if (pollingStopped) return
  // 已有请求在飞：记一个"尽快补一拍"，不另起定时器。
  if (pollInFlight) {
    pendingTrackingRefresh = true
    return
  }
  pollInFlight = true
  if (pollTimer) {
    clearTimeout(pollTimer)
    pollTimer = null
  }
  const requestedOrderId = trackedOrderId.value
  const requestSeq = ++trackedRequestSeq
  try {
    const applied = await fetchTrack(requestSeq, requestedOrderId)
    if (applied) {
      trackingFailureCount.value = 0
      lastTrackingUpdatedAt.value = new Date()
    }
  } catch (error) {
    // 用户已经切换订单：这次失败属于上一单，不计数也不改提示。
    if (requestSeq !== trackedRequestSeq || trackedOrderId.value !== requestedOrderId) return
    trackingFailureCount.value += 1
    const code = errorCodeOf(error)
    if (code === 'ORDER_NOT_FOUND' || code === 'PARK_SCOPE_DENIED') {
      // 这一单确实问不到了：明确告诉用户重新选择，并放开钉子避免整页永久停在错误态。
      pinTrackedOrder(null)
      trackedOrder.value = null
      trackedVehicle.value = null
      trackingNotice.value = code === 'ORDER_NOT_FOUND'
        ? '原订单不存在或已被删除，请重新选择要追踪的订单'
        : '原订单不属于当前园区，请重新选择要追踪的订单'
    } else if (requestedOrderId != null && trackedOrderId.value !== requestedOrderId) {
      // 旧单的失败同样不能覆盖刚切换的订单提示。
      trackingNotice.value = ''
    }
  } finally {
    pollInFlight = false
    if (pendingTrackingRefresh) {
      pendingTrackingRefresh = false
      void refreshTrackingSnapshot()
    } else {
      scheduleTrackingRefresh()
    }
  }
}

function validateForm() {
  rejection.value = null
  if (!isCompleteEndpoint(pickupEndpoint.value)) {
    message.error('请选一个取货位置：挑服务点，或在地图上点一个坐标')
    return false
  }
  if (!isCompleteEndpoint(dropoffEndpoint.value)) {
    message.error('请选一个送货位置：挑服务点，或在地图上点一个坐标')
    return false
  }
  if (
    pickupEndpoint.value?.kind === 'station' &&
    dropoffEndpoint.value?.kind === 'station' &&
    pickupEndpoint.value.stationId === dropoffEndpoint.value.stationId
  ) {
    message.error('取货点和送货点不能相同')
    return false
  }
  return true
}

function buildPrecheckCommand() {
  if (!form.parkId || !isCompleteEndpoint(pickupEndpoint.value) || !isCompleteEndpoint(dropoffEndpoint.value)) {
    return null
  }
  return {
    parkId: form.parkId,
    ...endpointPayload('pickup', pickupEndpoint.value),
    ...endpointPayload('dropoff', dropoffEndpoint.value),
  }
}

/**
 * 地址预检：与正式下单共用后端判据（只读），返回实际交接点、吸附距离、服务时段和暂停状态。
 * 拒因以 HTTP 200 + accepted=false 返回，与 HTTP 400 提交拒单共用同一套文案与引导。
 */
async function runPrecheck(): Promise<ParkOrderPrecheckResult | null> {
  const command = buildPrecheckCommand()
  const seq = ++precheckSeq
  if (!command) {
    precheckResult.value = null
    precheckLoading.value = false
    return null
  }
  precheckLoading.value = true
  try {
    const response = await precheckParkOrder(command, mobileApiKey.value)
    if (seq !== precheckSeq) return null
    const result = response.data
    // 旧版/桩接口可能不返回 accepted，此时按"未走预检"处理，不阻断下单
    if (typeof result?.accepted !== 'boolean') {
      precheckResult.value = null
      return null
    }
    precheckResult.value = result
    if (!result.accepted) {
      rejection.value = describePrecheckRejection(result.reasonCode, result.reasonMessage)
      if (needsServiceAreaGuidance(result.reasonCode)) flashServiceFence()
    } else if (rejection.value && PRECHECK_REJECT_CODES.has(rejection.value.code)) {
      rejection.value = null
    }
    return result
  } catch {
    // 预检接口不可用时退化为提交时由后端复核，不阻断既有下单流程
    if (seq === precheckSeq) precheckResult.value = null
    return null
  } finally {
    if (seq === precheckSeq) precheckLoading.value = false
  }
}

function buildOrderPayload(precheck?: ParkOrderPrecheckResult | null): ParkOrderCreateRequest {
  return {
    idempotencyKey: form.idempotencyKey,
    clientId: mobileClientId.value,
    parkId: form.parkId,
    externalOrderNo: form.externalOrderNo?.trim() || undefined,
    ...endpointPayload('pickup', pickupEndpoint.value),
    ...endpointPayload('dropoff', dropoffEndpoint.value),
    routeId: form.routeId,
    priority: form.priority || 'P1',
    orderPriority: form.orderPriority || 'NORMAL',
    weight: form.weight,
    remark: form.remark?.trim() || undefined,
    ...(precheck?.accepted
      ? {
          precheckPickupDoor: precheck.pickupDoor ?? undefined,
          precheckDropoffDoor: precheck.dropoffDoor ?? undefined,
          precheckMapVersion: precheck.mapVersion ?? undefined,
        }
      : {}),
  }
}

async function submitOrder() {
  // 防重复提交（路线图 3.2/8.2）：处理中直接忽略后续触发
  if (submitting.value) return
  if (!validateForm()) return
  if (!ensureValidOrderStations()) return
  if (pauseReason.value) {
    rejection.value = { code: 'DISPATCH_PAUSED', headline: '当前园区已暂停派单', detail: pauseReason.value }
    return
  }
  submitting.value = true
  // 提交前取最新预检结果：把实际交接点与地图版本带回服务端复核，避免预检后门点/地图漂移
  const freshPrecheck = await runPrecheck()
  if (freshPrecheck && !freshPrecheck.accepted) {
    submitting.value = false
    return
  }
  const payload = buildOrderPayload(freshPrecheck)
  // 发请求前先留档：浏览器/网络在响应前中断时，刷新后还能按原键恢复这次提交。
  savePendingSubmission(payload)
  try {
    const response = await createParkOrder(payload, mobileApiKey.value)
    removeSubmissionRecord(payload.idempotencyKey)
    rejection.value = null
    trackingNotice.value = ''
    pinTrackedOrder(response.data.orderId)
    if (response.data.replayed) {
      message.success('检测到重复提交：已为您返回原订单，不会重复占用车辆')
    } else {
      message.success('订单已创建，手机端将自动开始追踪配送')
    }
    form.idempotencyKey = createIdempotencyKey()
    form.externalOrderNo = ''
    form.remark = ''
    void refreshTrackingSnapshot()
    await nextTick()
    trackingPanelRef.value?.$el.scrollIntoView({ behavior: 'smooth', block: 'start' })
  } catch (err: unknown) {
    if (isUnknownSubmissionError(err)) {
      // 响应没回来：键与请求体留在本地，刷新后由"恢复提交"用原键确认结果。
      message.warning('网络中断，提交结果未确认；刷新页面后可恢复这次提交')
    } else {
      // 服务端已明确答复（成功或拒绝），这笔提交不再需要待确认记录。
      removeSubmissionRecord(payload.idempotencyKey)
    }
    // 拒单原因常驻显示（toast 会飘走）：范围外/吸附不到/连不通是三件不同的事，必须让用户看见是哪件。
    const described = describeOrderRejection(err)
    if (described.detail.includes('X-Mobile-Api-Key')) {
      rejection.value = { ...described, detail: `${described.detail}（请配置 VITE_MOBILE_API_KEY）` }
    } else {
      rejection.value = described
    }
    // "点错了"这两类才引导：告诉用户下一步是重选一个点，并把围栏描边提亮一次（仅样式）。
    if (needsServiceAreaGuidance(described.code)) flashServiceFence()
    // 交接点/地图版本在预检后漂移：重新预检以刷新确认信息，由用户再次确认后提交。
    if (described.code === 'ORDER_ENDPOINT_CHANGED_RECONFIRM') void runPrecheck()
  } finally {
    submitting.value = false
  }
}

/**
 * 服务范围描边闪一次（§4 T2-f）：只闪受理围栏，样式来自 `buildGeofencePolygons` 的 `flashOutline`。
 * 一次性 —— 定时器到点就落回常态，不做循环动画，免得变成常驻噪声。
 */
function flashServiceFence() {
  serviceFenceFlash.value = true
  if (fenceFlashTimer) clearTimeout(fenceFlashTimer)
  fenceFlashTimer = setTimeout(() => {
    serviceFenceFlash.value = false
    fenceFlashTimer = null
  }, FENCE_FLASH_MS)
}

function scrollToQuickOrder() {
  quickOrderPanelRef.value?.$el.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

onMounted(async () => {
  mobileApiKey.value = resolveDefaultMobileApiKey()
  // 从订单页跳转时先确定目标单，首个追踪请求就带着它（否则首拍会先追服务端默认那一单）。
  const queryOrderId = Number(route.query.orderId)
  const hasQueryOrder = Number.isFinite(queryOrderId) && queryOrderId > 0
  const queryParkId = Number(route.query.parkId)
  const hasQueryPark = Number.isFinite(queryParkId) && queryParkId > 0
  if (hasQueryOrder) pinTrackedOrder(queryOrderId)
  await fetchParks()
  // 从「我的订单」打开历史单时，首次追踪请求就带上订单所属园区
  if (hasQueryPark) form.parkId = queryParkId
  await Promise.all([fetchStations(), fetchLayout(), fetchGeofences()])
  await applyReuseEndpoints()
  void runPrecheck()
  await refreshTrackingSnapshot()
  if (hasQueryOrder) {
    void nextTick(() =>
      trackingPanelRef.value?.$el.scrollIntoView({ behavior: 'smooth', block: 'start' }),
    )
  }
})

onUnmounted(() => {
  pollingStopped = true
  if (pollTimer) clearTimeout(pollTimer)
  if (fenceFlashTimer) clearTimeout(fenceFlashTimer)
  if (precheckTimer) clearTimeout(precheckTimer)
})
</script>

<style scoped lang="less">
/* Light mobile surface overrides. They retain the shared operational semantics. */
.mobile-order-page {
  --fsd-bg-deep: #f5f7f8;
  --fsd-bg-base: #ffffff;
  --fsd-bg-elevated: #ffffff;
  --fsd-bg-hover: #edf2f3;
  --fsd-bg-active: rgba(86, 185, 200, 0.16);
  --fsd-bg-spotlight: #ffffff;

  --fsd-text-primary: #1a1a1a;
  --fsd-text-secondary: #666666;
  --fsd-text-tertiary: #999999;
  --fsd-text-heading: #1a1a1a;
  --fsd-text-muted: #cccccc;

  --fsd-border: #dbe1e5;
  --fsd-border-active: #8baeb4;
  --fsd-border-split: #e7ecef;
  --fsd-border-strong: #b9c6cb;

  --fsd-accent: #438f9b;
  --fsd-accent-strong: #326f78;
  --fsd-accent-muted: #438f9b;
  --fsd-accent-deep: #285c64;
  --fsd-accent-selected: rgba(86, 185, 200, 0.16);
  --fsd-accent-bg: var(--fsd-accent-selected);
  --fsd-accent-border: rgba(67, 143, 155, 0.45);
  --fsd-accent-subtle: rgba(86, 185, 200, 0.08);
  --fsd-action-primary: #7fd1dd;
  --fsd-action-primary-hover: #91d9e2;
  --fsd-action-primary-active: #68c4d1;
  --fsd-text-on-action: #071014;

  --fsd-success: #4a9a75;
  --fsd-success-bg: rgba(74, 154, 117, 0.1);
  --fsd-success-border: rgba(74, 154, 117, 0.3);
  --fsd-warning: #c29440;
  --fsd-error: #c45868;
  --fsd-info: #5f6c76;

  --fsd-shadow-card: none;
  --fsd-shadow-elevated: none;
  --fsd-shadow-soft: none;

  /* 关键修复：使用固定 height 而非 min-height，让 overflow-y:auto 生效。
     原因：global.less 中 html/body/#app 均为 height:100% + overflow:hidden，
     若用 min-height:100vh，元素会被内容撑高并超出 #app，超出部分被裁剪，
     导致不能滚动。改为固定高度后，元素成为真正的滚动容器。 */
  height: 100vh;
  height: 100dvh;
  overflow-y: auto;
  overflow-x: hidden;
  -webkit-overflow-scrolling: touch;
  overscroll-behavior: contain;
  touch-action: pan-y;
  background: var(--fsd-bg-deep);
  color: var(--fsd-text-primary);
  font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', 'Helvetica Neue', sans-serif;
}

.mobile-header {
  position: sticky;
  top: 0;
  z-index: var(--fsd-z-header);
  padding: calc(var(--fsd-space-3) + env(safe-area-inset-top, 0px)) var(--fsd-space-4)
    var(--fsd-space-3);
  border-bottom: 1px solid var(--fsd-border);
  background: var(--fsd-bg-base);
}

.header-row {
  display: flex;
  align-items: center;
  gap: 12px;
}

.brand-seal {
  display: grid;
  place-items: center;
  width: 42px;
  height: 42px;
  flex: 0 0 auto;
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-bg-hover);
  color: var(--fsd-text-primary);
  font-size: 20px;
  font-weight: var(--fsd-font-semibold);
}

.header-back {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  margin-bottom: 12px;
  padding: 4px 0;
  color: var(--fsd-text-secondary);
  font-size: 12px;
  font-weight: 500;
  text-decoration: none;
  transition: color var(--fsd-transition-fast);

  &:hover {
    color: var(--fsd-accent-strong);
  }
}

.header-brand h1 {
  margin: 3px 0 0;
  color: var(--fsd-text-primary);
  font-family: var(--fsd-font-sans);
  font-size: var(--fsd-text-xl);
  font-weight: var(--fsd-font-semibold);
  letter-spacing: var(--fsd-tracking-tight);
  line-height: var(--fsd-leading-tight);
}

.header-eyebrow {
  display: inline-flex;
  align-items: center;
  gap: var(--fsd-space-1);
  color: var(--fsd-text-secondary);
  font-size: 10px;
  letter-spacing: 0;
  font-weight: var(--fsd-font-medium);

  &::before {
    display: none;
  }
}

.header-stats {
  display: flex;
  flex-wrap: wrap;
  gap: var(--fsd-space-2);
  margin-top: var(--fsd-space-3);
}

.header-stats span {
  padding: 4px 8px;
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-neutral-bg);
  color: var(--fsd-text-secondary);
  font-size: 11px;
  font-weight: var(--fsd-font-medium);
  font-feature-settings: 'tnum';
  font-family: var(--fsd-font-mono);
}

.header-stats .service-open {
  border-color: var(--fsd-success-border);
  background: var(--fsd-success-bg);
  color: var(--fsd-success);

  &--paused {
    border-color: var(--fsd-warning-border, var(--fsd-warning));
    background: var(--fsd-warning-bg, transparent);
    color: var(--fsd-warning);
  }
}

.mobile-main {
  display: flex;
  flex-direction: column;
  gap: 28px;
  width: min(100%, var(--fsd-mobile-max-width));
  margin: 0 auto;
  padding: var(--fsd-space-4) var(--fsd-space-4) calc(96px + env(safe-area-inset-bottom, 0px));
}

.tracking-notice {
  margin: 0;
  padding: var(--fsd-space-2) var(--fsd-space-3);
  border: 1px solid var(--fsd-warning);
  border-radius: var(--fsd-radius-sm);
  color: var(--fsd-warning);
  background: var(--fsd-warning-bg);
  font-size: var(--fsd-text-sm);
}

.submission-recovery {
  display: grid;
  gap: var(--fsd-space-2);
  padding: var(--fsd-space-3);
  border: 1px solid var(--fsd-warning);
  border-radius: var(--fsd-radius-md);
  background: var(--fsd-warning-bg);
  font-size: var(--fsd-text-sm);

  p {
    margin: 0;
    color: var(--fsd-text-secondary);
    line-height: 1.5;
  }

  .submission-actions {
    display: flex;
    gap: var(--fsd-space-2);
  }

  button {
    min-height: var(--fsd-touch-target-min);
    padding: 6px 12px;
    border: 1px solid var(--fsd-border);
    border-radius: var(--fsd-radius-sm);
    background: var(--fsd-bg-base);
    color: var(--fsd-text-primary);
    cursor: pointer;
  }

  button.primary {
    border-color: transparent;
    background: var(--fsd-action-primary);
    color: var(--fsd-text-on-action);
    font-weight: var(--fsd-font-semibold);
  }

  button:disabled {
    opacity: 0.6;
    cursor: wait;
  }

  .submission-history {
    summary {
      cursor: pointer;
      color: var(--fsd-text-secondary);
    }

    ul {
      display: grid;
      gap: var(--fsd-space-1);
      margin: var(--fsd-space-2) 0 0;
      padding: 0;
      list-style: none;
    }

    li {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--fsd-space-2);
    }
  }
}

@media (max-width: 420px) {
  .header-brand h1 {
    font-size: 20px;
  }
}
</style>

<style lang="less">
/* Popup classes are attached by QuickOrderPanel so this skin cannot leak site-wide. */
.mobile-order-select-dropdown {
  border: 1px solid #dbe1e5 !important;
  border-radius: 10px !important;
  background: #ffffff !important;
  box-shadow: 0 16px 36px rgba(0, 0, 0, 0.28) !important;
}

.mobile-order-select-dropdown .ant-select-item {
  border-radius: 6px !important;
  color: #172027 !important;
}

.mobile-order-select-dropdown .ant-select-item-option-active {
  background: #edf2f3 !important;
}

.mobile-order-select-dropdown .ant-select-item-option-selected {
  background: rgba(86, 185, 200, 0.16) !important;
  color: #326f78 !important;
  font-weight: 600;
}

.mobile-order-select-dropdown .ant-select-item-group {
  color: #5f6c76 !important;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.04em;
}
</style>
