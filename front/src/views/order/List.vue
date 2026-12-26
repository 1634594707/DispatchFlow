<template>
  <PageContainer title="订单管理" subtitle="管理所有调度订单">
    <template #actions>
      <a-button v-if="authStore.canWrite" type="primary" @click="createModalOpen = true">
        创建短驳订单
      </a-button>
      <a-button @click="handleRefresh"> <ReloadOutlined /> 刷新 </a-button>
    </template>

    <QueryToolbar
      title="筛选条件"
      :result-summary="`共 ${store.total} 条结果`"
      :active-chips="activeFilterChips"
      @remove="removeFilterChip"
      @clear="handleReset"
    >
      <a-select
        v-model:value="queryForm.status"
        placeholder="订单状态"
        allow-clear
        style="width: 160px"
      >
        <a-select-option v-for="(cfg, key) in orderStatusMap" :key="key" :value="key">
          {{ cfg.label }}
        </a-select-option>
      </a-select>
      <a-input
        v-model:value="queryForm.orderNo"
        placeholder="订单编号"
        allow-clear
        style="width: 200px"
      />
      <a-input
        v-model:value="queryForm.date"
        type="date"
        placeholder="日期"
        allow-clear
        style="width: 150px"
      />
      <a-button type="primary" @click="handleSearch"> <SearchOutlined /> 查询 </a-button>
      <a-button @click="handleReset">重置</a-button>
      <template #extra>
        <a-dropdown :disabled="store.total === 0">
          <a-button>
            <DownloadOutlined /> 导出
          </a-button>
          <template #overlay>
            <a-menu @click="handleExport">
              <a-menu-item key="page">导出当前页</a-menu-item>
              <a-menu-item key="filtered">导出筛选结果</a-menu-item>
            </a-menu>
          </template>
        </a-dropdown>
      </template>
    </QueryToolbar>

    <!-- V9-UI3: Skeleton screen for initial load -->
    <SkeletonLoader v-if="store.loading && store.list.length === 0" variant="table" :rows="6" />
    <a-table
      v-else
      :columns="columns"
      :data-source="store.list"
      :loading="store.loading"
      :pagination="pagination"
      row-key="orderId"
      size="middle"
      :scroll="{ x: 'max-content' }"
      @change="handleTableChange"
    >
      <template #emptyText>
        <EmptyState description="暂无订单，可创建短驳订单或调整筛选条件" />
      </template>
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'orderNo'">
          <router-link :to="`/orders/${record.orderId}`" class="link-cell">
            {{ record.orderNo }}
          </router-link>
        </template>
        <template v-else-if="column.dataIndex === 'status'">
          <StatusBadge :status="record.status" type="order" />
        </template>
        <template v-else-if="column.dataIndex === 'priority'">
          <a-tag class="priority-tag" :class="priorityClass(record.priority)">
            {{ record.priority }}
          </a-tag>
        </template>
        <template v-else-if="column.dataIndex === 'dispatchTaskId'">
          <router-link
            v-if="record.dispatchTaskId"
            :to="`/tasks/${record.dispatchTaskId}`"
            class="link-cell"
          >
            {{ record.dispatchTaskId }}
          </router-link>
          <span v-else class="text-muted">-</span>
        </template>
        <template v-else-if="column.dataIndex === 'createdAt'">
          <span class="mono-text">{{ formatTime(record.createdAt) }}</span>
        </template>
        <template v-else-if="column.dataIndex === 'updatedAt'">
          <span class="mono-text">{{ formatTime(record.updatedAt) }}</span>
        </template>
        <template v-else-if="column.dataIndex === 'action'">
          <div class="action-cell">
            <a-button type="link" size="small" @click="router.push(`/orders/${record.orderId}`)">
              查看
            </a-button>
            <a-popconfirm
              v-if="authStore.canWrite && canCancel(record.status)"
              title="确认取消该订单？"
              ok-text="确认"
              cancel-text="取消"
              @confirm="handleCancel(record as OrderAdminListItem)"
            >
              <a-button type="link" size="small" danger>取消</a-button>
            </a-popconfirm>
          </div>
        </template>
      </template>
    </a-table>

    <ParkDeliveryOrderModal
      v-model:open="createModalOpen"
      :park-id="parkScope.selectedParkId"
      @created="handleRefresh"
    />
  </PageContainer>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, onUnmounted, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { message } from 'ant-design-vue'
import { ReloadOutlined, SearchOutlined, DownloadOutlined } from '@ant-design/icons-vue'
import PageContainer from '@/components/common/PageContainer.vue'
import QueryToolbar from '@/components/common/QueryToolbar.vue'
import type { FilterChip } from '@/components/common/QueryToolbar.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import SkeletonLoader from '@/components/common/SkeletonLoader.vue'
import StatusBadge from '@/components/common/StatusBadge.vue'
import ParkDeliveryOrderModal from '@/components/park/ParkDeliveryOrderModal.vue'
import { useOrderStore } from '@/stores/order'
import { useParkScopeStore } from '@/stores/parkScope'
import { useAuthStore } from '@/stores/auth'
import { useRealtimeStore } from '@/stores/realtime'
import { orderStatusMap, enumLabel } from '@/constants/statusMap'
import { OrderStatus } from '@/constants/enums'
import { DEFAULT_PAGE_SIZE } from '@/config'
import { cancelOrder } from '@/api/order'
import { buildCsv, downloadAnalyticsFile, downloadCsvText, getAnalyticsExportUrl } from '@/api/analytics'
import dayjs from 'dayjs'
import type { OrderAdminListItem } from '@/types/order'

const router = useRouter()
const route = useRoute()
const store = useOrderStore()
const parkScope = useParkScopeStore()
const authStore = useAuthStore()
const realtimeStore = useRealtimeStore()

const queryForm = reactive({
  status: undefined as OrderStatus | undefined,
  orderNo: '',
  date: '',
})

const pageNo = ref(1)
const pageSize = ref(DEFAULT_PAGE_SIZE)
const createModalOpen = ref(false)
let stopRealtimeRefresh: (() => void) | null = null

const columns = [
  { title: '订单编号', dataIndex: 'orderNo', width: 220 },
  { title: '状态', dataIndex: 'status', width: 120 },
  { title: '优先级', dataIndex: 'priority', width: 80 },
  { title: '关联任务', dataIndex: 'dispatchTaskId', width: 100 },
  { title: '创建时间', dataIndex: 'createdAt', width: 180 },
  { title: '更新时间', dataIndex: 'updatedAt', width: 180 },
  { title: '操作', dataIndex: 'action', width: 140, fixed: 'right' as const },
]

const pagination = computed(() => ({
  current: pageNo.value,
  pageSize: pageSize.value,
  total: store.total,
  showSizeChanger: true,
  showQuickJumper: true,
  showTotal: (total: number) => `共 ${total} 条`,
  pageSizeOptions: ['10', '20', '50', '100'],
}))

const activeFilterChips = computed((): FilterChip[] => {
  const chips: FilterChip[] = []
  if (queryForm.status) {
    chips.push({
      key: 'status',
      label: `状态：${enumLabel(orderStatusMap, queryForm.status, '订单状态')}`,
    })
  }
  if (queryForm.orderNo.trim()) {
    chips.push({ key: 'orderNo', label: `编号：${queryForm.orderNo.trim()}` })
  }
  if (queryForm.date) {
    chips.push({ key: 'date', label: `日期：${queryForm.date}` })
  }
  return chips
})

function removeFilterChip(key: string) {
  if (key === 'status') queryForm.status = undefined
  if (key === 'orderNo') queryForm.orderNo = ''
  if (key === 'date') queryForm.date = ''
  handleSearch()
}

function priorityClass(priority: string) {
  if (priority === 'P0') return 'priority-tag--error'
  if (priority === 'P1') return 'priority-tag--warning'
  return 'priority-tag--neutral'
}

function canCancel(status: OrderStatus) {
  return [OrderStatus.WAITING_DISPATCH, OrderStatus.DISPATCHED].includes(status)
}

function formatTime(t: string) {
  return dayjs(t).format('YYYY-MM-DD HH:mm:ss')
}

function fetchData() {
  store.fetchList({
    ...queryForm,
    parkId: parkScope.selectedParkId,
    pageNo: pageNo.value,
    pageSize: pageSize.value,
  })
}

function handleSearch() {
  pageNo.value = 1
  fetchData()
}

function handleReset() {
  queryForm.status = undefined
  queryForm.orderNo = ''
  queryForm.date = ''
  pageNo.value = 1
  fetchData()
}

function handleRefresh() {
  fetchData()
}

function handleTableChange(pag: any) {
  pageNo.value = pag.current
  pageSize.value = pag.pageSize
  fetchData()
}

async function handleCancel(record: OrderAdminListItem) {
  try {
    await cancelOrder(record.orderId, '订单列表取消')
    message.success('订单已取消')
    fetchData()
  } catch {
    // handled by interceptor
  }
}

async function handleExport(info: { key: unknown }) {
  try {
    if (String(info.key) === 'page') {
      const csv = buildCsv(
        ['orderNo', 'status', 'priority', 'createdAt'],
        store.list.map((order) => [order.orderNo, order.status, order.priority, order.createdAt]),
      )
      downloadCsvText(csv, `orders-page-${pageNo.value}.csv`)
    } else {
      await downloadAnalyticsFile(
        getAnalyticsExportUrl('orders', 'week', parkScope.selectedParkId, {
          status: queryForm.status,
          orderNo: queryForm.orderNo.trim() || undefined,
          date: queryForm.date || undefined,
        }),
        `orders-${queryForm.date || 'filtered'}.csv`,
      )
    }
    message.success('订单导出已开始')
  } catch (err) {
    message.error(err instanceof Error && err.message ? err.message : '订单导出失败，请重试')
  }
}

onMounted(() => {
  const statusParam = route.query.status as string
  if (statusParam && orderStatusMap[statusParam as OrderStatus]) {
    queryForm.status = statusParam as OrderStatus
  }
  const dateParam = (route.query.date || route.query.dateLabel) as string
  if (dateParam) queryForm.date = dateParam
  const orderNoParam = route.query.orderNo as string
  if (orderNoParam) queryForm.orderNo = orderNoParam
  const parkParam = Number(route.query.parkId)
  if (Number.isFinite(parkParam) && parkParam > 0) parkScope.setParkId(parkParam)
  fetchData()
  stopRealtimeRefresh = realtimeStore.subscribeRefresh(() => {
    if (!store.loading) return fetchData()
  })
})

onUnmounted(() => {
  stopRealtimeRefresh?.()
})

watch(
  () => parkScope.scopeVersion,
  () => {
    pageNo.value = 1
    fetchData()
  },
)
</script>

<style scoped lang="less">
@mobile-break: 768px;

.priority-tag--neutral {
  color: var(--fsd-text-secondary);
  border-color: var(--fsd-border);
  background: var(--fsd-bg-hover);
}

.priority-tag--warning {
  color: var(--fsd-warning);
  border-color: var(--fsd-warning);
  background: var(--fsd-warning-bg);
}

.priority-tag--error {
  color: var(--fsd-error);
  border-color: var(--fsd-error);
  background: var(--fsd-error-bg);
}

.link-cell {
  color: var(--fsd-accent);
  font-family: 'JetBrains Mono', monospace;
  font-size: 13px;

  &:hover {
    text-decoration: underline;
  }
}

.text-muted {
  color: var(--fsd-text-tertiary);
}

.mono-text {
  font-family: 'JetBrains Mono', monospace;
  font-size: 12px;
  color: var(--fsd-text-secondary);
}

.action-cell {
  display: flex;
  align-items: center;
  gap: 0;

  @media (max-width: @mobile-break) {
    flex-direction: column;
    gap: 4px;
  }
}
</style>
