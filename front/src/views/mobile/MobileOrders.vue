<template>
  <div class="mobile-orders-page">
    <header class="orders-header">
      <div class="header-top">
        <h1>我的订单</h1>
        <button
          type="button"
          class="refresh-btn"
          :class="{ refreshing: loading }"
          aria-label="刷新订单"
          :aria-busy="loading"
          @click="refresh"
        >
          <svg
            viewBox="0 0 24 24"
            width="18"
            height="18"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
            stroke-linecap="round"
            stroke-linejoin="round"
          >
            <path d="M21 12a9 9 0 1 1-3-6.7L21 8" />
            <path d="M21 3v5h-5" />
          </svg>
        </button>
      </div>
      <div class="order-search">
        <input
          v-model="keyword"
          type="search"
          class="search-input"
          placeholder="按订单编号检索"
          aria-label="按订单编号检索"
          data-testid="orders-keyword"
        />
        <input
          v-model="date"
          type="date"
          class="date-input"
          aria-label="按日期检索"
          data-testid="orders-date"
        />
        <button
          v-if="keyword || date"
          type="button"
          class="clear-search"
          @click="clearSearch"
        >
          清除
        </button>
      </div>
      <div class="filter-tabs">
        <button
          v-for="f in filters"
          :key="f.value"
          class="filter-tab"
          :class="{ 'filter-active': activeFilter === f.value }"
          type="button"
          :aria-pressed="activeFilter === f.value"
          @click="activeFilter = f.value"
        >
          {{ f.label }}
          <span v-if="f.count > 0" class="filter-count">{{ f.count }}</span>
        </button>
      </div>
    </header>

    <main class="orders-main">
      <div v-if="loading && orders.length === 0" class="loading-state">
        <div class="loading-spinner" />
        <p>加载中…</p>
      </div>

      <div v-else-if="loadError" class="empty-state" role="alert">
        <div class="empty-icon">
          <svg
            viewBox="0 0 24 24"
            width="48"
            height="48"
            fill="none"
            stroke="currentColor"
            stroke-width="1.5"
            stroke-linecap="round"
            stroke-linejoin="round"
          >
            <circle cx="12" cy="12" r="9" />
            <path d="M12 8v5M12 16h.01" />
          </svg>
        </div>
        <p class="empty-title">订单读取失败</p>
        <p class="empty-hint">{{ loadError }}</p>
        <button type="button" class="empty-cta" @click="refresh">重试</button>
      </div>

      <div v-else-if="filteredOrders.length === 0" class="empty-state">
        <div class="empty-icon">
          <svg
            viewBox="0 0 24 24"
            width="48"
            height="48"
            fill="none"
            stroke="currentColor"
            stroke-width="1.5"
            stroke-linecap="round"
            stroke-linejoin="round"
          >
            <path
              d="M9 4h6a1 1 0 0 1 1 1v1h3a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h3V5a1 1 0 0 1 1-1z"
            />
            <path d="M9 12h6M9 16h4" />
          </svg>
        </div>
        <p class="empty-title">{{ hasActiveCriteria ? '当前筛选下暂无订单' : '暂无订单' }}</p>
        <p class="empty-hint">{{ hasActiveCriteria ? '调整或清除筛选条件后重试' : '去首页下单试试吧' }}</p>
        <router-link v-if="total === 0" to="/mobile/order" class="empty-cta">去下单</router-link>
      </div>

      <div v-else class="orders-list">
        <article
          v-for="order in filteredOrders"
          :key="order.orderId"
          class="order-card"
          :class="`order-${stageClass(order.runtimeStage)}`"
          @click="goToTracking(order.orderId)"
        >
          <div class="order-card-head">
            <div class="order-id">
              <span class="order-no">#{{ order.orderId }}</span>
            </div>
            <span class="order-stage" :class="`stage-${stageClass(order.runtimeStage)}`">
              {{ stageLabel(order.runtimeStage) }}
            </span>
          </div>

          <div class="order-route">
            <div class="route-point route-pickup">
              <span class="route-dot" />
              <div class="route-info">
                <span class="route-label">取</span>
                <span class="route-name">{{
                  order.pickupStation.stationName || order.pickupStation.stationCode
                }}</span>
              </div>
            </div>
            <div class="route-connector" />
            <div class="route-point route-dropoff">
              <span class="route-dot route-dot-end" />
              <div class="route-info">
                <span class="route-label">送</span>
                <span class="route-name">{{
                  order.dropoffStation.stationName || order.dropoffStation.stationCode
                }}</span>
              </div>
            </div>
          </div>

          <div class="order-card-foot">
            <span class="order-time">{{
              formatTime(order.startTime || order.assignTime || order.updatedAt)
            }}</span>
            <span class="order-weight">{{ order.weight == null ? '重量未记录' : `${order.weight} kg` }}</span>
            <span v-if="order.vehicleCode" class="order-vehicle">{{ order.vehicleCode }}</span>
            <button
              type="button"
              class="reuse-btn"
              @click.stop="reuseEndpoints(order)"
            >
              复用取送点
            </button>
          </div>
        </article>

        <div v-if="filteredOrders.length > 0 && orders.length < total" class="load-more">
          <button type="button" :disabled="loadingMore" @click="loadMore">
            {{ loadingMore ? '加载中…' : `加载更多（已加载 ${orders.length}/${total}）` }}
          </button>
        </div>
        <p v-else-if="filteredOrders.length > 0 && total > 0" class="list-end">
          已显示全部 {{ total }} 条
        </p>
      </div>
    </main>

    <MobileTabBar :active-order-count="activeCount" />
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import MobileTabBar from '@/components/mobile/MobileTabBar.vue'
import { getMyParkOrders } from '@/api/park'
import { filterGeoDeliveryOrders } from '@/maps'
import { parkDeliveryStageLabel as stageLabel } from '@/constants/parkDelivery'
import { resolveMobileClientId } from '@/utils/mobileIdentity'
import type { ParkOrderSnapshot } from '@/types/park'

const PAGE_SIZE = 10
const FILTER_STORAGE_KEY = 'fsd_mobile_orders_filter'
type FilterValue = 'all' | 'active' | 'completed' | 'failed' | 'cancelled'

interface SavedFilter {
  activeFilter?: FilterValue
  keyword?: string
  date?: string
  scrollY?: number
}

function loadSavedFilter(): SavedFilter {
  try {
    const raw = sessionStorage.getItem(FILTER_STORAGE_KEY)
    return raw ? (JSON.parse(raw) as SavedFilter) : {}
  } catch {
    return {}
  }
}

const savedFilter = loadSavedFilter()
const router = useRouter()
const clientId = resolveMobileClientId()
const orders = ref<ParkOrderSnapshot[]>([])
const loading = ref(false)
const loadingMore = ref(false)
const loadError = ref('')
const pageNo = ref(1)
const total = ref(0)
const counts = ref<Record<string, number>>({})
const activeFilter = ref<FilterValue>(savedFilter.activeFilter || 'all')
const keyword = ref(savedFilter.keyword || '')
const date = ref(savedFilter.date || '')
let searchTimer: ReturnType<typeof setTimeout> | null = null

function persistFilter(scrollY = window.scrollY) {
  try {
    sessionStorage.setItem(FILTER_STORAGE_KEY, JSON.stringify({
      activeFilter: activeFilter.value,
      keyword: keyword.value,
      date: date.value,
      scrollY,
    }))
  } catch {
    // 隐私模式/配额满时不影响筛选本身
  }
}

const hasActiveCriteria = computed(
  () => activeFilter.value !== 'all' || !!keyword.value.trim() || !!date.value,
)

/** 历史接口可能返回站点已被删除的旧单：先剔除无法渲染的项，再做园区域过滤。 */
const visibleOrders = computed(() =>
  filterGeoDeliveryOrders(
    orders.value.filter((order) => order.pickupStation != null && order.dropoffStation != null),
  ),
)

const localActiveOrders = computed(() =>
  visibleOrders.value.filter(
    (o) => !['COMPLETED', 'FAILED', 'CANCELLED'].includes(o.runtimeStage),
  ),
)

const activeCount = computed(() => counts.value.ACTIVE ?? localActiveOrders.value.length)

const filters = computed(() => [
  { label: '全部', value: 'all' as const, count: counts.value.ALL ?? visibleOrders.value.length },
  {
    label: '进行中',
    value: 'active' as const,
    count: counts.value.ACTIVE ?? localActiveOrders.value.length,
  },
  {
    label: '已完成',
    value: 'completed' as const,
    count: counts.value.COMPLETED
      ?? visibleOrders.value.filter((o) => o.runtimeStage === 'COMPLETED').length,
  },
  {
    label: '异常',
    value: 'failed' as const,
    count: counts.value.FAILED
      ?? visibleOrders.value.filter((o) => o.runtimeStage === 'FAILED').length,
  },
  {
    label: '已取消',
    value: 'cancelled' as const,
    count: counts.value.CANCELLED
      ?? visibleOrders.value.filter((o) => o.runtimeStage === 'CANCELLED').length,
  },
])

/** 服务端已按状态/编号/日期/园区筛选后再分页，这里只剔除无法渲染的旧单。 */
const filteredOrders = computed(() => visibleOrders.value)

function stageClass(stage: string): string {
  const classes: Record<string, string> = {
    PENDING: 'pending',
    ASSIGNED: 'assigned',
    HEADING_TO_PICKUP: 'transit',
    LOADING: 'loading',
    HEADING_TO_DROPOFF: 'transit',
    UNLOADING: 'loading',
    RETURNING: 'transit',
    COMPLETED: 'completed',
    FAILED: 'failed',
  }
  return classes[stage] || 'default'
}

function formatTime(dateStr?: string | null): string {
  if (!dateStr) return ''
  const d = new Date(dateStr)
  return d.toLocaleString('zh-CN', {
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  })
}

function goToTracking(orderId: number) {
  persistFilter()
  const order = orders.value.find((item) => item.orderId === orderId)
  const query: Record<string, string> = { orderId: String(orderId) }
  // 历史订单可能属于另一个园区：首次追踪就带上所属园区，避免落到默认园区被判 PARK_SCOPE_DENIED
  const parkId = order?.parkId ?? order?.pickupStation?.parkId
  if (parkId != null) query.parkId = String(parkId)
  router.push({ path: '/mobile/order', query })
}

function clearSearch() {
  keyword.value = ''
  date.value = ''
  activeFilter.value = 'all'
}

/** P2-01：复用旧单取送点。优先用真实坐标；缺坐标时退回站点 ID，由下单页再校验。 */
function reuseEndpoints(order: ParkOrderSnapshot) {
  const pickup = order.pickupStation
  const dropoff = order.dropoffStation
  const query: Record<string, string> = {}
  // 历史可以跨园区：把原单所属园区一起带过去，否则坐标会被默认园区判成范围外。
  if (pickup?.parkId != null) query.reuseParkId = String(pickup.parkId)
  if (
    pickup?.coordLng != null && pickup.coordLat != null
    && dropoff?.coordLng != null && dropoff.coordLat != null
  ) {
    query.reusePickupLng = String(pickup.coordLng)
    query.reusePickupLat = String(pickup.coordLat)
    query.reuseDropoffLng = String(dropoff.coordLng)
    query.reuseDropoffLat = String(dropoff.coordLat)
  } else {
    if (pickup) query.reusePickupStationId = String(pickup.stationId)
    if (dropoff) query.reuseDropoffStationId = String(dropoff.stationId)
  }
  if (Object.keys(query).length === 0) return
  router.push({ path: '/mobile/order', query })
}

async function fetchOrders(reset: boolean) {
  if (reset) {
    loading.value = true
    loadError.value = ''
  } else {
    loadingMore.value = true
  }
  const targetPage = reset ? 1 : pageNo.value + 1
  try {
    const response = await getMyParkOrders({
      clientId,
      statusGroup: activeFilter.value.toUpperCase(),
      keyword: keyword.value.trim() || undefined,
      date: date.value || undefined,
      pageNo: targetPage,
      pageSize: PAGE_SIZE,
    })
    const page = response.data
    const records = page?.records ?? []
    if (page?.counts) counts.value = page.counts
    if (reset) {
      orders.value = records
    } else {
      const seen = new Set(orders.value.map((order) => order.orderId))
      orders.value = [...orders.value, ...records.filter((order) => !seen.has(order.orderId))]
    }
    pageNo.value = targetPage
    total.value = page?.total ?? orders.value.length
    loadError.value = ''
  } catch (err) {
    // 读取失败和空列表必须长得不一样：失败时保留重试入口，不伪装成"暂无订单"。
    loadError.value = err instanceof Error && err.message ? err.message : '订单读取失败'
    if (reset) {
      orders.value = []
      total.value = 0
    }
  } finally {
    loading.value = false
    loadingMore.value = false
  }
}

function loadMore() {
  if (loadingMore.value || loading.value || orders.value.length >= total.value) return
  void fetchOrders(false)
}

async function refresh() {
  await fetchOrders(true)
}

watch([activeFilter, keyword, date], () => {
  persistFilter(0)
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    searchTimer = null
    void fetchOrders(true)
  }, 250)
})

onMounted(async () => {
  await fetchOrders(true)
  await nextTick()
  if (savedFilter.scrollY && savedFilter.scrollY > 0) {
    window.scrollTo(0, savedFilter.scrollY)
  }
})
</script>

<style scoped lang="less">
.mobile-orders-page {
  --mobile-page: #f5f7f8;
  --mobile-surface: #ffffff;
  --mobile-border: #dbe1e5;
  --mobile-text: #172027;
  --mobile-secondary: #5f6c76;
  --mobile-tertiary: #7f8a92;
  --mobile-chip: #edf0f2;
  min-height: 100vh;
  min-height: 100dvh;
  background: var(--mobile-page);
  color: var(--mobile-text);
  font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', 'Helvetica Neue', sans-serif;
  padding-bottom: calc(72px + env(safe-area-inset-bottom, 0px));
}

.orders-header {
  position: sticky;
  top: 0;
  z-index: var(--fsd-z-sticky);
  padding: calc(var(--fsd-space-3) + env(safe-area-inset-top, 0px)) var(--fsd-space-4) 0;
  background: var(--mobile-surface);
  border-bottom: 1px solid var(--mobile-border);
}

.header-top {
  display: flex;
  align-items: center;
  justify-content: space-between;

  h1 {
    margin: 0;
    color: var(--mobile-text);
    font-size: var(--fsd-text-xl);
    font-weight: var(--fsd-font-semibold);
    letter-spacing: var(--fsd-tracking-tight);
  }
}

.refresh-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  width: var(--fsd-touch-target-min);
  height: var(--fsd-touch-target-min);
  border: 1px solid var(--mobile-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--mobile-surface);
  color: var(--mobile-secondary);
  cursor: pointer;
  transition:
    background-color var(--fsd-transition-base),
    border-color var(--fsd-transition-base),
    color var(--fsd-transition-base);

  &:hover,
  &:focus-visible {
    border-color: var(--fsd-border-active);
    background: var(--fsd-bg-hover);
    color: var(--fsd-accent-strong);
  }

  &:focus-visible {
    outline: 2px solid var(--fsd-accent-strong);
    outline-offset: 2px;
  }

  &.refreshing {
    opacity: 0.56;
  }
}

.order-search {
  display: flex;
  gap: var(--fsd-space-2);
  margin-top: var(--fsd-space-2);
}

.search-input,
.date-input {
  min-width: 0;
  min-height: 36px;
  padding: 6px 10px;
  border: 1px solid var(--mobile-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--mobile-surface);
  color: var(--mobile-text);
  font-size: var(--fsd-text-sm);
}

.search-input {
  flex: 1;
}

.date-input {
  width: 136px;
}

.clear-search {
  min-height: 36px;
  padding: 0 10px;
  border: 1px solid var(--mobile-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--mobile-surface);
  color: var(--mobile-secondary);
  font-size: var(--fsd-text-sm);
  cursor: pointer;
}

.filter-tabs {
  display: flex;
  gap: var(--fsd-space-2);
  margin-top: var(--fsd-space-2);
  padding-bottom: var(--fsd-space-3);
  overflow-x: auto;
  -webkit-overflow-scrolling: touch;
  &::-webkit-scrollbar {
    display: none;
  }
}

.filter-tab {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: var(--fsd-space-1);
  min-height: var(--fsd-touch-target-min);
  padding: 6px 12px;
  border: 1px solid var(--mobile-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--mobile-surface);
  color: var(--mobile-secondary);
  font-size: var(--fsd-text-sm);
  font-weight: var(--fsd-font-medium);
  cursor: pointer;
  white-space: nowrap;
  transition:
    background-color var(--fsd-transition-base),
    border-color var(--fsd-transition-base),
    color var(--fsd-transition-base);

  &.filter-active {
    border-color: var(--fsd-accent-border);
    background: var(--fsd-accent-selected);
    color: var(--fsd-accent-strong);
    font-weight: var(--fsd-font-semibold);
  }
}

.filter-count {
  padding: 1px 5px;
  border-radius: var(--fsd-radius-sm);
  background: var(--mobile-chip);
  font-size: 10px;
  font-weight: var(--fsd-font-semibold);

  .filter-active & {
    background: var(--fsd-action-primary);
    color: var(--fsd-text-on-action);
  }
}

.orders-main {
  width: min(100%, var(--fsd-mobile-max-width));
  margin: 0 auto;
  padding: var(--fsd-space-4);
}

.loading-state,
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 60px var(--fsd-space-4);
  text-align: center;
}

.loading-spinner {
  width: 32px;
  height: 32px;
  margin-bottom: var(--fsd-space-3);
  border: 2px solid var(--mobile-border);
  border-top-color: var(--fsd-accent);
  border-radius: var(--fsd-radius-full);
}

.empty-icon {
  margin-bottom: var(--fsd-space-3);
  color: var(--mobile-tertiary);
}

.empty-title {
  margin: 0;
  color: var(--mobile-text);
  font-size: var(--fsd-text-md);
  font-weight: var(--fsd-font-semibold);
}

.empty-hint {
  margin: var(--fsd-space-1) 0 var(--fsd-space-4);
  color: var(--mobile-secondary);
  font-size: var(--fsd-text-sm);
}

.empty-cta {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-height: var(--fsd-touch-target-min);
  padding: 9px var(--fsd-space-4);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-action-primary);
  color: var(--fsd-text-on-action);
  font-size: var(--fsd-text-sm);
  font-weight: var(--fsd-font-semibold);
  text-decoration: none;
}

.orders-list {
  display: flex;
  flex-direction: column;
  border-top: 1px solid var(--mobile-border);
}

.order-card {
  min-height: var(--fsd-touch-target-min);
  padding: var(--fsd-space-3) 0;
  border: 0;
  border-bottom: 1px solid var(--mobile-border);
  background: transparent;
  cursor: pointer;
  transition: background-color var(--fsd-transition-base);

  &:hover,
  &:active {
    background: var(--fsd-bg-hover);
  }

  &.order-failed {
    padding-left: var(--fsd-space-2);
    border-left: 3px solid var(--fsd-error);
  }
}

.order-card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--fsd-space-2);
  margin-bottom: var(--fsd-space-2);
}

.order-id {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: var(--fsd-space-2);
}

.order-no {
  overflow: hidden;
  color: var(--mobile-text);
  font-family: var(--fsd-font-mono);
  font-size: var(--fsd-text-sm);
  font-weight: var(--fsd-font-semibold);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.order-stage {
  flex: 0 0 auto;
  padding: 3px 8px;
  border-radius: var(--fsd-radius-sm);
  font-size: 11px;
  font-weight: var(--fsd-font-semibold);
  letter-spacing: 0.02em;

  &.stage-pending {
    background: var(--fsd-warning-bg);
    color: var(--fsd-warning);
  }
  &.stage-assigned,
  &.stage-transit {
    background: var(--fsd-accent-selected);
    color: var(--fsd-accent-strong);
  }
  &.stage-loading {
    background: var(--fsd-neutral-bg);
    color: var(--mobile-secondary);
  }
  &.stage-completed {
    background: var(--fsd-success-bg);
    color: var(--fsd-success);
  }
  &.stage-failed {
    background: var(--fsd-error-bg);
    color: var(--fsd-error);
  }
}

.order-route {
  display: flex;
  flex-direction: column;
  gap: 0;
  margin-bottom: var(--fsd-space-2);
}

.route-point {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: var(--fsd-space-2);
  padding: 4px 0;
}

.route-dot {
  width: 8px;
  height: 8px;
  flex-shrink: 0;
  border-radius: var(--fsd-radius-full);
  background: var(--mobile-tertiary);
}

.order-transit .route-pickup .route-dot,
.order-loading .route-pickup .route-dot {
  background: var(--fsd-accent);
}

.order-failed .route-dot-end {
  background: var(--fsd-error);
}

.route-info {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: var(--fsd-space-1);
}

.route-label {
  flex: 0 0 auto;
  color: var(--mobile-tertiary);
  font-size: 11px;
  font-weight: var(--fsd-font-semibold);
}

.route-name {
  overflow: hidden;
  color: var(--mobile-text);
  font-size: var(--fsd-text-sm);
  font-weight: var(--fsd-font-medium);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.route-connector {
  width: 1px;
  height: 16px;
  margin-left: 3px;
  background: var(--mobile-border);
}

.order-card-foot {
  display: flex;
  align-items: center;
  gap: var(--fsd-space-3);
  color: var(--mobile-tertiary);
  font-family: var(--fsd-font-mono);
  font-size: 11px;
}

.order-weight,
.order-vehicle {
  padding: 2px 6px;
  border-radius: var(--fsd-radius-sm);
  background: var(--mobile-chip);
}

.reuse-btn {
  margin-left: auto;
  min-height: 28px;
  padding: 2px 8px;
  border: 1px solid var(--mobile-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--mobile-surface);
  color: var(--fsd-accent-strong);
  font-size: 11px;
  font-weight: var(--fsd-font-semibold);
  cursor: pointer;
}

.load-more {
  padding: var(--fsd-space-3) 0;

  button {
    width: 100%;
    min-height: var(--fsd-touch-target-min);
    border: 1px solid var(--mobile-border);
    border-radius: var(--fsd-radius-sm);
    background: var(--mobile-surface);
    color: var(--mobile-secondary);
    cursor: pointer;
  }

  button:disabled {
    opacity: 0.6;
    cursor: wait;
  }
}

.list-end {
  margin: var(--fsd-space-3) 0 0;
  color: var(--mobile-tertiary);
  font-size: 11px;
  text-align: center;
}

button.empty-cta {
  border: 0;
  cursor: pointer;
}
</style>
