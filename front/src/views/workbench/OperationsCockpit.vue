<template>
  <main class="ops-cockpit">
    <section class="ops-hero">
      <div class="hero-copy">
        <h1>调度工作台</h1>
        <p>{{ parkScope.selectedParkName || '全部园区' }} · {{ lastUpdatedLabel }}</p>
      </div>
      <div class="hero-actions">
        <button type="button" class="ghost-action" :disabled="store.loading" @click="refresh">
          <ReloadOutlined :spin="store.loading" /> 刷新态势
        </button>
        <button
          v-if="authStore.canWrite"
          type="button"
          class="primary-action"
          @click="createOrderOpen = true"
        >
          <PlusOutlined /> 新建短驳订单
        </button>
      </div>
    </section>

    <section class="pulse-strip" aria-label="实时运营指标">
      <article v-for="metric in metrics" :key="metric.label" class="pulse-metric">
        <span class="pulse-value" :class="metric.tone">{{ metric.value }}</span>
        <span class="pulse-label">{{ metric.label }}</span>
        <span class="pulse-note">{{ metric.note }}</span>
      </article>
    </section>

    <section class="command-grid">
      <div class="map-shell">
        <div class="map-toolbar">
          <div>
            <h2>下单范围与车辆路线</h2>
          </div>
          <div class="map-modes" role="tablist" aria-label="地图场景">
            <button
              v-for="mode in sceneModes"
              :key="mode.value"
              type="button"
              :class="{ active: activeScene === mode.value }"
              @click="activeScene = mode.value"
            >
              {{ mode.label }}
            </button>
          </div>
        </div>

        <p
          v-if="unknownPositionVehicles.length"
          class="scope-hint"
          style="margin: 0 0 8px; color: var(--fsd-text-secondary, inherit)"
        >
          {{ unknownPositionVehicles.length }} 台车未回传真实经纬度，已不画在地理图上（旧版会按园区像素换算出一个假位置）
        </p>

        <p
          v-if="stationsError"
          class="scope-hint status-stale"
          role="status"
          style="margin: 0 0 8px"
        >
          站点图层读取失败，请刷新地图。{{ stationsError }}
        </p>

        <p
          v-if="slotsError"
          class="scope-hint status-stale"
          role="status"
          style="margin: 0 0 8px"
        >
          车位层读取失败，待命位与桩位已停止绘制（不退回 application.yml 那组老像素点）：{{ slotsError }}
        </p>

        <p v-if="geofencesError" class="scope-hint status-stale" role="status">
          下单范围读取失败，请刷新地图。{{ geofencesError }}
        </p>

        <div class="map-stage">
          <AmapGeoMap
            v-model:map-level="mapLevel"
            :center="mapCenter"
            :zoom="14"
            :markers="mapMarkers"
            :polygons="mapPolygons"
            :polylines="mapPolylines"
            :fit-view-points="fitViewPoints"
            :fit-view-on-change="true"
            @marker-click="selectMapMarker"
          />
          <div class="map-legend">
            <span><i class="legend-dot vehicle"></i>车辆</span>
            <span><i class="legend-dot base"></i>调度基地</span>
            <span><i class="legend-dot station"></i>服务点</span>
            <span><i class="legend-line service-range"></i>可下单范围</span>
            <span><i class="legend-line delivery"></i>车辆计划路线</span>
            <span><i class="legend-line restricted"></i>限制区域</span>
          </div>
          <section class="map-status-bar" aria-label="地图数据状态">
            <div class="status-item">
              <span class="status-label">路线来源</span>
              <span class="status-value">{{ routeSourceLabel }}</span>
            </div>
            <div class="status-item">
              <span class="status-label">层级</span>
              <span class="status-value">{{ mapLevel }}</span>
            </div>
            <div class="status-item status-time">
              <span class="status-label">更新时间</span>
              <span class="status-value">{{ lastUpdatedLabel }}</span>
            </div>
          </section>
        </div>

      </div>

      <aside class="decision-stack">
        <section class="decision-panel task-panel">
          <div class="panel-title-row">
            <div>
              <h2>待处理任务</h2>
            </div>
            <button type="button" class="text-link" @click="router.push('/tasks')">
              全部任务 →
            </button>
          </div>
          <div v-if="store.poolLoading && taskCards.length === 0" class="panel-empty">
            正在同步任务池…
          </div>
          <div v-else-if="taskCards.length === 0" class="panel-empty">当前没有待干预任务</div>
          <div v-else class="task-list">
            <article
              v-for="task in taskCards"
              :key="task.taskId"
              class="task-card"
              :class="{
                selected: selectedTaskId === task.taskId,
                'urgent-task':
                  (task.waitMinutes ?? 0) > 15 ||
                  task.orderPriority === 'P0' ||
                  task.orderPriority === 'P1',
              }"
              @click="selectedTaskId = task.taskId"
            >
              <div class="task-main">
                <span
                  class="task-priority"
                  :class="{
                    'p-high': task.orderPriority === 'P0' || task.orderPriority === 'P1',
                    'p-med': task.orderPriority === 'P2',
                  }"
                  >{{ task.orderPriority || 'P2' }}</span
                >
                <div>
                  <strong>{{ task.taskNo }}</strong>
                  <small :class="{ 'wait-warning': (task.waitMinutes ?? 0) > 15 }">
                    等待 {{ task.waitMinutes ?? 0 }} 分钟 ·
                    {{ taskStatusLabel(task.status) }}
                  </small>
                  <div
                    v-if="assignFailures[task.taskId]"
                    class="task-dispatch-failure"
                    role="status"
                  >
                    <span>{{ assignFailures[task.taskId].reasonMessage }}</span>
                    <router-link
                      v-for="link in assignFailures[task.taskId].links"
                      :key="link.path"
                      :to="link.path"
                      @click.stop
                      >{{ link.label }}</router-link
                    >
                    <router-link :to="`/tasks/${task.taskId}`" @click.stop>任务详情</router-link>
                  </div>
                </div>
              </div>
              <div class="task-actions-inline">
                <button
                  v-if="authStore.canWrite"
                  type="button"
                  class="dispatch-button"
                  :disabled="dispatchingTaskId === task.taskId"
                  @click.stop="autoDispatch(task.taskId)"
                >
                  {{ dispatchingTaskId === task.taskId ? '派车中' : '自动派车' }}
                </button>
              </div>
            </article>
          </div>
        </section>

        <section class="decision-panel charge-panel">
          <div class="panel-title-row">
            <div>
              <h2>充电派送规则</h2>
            </div>
            <button type="button" class="text-link" @click="router.push('/analytics/charging')">
              充电报表 →
            </button>
          </div>
          <div class="soc-rule safe">
            <span class="soc-band">{{ policyAvailable ? `${minAssignableSoc}–100%` : '—' }}</span>
            <div>
              <strong>正常派送</strong>
              <small>不低于最低可派电量（{{ minAssignableSourceLabel }}）。</small>
            </div>
            <b>{{ policyAvailable ? `${energyStats.ready} 辆` : '—' }}</b>
          </div>
          <div class="soc-rule watch">
            <span class="soc-band"
              >{{ policyAvailable ? `${returnToChargeSoc}–${minAssignableSoc}%` : '—' }}</span
            >
            <div>
              <strong>待补能</strong>
              <small>低于可派阈值、尚未触发自动回充。</small>
            </div>
            <b>{{ policyAvailable ? `${energyStats.opportunity} 辆` : '—' }}</b>
          </div>
          <div class="soc-rule danger">
            <span class="soc-band">{{ policyAvailable ? `0–${returnToChargeSoc}%` : '—' }}</span>
            <div>
              <strong>强制回充</strong>
              <small>达到回充触发阈值（{{ returnThresholdSourceLabel }}）。</small>
            </div>
            <b>{{ policyAvailable ? `${energyStats.critical} 辆` : '—' }}</b>
          </div>
          <p class="policy-source">
            最低可派 {{ policyAvailable ? `${minAssignableSoc}%` : '—' }} ·
            回充阈值 {{ policyAvailable ? `${returnToChargeSoc}%` : '—' }}
          </p>
          <p class="policy-note">
            后端判定可派 {{ store.assignableVehicleCount }} 辆（与上方电量分布分开统计）；
            具体任务因电量不足失败时，原因显示在任务旁。
          </p>
          <p v-if="policyError" class="policy-error" role="status">
            策略读取失败：{{ policyError
            }}<template v-if="policyLastSuccessAt">
              （显示 {{ policyLastSuccessAt.toLocaleTimeString('zh-CN', { hour12: false }) }}
              的最后成功值）</template
            ><template v-else>（当前策略未取得）</template>
          </p>
        </section>

        <section class="decision-panel exception-panel">
          <div class="panel-title-row">
            <div>
              <h2>需要人工介入</h2>
            </div>
            <button type="button" class="text-link" @click="router.push('/exceptions')">
              异常中心 →
            </button>
          </div>
          <button
            v-for="item in exceptionCards"
            :key="item.id"
            type="button"
            class="exception-row"
            @click="router.push(`/exceptions?exceptionId=${item.id}`)"
          >
            <span class="severity" :class="exceptionSeverity(item.exceptionType)"></span>
            <span
              ><strong>{{ item.exceptionMsg || item.exceptionType }}</strong
              ><small>任务 #{{ item.taskId || '—' }}</small></span
            >
            <ArrowRightOutlined />
          </button>
          <div v-if="exceptionCards.length === 0" class="panel-empty compact">无开放异常</div>
        </section>
      </aside>
    </section>

    <ParkDeliveryOrderModal
      v-model:open="createOrderOpen"
      :park-id="parkScope.selectedParkId"
      @created="refresh"
    />
  </main>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { message } from 'ant-design-vue'
import { ArrowRightOutlined, PlusOutlined, ReloadOutlined } from '@ant-design/icons-vue'
import AmapGeoMap from '@/components/map/AmapGeoMap.vue'
import ParkDeliveryOrderModal from '@/components/park/ParkDeliveryOrderModal.vue'
import { useAuthStore } from '@/stores/auth'
import { useParkScopeStore } from '@/stores/parkScope'
import { useWorkbenchStore } from '@/stores/workbench'
import { getParkGeofences, getParkLayout, getParkStations } from '@/api/park'
import { fetchEffectivePolicy } from '@/api/dispatchStrategy'
import type { EffectivePolicy } from '@/types/dispatchStrategy'
import { useParkMetadata } from '@/composables/useParkMetadata'
import {
  basePositionFromStations,
  buildGeofencePolygons,
  buildGeoPolylines,
  buildSlotMarkers,
  buildVehicleGeoMarkers,
  splitVehiclesByBasePresence,
  serviceAreaShape,
  vehicleGeoPosition,
} from '@/maps/parkGeoMapLayers'
import { filterGeoDeliverySimVehicles } from '@/maps/stationLayers'
import { buildOperationsStationMarkers } from '@/maps/deliveryOperationsPlan'
import { shouldDrawPlannedRoute } from '@/maps/routeValidation'
import type { TaskStatus } from '@/constants/enums'
import { describeAssignOutcome, type AssignOutcome } from '@/constants/dispatchFail'
import type { GeoMapMarker } from '@/maps'
import type { ParkGeofence, ParkPoint, ParkStation } from '@/types/park'

type SceneMode = 'delivery' | 'charging' | 'all'
type MapLevel = 'L0' | 'L1' | 'L2'

const router = useRouter()
const store = useWorkbenchStore()
const authStore = useAuthStore()
const parkScope = useParkScopeStore()

const activeScene = ref<SceneMode>('all')
const selectedTaskId = ref<number | null>(null)
const dispatchingTaskId = ref<number | null>(null)
/** 自动派车返回「待人工处理」时按任务留痕：原因和处理入口要留在任务旁，不能只飘一条 toast。 */
const assignFailures = ref<Record<number, AssignOutcome>>({})
const createOrderOpen = ref(false)
const lastUpdatedAt = ref<Date | null>(null)
const mapLevel = ref<MapLevel>('L1')
const parkGeofences = ref<ParkGeofence[]>([])
const geofencesError = ref('')
const parkStations = ref<ParkStation[]>([])
const stationsError = ref('')
/** 车位层（待命位 + 桩位）。取不到时是空数组 + 一句 slotsError，不退回任何模块副本。 */
const parkSlots = ref<ParkPoint[]>([])
const slotsError = ref('')
const selectedMapMarkerId = ref<string | null>('operations-base')
/** P1-05：界面必须展示后端正在生效的阈值，而不是前端写死的 45/25 分段。 */
const effectivePolicy = ref<EffectivePolicy | null>(null)
const policyError = ref('')
const policyLastSuccessAt = ref<Date | null>(null)

const parkMeta = useParkMetadata()
/** 地图中心用 `t_park.anchor_lng/lat`（画布锚点，§13.30 fit_canvas 的产物） */
const mapCenter = computed<[number, number]>(() => parkMeta.anchor())
/** 基地点必须用 `PARK-IDLE-01` 的坐标：画布锚点与它相差约 273 m，混用会让"在场"静默归零 */
const basePosition = computed(() => basePositionFromStations(parkStations.value))
const sceneModes: Array<{ label: string; value: SceneMode }> = [
  { label: '全部', value: 'all' },
  { label: '配送', value: 'delivery' },
  { label: '充电', value: 'charging' },
]

const operationalVehicles = computed(() => filterGeoDeliverySimVehicles(store.parkVehicles))
const operationalSplit = computed(() =>
  splitVehiclesByBasePresence(operationalVehicles.value, basePosition.value),
)
const baseVehicles = computed(() => operationalSplit.value.atBase)
const roadVehicles = computed(() => operationalSplit.value.onRoad)
/** 没有真实经纬度的车不再画到地理图上（旧代码会用园区像素换算出一个假位置，§7.2②/§7.6） */
const unknownPositionVehicles = computed(() => operationalSplit.value.unknown)
const stationMarkers = computed(() =>
  buildOperationsStationMarkers(parkStations.value, {
    basePosition: basePosition.value,
    baseVehicleCount: baseVehicles.value.length,
  }),
)
const selectedVehicleId = computed(() => {
  if (!selectedMapMarkerId.value || selectedMapMarkerId.value.startsWith('operations-station-')) {
    return null
  }
  const id = Number(selectedMapMarkerId.value)
  return Number.isFinite(id) ? id : null
})
const mapMarkers = computed(() => [
  // 车位画在最底层：车压在位上时，点击命中的应该是车不是位
  ...buildSlotMarkers(parkSlots.value, {
    selectedId: selectedMapMarkerId.value,
    vehicleCode: (vehicleId) => roadVehicles.value.find((v) => v.vehicleId === vehicleId)?.vehicleCode ?? null,
  }),
  ...stationMarkers.value.map((marker) => {
    const selected = marker.id === selectedMapMarkerId.value
    return { ...marker, selected, showLabel: selected }
  }),
  ...buildVehicleGeoMarkers(roadVehicles.value, { selectedId: selectedVehicleId.value }),
])
const mapPolygons = computed(() =>
  buildGeofencePolygons(parkGeofences.value.filter(
    (fence) => fence.dispatchable === true || fence.fenceType === 'RESTRICTED',
  )),
)
const routeVehicles = computed(() => operationalVehicles.value.filter((vehicle) => {
  if (!shouldDrawPlannedRoute(vehicle)) return false
  if (selectedVehicleId.value != null && selectedVehicleId.value !== vehicle.vehicleId) return false
  if (activeScene.value === 'delivery') return vehicle.currentOrderId != null
  if (activeScene.value === 'charging') return vehicle.targetType === 'CHARGING' || vehicle.targetType === 'SWAP'
  return true
}))
const mapPolylines = computed(() => buildGeoPolylines(routeVehicles.value, { includeTrails: false }))
const fitViewPoints = computed<[number, number][]>(() => {
  const servicePolygon = serviceAreaShape(parkGeofences.value).allowed.flat()
  if (servicePolygon.length) return servicePolygon
  const vehiclePoints = operationalVehicles.value
    .slice(0, 10)
    .map((vehicle) => vehicleGeoPosition(vehicle))
    .filter((position): position is [number, number] => position !== null)
  return vehiclePoints.length > 1 ? vehiclePoints : []
})

const metrics = computed(() => [
  { label: '待派任务', value: store.pendingCount, note: '进入实时决策池', tone: 'cyan' },
  { label: '人工介入', value: store.manualPendingCount, note: '需调度员确认', tone: 'amber' },
  { label: '开放异常', value: store.openExceptionCount, note: '阻塞履约风险', tone: 'rose' },
  {
    label: '可派车辆',
    value: store.assignableVehicleCount,
    note: '满足在线与电量约束',
    tone: 'green',
  },
  { label: '充电中', value: store.chargingCount, note: '正在恢复运力', tone: 'neutral' },
])
const taskCards = computed(() => store.taskPool.slice(0, 5))
const exceptionCards = computed(() => store.openExceptions.slice(0, 4))
const policyAvailable = computed(() => effectivePolicy.value != null)
const minAssignableSoc = computed(() => effectivePolicy.value?.minAssignableSoc ?? 30)
const returnToChargeSoc = computed(() => effectivePolicy.value?.returnToChargeSoc ?? 30)
const minAssignableSourceLabel = computed(() =>
  effectivePolicy.value?.minAssignableSource === 'PROFILE'
    ? `策略档案${effectivePolicy.value.profileName ? `「${effectivePolicy.value.profileName}」` : ''}`
    : '配置文件',
)
const returnThresholdSourceLabel = computed(() =>
  effectivePolicy.value?.returnToChargeSource === 'REDIS' ? 'Redis 热更新' : '配置文件',
)

const energyStats = computed(() => {
  const online = operationalVehicles.value.filter((vehicle) => vehicle.onlineStatus !== 'OFFLINE')
  const minAssignable = minAssignableSoc.value
  const returnToCharge = returnToChargeSoc.value
  return {
    ready: online.filter((vehicle) => vehicle.batteryLevel >= minAssignable).length,
    opportunity: online.filter(
      (vehicle) => vehicle.batteryLevel >= returnToCharge && vehicle.batteryLevel < minAssignable,
    ).length,
    critical: online.filter((vehicle) => vehicle.batteryLevel < returnToCharge).length,
  }
})
const lastUpdatedLabel = computed(() => {
  // §6.3：KPI 停在上一轮的值上继续显示，是调度台上最危险的一种"看着正常"。
  // 取数失败时必须把它抢过来，并保留最后一次成功的时间供判断新鲜度。
  const failure = store.queueError || store.poolError
  if (failure) {
    const last = store.lastQueueAt
      ? `，最后成功 ${store.lastQueueAt.toLocaleTimeString('zh-CN', { hour12: false })}`
      : '，尚未取到数据'
    return `数据已停止更新${last} · ${failure}`
  }
  if (!lastUpdatedAt.value) return '等待首次同步'
  return `态势更新于 ${lastUpdatedAt.value.toLocaleTimeString('zh-CN', { hour12: false })}`
})
const routeSourceLabel = computed(() => {
  const sources = new Set(routeVehicles.value.map((vehicle) => vehicle.routeSource).filter(Boolean))
  if (!routeVehicles.value.length) return '当前无可显示路线'
  return [...sources].join(' / ') || '未上报来源'
})

function taskStatusLabel(status: TaskStatus | string) {
  const labels: Record<string, string> = {
    PENDING: '待派车',
    MANUAL_PENDING: '待人工派车',
    ASSIGNED: '已分配',
    EXECUTING: '执行中',
    FAILED: '派车失败',
  }
  return labels[String(status)] || String(status)
}

function exceptionSeverity(type: string) {
  return type === 'VEHICLE_OFFLINE' || type === 'TASK_EXECUTE_FAILED' ? 'critical' : 'warning'
}

function errorText(err: unknown) {
  return err instanceof Error ? err.message : String(err)
}

async function refresh() {
  // P0-04：先钉住本次刷新属于哪个园区；返回时园区已切换就整份丢弃（含错误文案）。
  const parkId = parkScope.selectedParkId
  const fencePromise = getParkGeofences(parkId)
    .then((res) => ({ data: res.data || ([] as ParkGeofence[]), error: '' }))
    .catch((err: unknown) => ({ data: [] as ParkGeofence[], error: errorText(err) }))
  const stationPromise = getParkStations(parkId)
    .then((res) =>
      res.success && res.data?.length
        ? { data: res.data, error: '' }
        // 读失败或空都不能退回模块副本（那会让图层悄悄少点），必须说出来（§6.3）。
        : { data: [] as ParkStation[], error: res.message || '站点接口返回空，图层无站点可画' },
    )
    .catch((err: unknown) => ({ data: [] as ParkStation[], error: errorText(err) }))
  const layoutPromise = getParkLayout(parkId)
    .then((res) =>
      res?.success
        ? { spots: res.data?.parkingSpots || ([] as ParkPoint[]), error: '' }
        : { spots: [] as ParkPoint[], error: res?.message || '园区布局接口返回空，车位层停止绘制' },
    )
    // 车位层取不到就什么都不画（不退回 yml 那组老像素点 —— 那正是 §16.11① 的成因）
    .catch((err: unknown) => ({ spots: [] as ParkPoint[], error: errorText(err) }))
  const policyPromise = fetchEffectivePolicy(parkId)
    .then((res) =>
      res?.data
        ? { policy: res.data, error: '' }
        : { policy: null, error: res?.message || '策略接口返回空' },
    )
    .catch((err: unknown) => ({ policy: null, error: errorText(err) }))

  // 队列与园区元数据先发起：composable 自带的 onMounted 与页面 refresh 会在首屏同一帧各要一次，
  // 晚一步再调会让前一次已经落地、合并失效（/park/metadata ×2）。
  const queuePromise = store.fetchQueue()
  const metaPromise = parkMeta.refresh()
  const [fenceResult, stationResult, layoutResult, policyResult] = await Promise.all([
    fencePromise,
    stationPromise,
    layoutPromise,
    policyPromise,
  ])
  await Promise.all([queuePromise, metaPromise])
  if (parkScope.selectedParkId !== parkId) return
  parkGeofences.value = fenceResult.data
  geofencesError.value = fenceResult.error
  parkStations.value = stationResult.data
  stationsError.value = stationResult.error
  parkSlots.value = layoutResult.spots
  slotsError.value = layoutResult.error
  if (policyResult.policy) {
    effectivePolicy.value = policyResult.policy
    policyLastSuccessAt.value = new Date()
    policyError.value = ''
  } else {
    // 读失败时保留最后一次成功的值，并把失败与"最后成功时间"一起说出来。
    policyError.value = policyResult.error
  }
  lastUpdatedAt.value = new Date()
}

function selectMapMarker(marker: GeoMapMarker) {
  selectedMapMarkerId.value = selectedMapMarkerId.value === marker.id ? null : marker.id
}

async function autoDispatch(taskId: number) {
  if (!authStore.canWrite || dispatchingTaskId.value) return
  dispatchingTaskId.value = taskId
  try {
    const result = await store.dispatchAuto(taskId)
    const outcome = describeAssignOutcome(result || {})
    if (outcome.kind === 'ASSIGNED') {
      delete assignFailures.value[taskId]
      message.success('自动派车成功')
    } else {
      assignFailures.value[taskId] = outcome
      message.warning(`待人工处理：${outcome.reasonMessage}`)
    }
    lastUpdatedAt.value = new Date()
  } catch (err) {
    const reason = err instanceof Error && err.message ? err.message : '自动派车请求失败'
    assignFailures.value[taskId] = {
      kind: 'FAILED',
      reasonCode: 'REQUEST_FAILED',
      reasonMessage: reason,
      suggestions: [],
      links: [{ label: '任务详情', path: `/tasks/${taskId}` }],
    }
    message.error(`自动派车请求失败：${reason}`)
  } finally {
    dispatchingTaskId.value = null
  }
}

watch(
  () => parkScope.selectedParkId,
  () => {
    // 派车失败原因是上一个园区任务上的读法，换园区后必须丢掉。
    assignFailures.value = {}
    // 生效阈值按园区解析；不能把 A 园区的值当成 B 园区的"最后成功值"继续显示。
    effectivePolicy.value = null
    policyLastSuccessAt.value = null
    policyError.value = ''
    refresh()
  },
)
onMounted(() => refresh())
</script>

<style scoped lang="less">
.ops-cockpit {
  --ops-bg: var(--fsd-surface-workspace);
  --ops-panel: var(--fsd-surface-raised);
  --ops-border: var(--fsd-border);
  --ops-text: var(--fsd-text-primary);
  --ops-muted: var(--fsd-text-secondary);
  --ops-cyan: var(--fsd-accent);
  min-height: 100%;
  padding: var(--fsd-space-5);
  color: var(--ops-text);
  background: var(--ops-bg);
}

button {
  font: inherit;
}
.ops-hero,
.pulse-strip,
.command-grid,
.operating-principles {
  max-width: 1680px;
  margin-inline: auto;
}
.ops-hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--fsd-space-4);
  padding: 0 0 var(--fsd-space-4);
}
.hero-copy h1 {
  margin: 0;
  color: var(--fsd-text-primary);
  font-size: var(--fsd-text-xl);
  font-weight: var(--fsd-font-semibold);
  letter-spacing: var(--fsd-tracking-tight);
  line-height: var(--fsd-leading-tight);
}
.hero-copy p {
  margin: var(--fsd-space-1) 0 0;
  color: var(--ops-muted);
  font-size: var(--fsd-text-xs);
}
.hero-actions {
  display: flex;
  gap: var(--fsd-space-2);
}
.ghost-action,
.primary-action,
.dispatch-button {
  min-height: var(--fsd-touch-target-min);
  border: 1px solid var(--ops-border);
  border-radius: var(--fsd-radius-sm);
  padding: 9px 14px;
  cursor: pointer;
  transition:
    background-color var(--fsd-transition-base),
    border-color var(--fsd-transition-base),
    color var(--fsd-transition-base);
}
.ghost-action {
  color: var(--ops-text);
  background: var(--fsd-surface-raised);
}
.primary-action {
  color: var(--fsd-text-on-action);
  border-color: transparent;
  background: var(--fsd-action-primary);
  font-weight: var(--fsd-font-semibold);
}
.ghost-action:hover {
  border-color: var(--fsd-border-active);
  background: var(--fsd-bg-hover);
}
.primary-action:hover {
  background: var(--fsd-action-primary-hover);
}
.ghost-action:focus-visible,
.primary-action:focus-visible,
.dispatch-button:focus-visible {
  outline: 2px solid var(--fsd-accent-strong);
  outline-offset: 2px;
}
.primary-action:disabled,
.ghost-action:disabled,
.dispatch-button:disabled {
  cursor: not-allowed;
  opacity: 0.56;
}

.pulse-strip {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  overflow: hidden;
  border: 1px solid var(--ops-border);
  border-radius: var(--fsd-radius-md);
  background: var(--ops-panel);
}
.pulse-metric {
  min-width: 0;
  padding: var(--fsd-space-3) var(--fsd-space-4);
  border-right: 1px solid var(--ops-border);
}
.pulse-metric:last-child {
  border-right: 0;
}
.pulse-note {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.pulse-value {
  display: block;
  color: var(--ops-text);
  font-family: var(--fsd-font-mono);
  font-size: var(--fsd-text-xl);
  font-weight: var(--fsd-font-semibold);
  line-height: var(--fsd-leading-tight);
}
.pulse-value.cyan {
  color: var(--fsd-accent);
}
.pulse-value.amber {
  color: var(--fsd-warning);
}
.pulse-value.rose {
  color: var(--fsd-error);
}
.pulse-value.green {
  color: var(--fsd-success);
}
.pulse-label {
  display: block;
  margin-top: var(--fsd-space-1);
  font-weight: var(--fsd-font-medium);
}
.pulse-note {
  display: block;
  margin-top: 2px;
  color: var(--ops-muted);
  font-size: var(--fsd-text-xs);
}
.pulse-status {
  display: flex;
  align-items: center;
  gap: var(--fsd-space-2);
  padding: 0 var(--fsd-space-4);
  color: var(--ops-muted);
  font-size: var(--fsd-text-xs);
  white-space: nowrap;
}
.live-dot {
  width: 7px;
  height: 7px;
  border-radius: var(--fsd-radius-full);
  background: var(--fsd-accent);
}

.command-grid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 320px;
  gap: var(--fsd-space-4);
  margin-top: var(--fsd-space-4);
}
.map-shell {
  min-width: 0;
  overflow: hidden;
  border: 1px solid var(--ops-border);
  border-radius: var(--fsd-radius-md);
  background: var(--ops-panel);
}
.map-toolbar,
.panel-title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.map-toolbar {
  padding: var(--fsd-space-4);
}
.map-toolbar h2,
.panel-title-row h2 {
  margin: 0;
  color: var(--fsd-text-primary);
  font-size: var(--fsd-text-md);
  font-weight: var(--fsd-font-semibold);
}
.map-modes {
  display: flex;
  gap: 2px;
  padding: 2px;
  border: 1px solid var(--ops-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-surface-status);
}
.map-modes button {
  min-height: 32px;
  border: 0;
  border-radius: var(--fsd-radius-sm);
  padding: 6px 10px;
  color: var(--ops-muted);
  background: transparent;
  cursor: pointer;
}
.map-modes button.active {
  color: var(--fsd-text-on-action);
  background: var(--fsd-action-primary);
  font-weight: var(--fsd-font-semibold);
}
.map-stage {
  position: relative;
  height: clamp(420px, calc(100vh - 300px), 680px);
  border-block: 1px solid var(--ops-border);
  background: var(--fsd-surface-page);
}
.map-stage :deep(.amap-geo-map) {
  height: 100%;
}
.map-legend {
  position: absolute;
  z-index: 5;
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-surface-overlay);
  box-shadow: var(--fsd-shadow-popover);
}
.map-legend {
  left: var(--fsd-space-3);
  bottom: 46px;
  display: flex;
  max-width: calc(100% - 2 * var(--fsd-space-3));
  flex-wrap: wrap;
  gap: var(--fsd-space-2);
  padding: var(--fsd-space-2) var(--fsd-space-3);
  color: var(--fsd-text-secondary);
  font-size: var(--fsd-text-xs);
}
.map-legend span {
  display: flex;
  align-items: center;
  gap: var(--fsd-space-1);
}
.legend-dot {
  width: 8px;
  height: 8px;
  border-radius: var(--fsd-radius-full);
}
.legend-dot.vehicle {
  background: var(--fsd-accent);
}
.legend-dot.station {
  background: var(--fsd-text-primary);
}
.legend-dot.base {
  background: var(--fsd-warning);
}
.legend-line {
  width: 18px;
  height: 2px;
}
.legend-line.delivery {
  background: var(--fsd-accent);
}
.legend-line.restricted {
  background: var(--fsd-error);
}
.legend-line.service-range {
  background: var(--fsd-success);
}

.decision-stack {
  display: grid;
  gap: var(--fsd-space-4);
  align-content: start;
}
.decision-panel {
  min-width: 0;
  padding: var(--fsd-space-3) var(--fsd-space-4) var(--fsd-space-4);
  border: 1px solid var(--ops-border);
  border-radius: var(--fsd-radius-md);
  background: var(--ops-panel);
}
.text-link {
  min-height: var(--fsd-touch-target-min);
  padding: 0;
  color: var(--ops-muted);
  border: 0;
  background: none;
  cursor: pointer;
  font-size: var(--fsd-text-xs);
}
.text-link:hover {
  color: var(--fsd-accent);
}
.text-link:focus-visible {
  outline: 2px solid var(--fsd-accent-strong);
  outline-offset: 2px;
}
.task-list {
  margin-top: var(--fsd-space-2);
  border-top: 1px solid var(--ops-border);
}
.task-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--fsd-space-3);
  min-height: var(--fsd-touch-target-min);
  padding: var(--fsd-space-3) var(--fsd-space-2);
  border: 0;
  border-bottom: 1px solid var(--ops-border);
  background: transparent;
  cursor: pointer;
}
.task-card:hover {
  background: var(--fsd-bg-hover);
}
.task-card.selected {
  background: var(--fsd-accent-selected);
}
.task-main {
  display: flex;
  align-items: center;
  gap: var(--fsd-space-2);
  min-width: 0;
}
.task-priority {
  padding: 3px 6px;
  border-radius: var(--fsd-radius-sm);
  color: var(--fsd-text-secondary);
  background: var(--fsd-neutral-bg);
  font-family: var(--fsd-font-mono);
  font-size: var(--fsd-text-xs);
  font-weight: var(--fsd-font-semibold);
}
.task-priority.p-high {
  color: var(--fsd-error);
  background: var(--fsd-error-bg);
}
.task-priority.p-med {
  color: var(--fsd-warning);
  background: var(--fsd-warning-bg);
}
.task-card.urgent-task {
  border-left: 3px solid var(--fsd-error);
}
.wait-warning {
  color: var(--fsd-error) !important;
  font-weight: 600;
}
.task-main div {
  display: grid;
  gap: 4px;
  min-width: 0;
}
.task-main strong {
  overflow: hidden;
  text-overflow: ellipsis;
}
.task-main small {
  color: var(--ops-muted);
}
.task-dispatch-failure {
  display: flex;
  flex-wrap: wrap;
  gap: 4px 8px;
  padding: 4px 6px;
  border-radius: var(--fsd-radius-sm);
  color: var(--fsd-warning);
  background: var(--fsd-warning-bg);
  font-size: var(--fsd-text-xs);
  line-height: 1.4;
}
.task-dispatch-failure a {
  color: var(--fsd-accent);
  text-decoration: underline;
}
.dispatch-button {
  flex: 0 0 auto;
  min-height: 32px;
  padding: 5px 9px;
  color: var(--fsd-text-on-action);
  background: var(--fsd-action-primary);
  border-color: transparent;
  font-size: var(--fsd-text-xs);
}
.dispatch-button:disabled {
  opacity: 0.56;
  cursor: wait;
}
.panel-empty {
  margin-top: var(--fsd-space-2);
  padding: var(--fsd-space-5) var(--fsd-space-3);
  color: var(--ops-muted);
  text-align: center;
  border-bottom: 1px solid var(--ops-border);
}
.panel-empty.compact {
  padding: 16px 8px;
}

.soc-rule {
  display: grid;
  grid-template-columns: 72px 1fr auto;
  gap: var(--fsd-space-3);
  align-items: center;
  padding: var(--fsd-space-3) 0;
  border-bottom: 1px solid var(--ops-border);
}
.soc-rule div {
  display: grid;
  gap: 3px;
}
.soc-rule small {
  color: var(--ops-muted);
  line-height: 1.4;
}
.soc-rule b {
  font: var(--fsd-font-bold) var(--fsd-text-xs) var(--fsd-font-mono);
}
.soc-band {
  font: var(--fsd-font-bold) 11px var(--fsd-font-mono);
}
.soc-rule.safe .soc-band {
  color: var(--fsd-success);
}
.soc-rule.watch .soc-band {
  color: var(--fsd-warning);
}
.soc-rule.danger .soc-band {
  color: var(--fsd-error);
}
.policy-source,
.policy-note {
  margin: var(--fsd-space-2) 0 0;
  color: var(--ops-muted);
  font-size: var(--fsd-text-xs);
  line-height: 1.5;
}
.policy-source {
  color: var(--fsd-text-secondary);
  font-family: var(--fsd-font-mono);
}
.scope-hint {
  font-size: var(--fsd-text-xs);
  line-height: 1.5;
}
/* 图层读取失败：与 .policy-error 同一套告警条，避免在暗底上渲染成默认白字 */
.scope-hint.status-stale {
  padding: var(--fsd-space-2);
  border: 1px solid var(--fsd-warning);
  border-radius: var(--fsd-radius-sm);
  color: var(--fsd-warning);
  background: var(--fsd-warning-bg);
}
.policy-error {
  margin: var(--fsd-space-2) 0 0;
  padding: var(--fsd-space-2);
  border: 1px solid var(--fsd-warning);
  border-radius: var(--fsd-radius-sm);
  color: var(--fsd-warning);
  background: var(--fsd-warning-bg);
  font-size: var(--fsd-text-xs);
  line-height: 1.5;
}

.exception-row {
  width: 100%;
  display: grid;
  grid-template-columns: 8px minmax(0, 1fr) auto;
  align-items: center;
  gap: var(--fsd-space-2);
  min-height: var(--fsd-touch-target-min);
  padding: var(--fsd-space-3) 0;
  color: inherit;
  text-align: left;
  border: 0;
  border-bottom: 1px solid var(--ops-border);
  background: transparent;
  cursor: pointer;
}
.exception-row span:nth-child(2) {
  display: grid;
  gap: 3px;
}
.exception-row small {
  color: var(--ops-muted);
}
.severity {
  width: 7px;
  height: 7px;
  border-radius: var(--fsd-radius-full);
  background: var(--fsd-warning);
}
.severity.critical,
.severity.error {
  background: var(--fsd-error);
}

.map-status-bar {
  position: absolute;
  right: 0;
  bottom: 0;
  left: 0;
  z-index: 4;
  display: flex;
  min-height: 34px;
  overflow-x: auto;
  border-top: 1px solid var(--fsd-border);
  background: var(--fsd-surface-overlay);
}
.status-item {
  display: inline-flex;
  align-items: center;
  gap: var(--fsd-space-1);
  min-width: max-content;
  padding: 8px var(--fsd-space-3);
  border-right: 1px solid var(--fsd-border-split);
}
.status-item.status-time {
  margin-left: auto;
}
.status-label {
  color: var(--ops-muted);
  font-family: var(--fsd-font-mono);
  font-size: 10px;
  font-weight: var(--fsd-font-medium);
}
.status-value {
  color: var(--ops-text);
  font-family: var(--fsd-font-mono);
  font-size: 11px;
  font-weight: var(--fsd-font-medium);
}

@media (max-width: 1100px) {
  .command-grid {
    grid-template-columns: 1fr;
  }
  .decision-stack {
    grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
  }
  .decision-panel {
    min-width: 0;
  }
  .map-stage {
    height: 520px;
  }
}

@media (max-width: 900px) {
  .ops-cockpit {
    padding: var(--fsd-space-4);
  }
  .ops-hero {
    align-items: flex-start;
    flex-direction: column;
  }
  .pulse-strip {
    grid-template-columns: repeat(2, 1fr);
  }
  .pulse-status {
    min-height: 54px;
  }
  .decision-stack,
  .status-item {
    min-width: 120px;
  }
  .map-stage {
    height: 460px;
  }
}

@media (max-width: 560px) {
  .hero-actions {
    width: 100%;
  }
  .hero-actions button {
    flex: 1;
  }
  .pulse-strip {
    grid-template-columns: 1fr 1fr;
  }
  .pulse-metric {
    padding: var(--fsd-space-3);
  }
  .pulse-status {
    grid-column: 1 / -1;
  }
  .map-toolbar {
    align-items: flex-start;
    flex-direction: column;
  }
  .map-stage {
    height: 400px;
  }
  .map-legend {
    right: var(--fsd-space-3);
    bottom: 46px;
  }
  .status-item.status-time {
    margin-left: 0;
  }
}
</style>
