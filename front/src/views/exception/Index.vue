<template>
  <PageContainer title="异常任务" subtitle="管理所有调度异常">
    <template #actions>
      <a-button @click="handleRefresh"> <ReloadOutlined /> 刷新 </a-button>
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
      <a-divider type="vertical" />
      <a-button v-if="authStore.canWrite && selectedRowKeys.length > 0" :loading="batchResolveLoading" type="primary" @click="handleBatchClose">
        批量关闭 ({{ selectedRowKeys.length }})
      </a-button>
    </template>

    <a-alert v-if="batchSummary" :type="batchIssues ? 'warning' : 'success'" show-icon
      :message="batchSummary" :description="batchIssues || undefined" closable @close="batchSummary = ''" />
    <QueryToolbar
      title="筛选条件"
      :result-summary="`共 ${store.total} 条结果`"
      :active-chips="activeFilterChips"
      @remove="removeFilterChip"
      @clear="handleReset"
    >
      <a-select
        v-model:value="queryForm.exceptionType"
        placeholder="异常类型"
        allow-clear
        style="width: 180px"
      >
        <a-select-option v-for="(cfg, key) in exceptionTypeMap" :key="key" :value="key">
          {{ cfg.label }}
        </a-select-option>
      </a-select>
      <a-select
        v-model:value="queryForm.exceptionStatus"
        placeholder="处理状态"
        allow-clear
        style="width: 140px"
      >
        <a-select-option v-for="(cfg, key) in exceptionStatusMap" :key="key" :value="key">
          {{ cfg.label }}
        </a-select-option>
      </a-select>
      <a-input-number
        v-model:value="queryForm.orderId"
        placeholder="订单ID"
        style="width: 140px"
        :min="1"
      />
      <a-input-number
        v-model:value="queryForm.vehicleId"
        placeholder="车辆ID"
        style="width: 140px"
        :min="1"
      />
      <a-input v-model:value="queryForm.date" type="date" placeholder="日期" allow-clear style="width: 150px" />
      <a-button type="primary" @click="handleSearch"> <SearchOutlined /> 查询 </a-button>
      <a-button @click="handleReset">重置</a-button>
    </QueryToolbar>

    <!-- V9-UI3: Skeleton screen for initial load -->
    <SkeletonLoader v-if="store.loading && store.list.length === 0" variant="table" :rows="6" />
    <a-table
      v-else
      :columns="columns"
      :data-source="store.list"
      :loading="store.loading"
      :pagination="pagination"
      row-key="id"
      size="middle"
      :row-selection="{
        selectedRowKeys,
        getCheckboxProps: (row: ExceptionAdminListItem) => ({
          disabled: batchResolveLoading || !authStore.canWrite || row.exceptionStatus !== 'OPEN',
        }),
        onChange: onSelectionChange,
        selections: [
          { key: 'all', text: '全选' },
          { key: 'none', text: '取消全选' },
        ],
      }"
      :scroll="{ x: 'max-content' }"
      @change="handleTableChange"
    >
      <template #bodyCell="{ column, record }">
        <template v-if="column.dataIndex === 'exceptionType'">
          <span class="exception-type-cell">
            <ExclamationCircleOutlined style="color: var(--fsd-error)" />
            {{ getExceptionLabel(record.exceptionType) }}
          </span>
        </template>
        <template v-else-if="column.dataIndex === 'taskId'">
          <router-link v-if="record.taskId" :to="`/tasks/${record.taskId}`" class="link-cell">
            {{ record.taskId }}
          </router-link>
          <span v-else class="text-secondary">无</span>
        </template>
        <template v-else-if="column.dataIndex === 'exceptionMsg'">
          <a-tooltip :title="record.exceptionMsg">
            <span class="msg-truncate">{{ record.exceptionMsg }}</span>
          </a-tooltip>
        </template>
        <template v-else-if="column.dataIndex === 'aggCount'">
          <a-tag v-if="record.aggCount && record.aggCount > 1" class="aggregate-warning"
            >x{{ record.aggCount }}</a-tag
          >
          <span v-else>-</span>
        </template>
        <template v-else-if="column.dataIndex === 'occurTime'">
          <span class="mono-text">{{ formatTime(record.occurTime) }}</span>
        </template>
        <template v-else-if="column.dataIndex === 'exceptionStatus'">
          <StatusBadge :status="record.exceptionStatus" type="exception" />
        </template>
        <template v-else-if="column.dataIndex === 'resolverId'">
          {{ record.resolverId || '-' }}
        </template>
        <template v-else-if="column.dataIndex === 'action'">
          <div class="action-cell">
            <a-button
              v-if="authStore.canWrite && record.exceptionStatus === 'OPEN'"
              type="link"
              size="small"
              @click="openResolveDrawer(record as ExceptionAdminListItem)"
            >
              处理
            </a-button>
            <a-button
              v-if="record.taskId"
              type="link"
              size="small"
              @click="router.push(`/tasks/${record.taskId}`)"
            >
              查看任务
            </a-button>
            <span v-else size="small" class="text-secondary">无关联任务</span>
          </div>
        </template>
      </template>
    </a-table>

    <a-drawer v-model:open="drawerVisible" title="处理异常" :width="600" placement="right">
      <template v-if="currentException">
        <div class="drawer-section">
          <h4 class="section-title">异常信息</h4>
          <a-descriptions :column="1" size="small" bordered>
            <a-descriptions-item label="异常类型">
              <ExclamationCircleOutlined style="color: var(--fsd-error); margin-right: 4px" />
              {{ getExceptionLabel(currentException.exceptionType) }}
            </a-descriptions-item>
            <a-descriptions-item label="关联任务">
              <router-link
                v-if="currentException.taskId"
                :to="`/tasks/${currentException.taskId}`"
                class="link"
                @click="drawerVisible = false"
              >
                任务#{{ currentException.taskId }}
              </router-link>
              <span v-else class="text-secondary">无关联任务</span>
            </a-descriptions-item>
            <a-descriptions-item label="发生时间">
              {{ formatTime(currentException.occurTime) }}
            </a-descriptions-item>
            <a-descriptions-item label="异常详情">
              {{ currentException.exceptionMsg }}
            </a-descriptions-item>
          </a-descriptions>
        </div>

        <a-divider />

        <div class="drawer-section">
          <h4 class="section-title">处理操作</h4>
          <a-form layout="vertical">
            <a-form-item label="处理结果" required>
              <a-radio-group v-model:value="resolveForm.action">
                <a-radio :disabled="!currentException?.taskId" value="REASSIGN">
                  <span>重新派单</span>
                  <a-tooltip v-if="!currentException?.taskId" title="无关联任务，无法重新派单">
                    <InfoCircleOutlined class="form-hint-icon" />
                  </a-tooltip>
                </a-radio>
                <a-radio value="CLOSE">关闭异常</a-radio>
                <a-radio :disabled="!currentException?.taskId" value="MARK_FAILED">
                  <span>标记失败</span>
                  <a-tooltip v-if="!currentException?.taskId" title="无关联任务">
                    <InfoCircleOutlined class="form-hint-icon" />
                  </a-tooltip>
                </a-radio>
              </a-radio-group>
            </a-form-item>

            <a-form-item v-if="resolveForm.action === 'REASSIGN'" label="选择车辆">
              <a-select
                v-model:value="resolveForm.vehicleId"
                :loading="loadingVehicles"
                :options="reassignVehicleOptions"
                placeholder="请选择在线空闲车辆"
              />
            </a-form-item>

            <a-form-item label="处理说明" required>
              <a-textarea
                v-model:value="resolveForm.remark"
                placeholder="请描述处理方案（至少10个字符）"
                :rows="4"
              />
            </a-form-item>

            <a-form-item>
              <a-button type="primary" :loading="resolveLoading" @click="handleResolve">
                提交处理
              </a-button>
            </a-form-item>
          </a-form>
        </div>
      </template>
    </a-drawer>
  </PageContainer>
</template>

<script setup lang="ts">
import { ref, reactive, computed, onMounted, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { message } from 'ant-design-vue'
import type { Key } from 'ant-design-vue/es/_util/type'
import {
  ReloadOutlined,
  SearchOutlined,
  ExclamationCircleOutlined,
  DownloadOutlined,
  InfoCircleOutlined,
} from '@ant-design/icons-vue'
import PageContainer from '@/components/common/PageContainer.vue'
import QueryToolbar from '@/components/common/QueryToolbar.vue'
import type { FilterChip } from '@/components/common/QueryToolbar.vue'
import SkeletonLoader from '@/components/common/SkeletonLoader.vue'
import StatusBadge from '@/components/common/StatusBadge.vue'
import { useExceptionStore } from '@/stores/exception'
import { getVehicleList } from '@/api/vehicle'
import { getExceptionById } from '@/api/exception'
import { buildCsv, downloadAnalyticsFile, downloadCsvText, getAnalyticsExportUrl } from '@/api/analytics'
import { useParkScopeStore } from '@/stores/parkScope'
import { useAuthStore } from '@/stores/auth'
import { exceptionTypeMap, exceptionStatusMap, enumLabel } from '@/constants/statusMap'
import { DispatchStatus, OnlineStatus } from '@/constants/enums'
import type { ExceptionStatus, ExceptionType } from '@/constants/enums'
import { DEFAULT_PAGE_SIZE } from '@/config'
import dayjs from 'dayjs'
import type { ExceptionAdminListItem, ResolveExceptionAction } from '@/types/exception'
import type { VehicleAdminListItem } from '@/types/vehicle'

const router = useRouter()
const route = useRoute()
const store = useExceptionStore()
const parkScope = useParkScopeStore()
const authStore = useAuthStore()

const queryForm = reactive({
  exceptionType: undefined as string | undefined,
  exceptionStatus: undefined as ExceptionStatus | undefined,
  orderId: undefined as number | undefined,
  vehicleId: undefined as number | undefined,
  date: '',
})

const activeFilterChips = computed((): FilterChip[] => {
  const chips: FilterChip[] = []
  if (queryForm.exceptionType) {
    chips.push({
      key: 'exceptionType',
      label: `类型：${getExceptionLabel(queryForm.exceptionType)}`,
    })
  }
  if (queryForm.exceptionStatus) {
    chips.push({
      key: 'exceptionStatus',
      label: `状态：${enumLabel(exceptionStatusMap, queryForm.exceptionStatus, '异常状态')}`,
    })
  }
  if (queryForm.orderId) chips.push({ key: 'orderId', label: `订单：${queryForm.orderId}` })
  if (queryForm.vehicleId) chips.push({ key: 'vehicleId', label: `车辆：${queryForm.vehicleId}` })
  if (queryForm.date) chips.push({ key: 'date', label: `日期：${queryForm.date}` })
  return chips
})

const pageNo = ref(1)
const pageSize = ref(DEFAULT_PAGE_SIZE)

const columns = [
  { title: '异常ID', dataIndex: 'id', width: 80 },
  { title: '异常类型', dataIndex: 'exceptionType', width: 160 },
  { title: '关联任务', dataIndex: 'taskId', width: 100 },
  { title: '异常信息', dataIndex: 'exceptionMsg', width: 250, ellipsis: true },
  { title: '聚合次数', dataIndex: 'aggCount', width: 80 },
  { title: '发生时间', dataIndex: 'occurTime', width: 180 },
  { title: '处理状态', dataIndex: 'exceptionStatus', width: 100 },
  { title: '处理人', dataIndex: 'resolverId', width: 100 },
  { title: '处理时间', dataIndex: 'resolvedTime', width: 180, customRender: ({ text }: { text: string }) => text ? formatTime(text) : '-' },
  { title: '处理说明', dataIndex: 'resolveRemark', width: 220, ellipsis: true },
  { title: '操作', dataIndex: 'action', width: 160, fixed: 'right' as const },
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

function getExceptionLabel(type: string) {
  return enumLabel(exceptionTypeMap, type, '异常类型')
}

function formatTime(t: string) {
  return dayjs(t).format('YYYY-MM-DD HH:mm:ss')
}

function fetchData() {
  store
    .fetchList({
      ...queryForm,
      exceptionType: queryForm.exceptionType as ExceptionType | undefined,
      parkId: parkScope.selectedParkId,
      pageNo: pageNo.value,
      pageSize: pageSize.value,
    })
    .then(() => openRouteException())
}

function removeFilterChip(key: string) {
  if (key === 'exceptionType') queryForm.exceptionType = undefined
  if (key === 'exceptionStatus') queryForm.exceptionStatus = undefined
  if (key === 'orderId') queryForm.orderId = undefined
  if (key === 'vehicleId') queryForm.vehicleId = undefined
  if (key === 'date') queryForm.date = ''
  handleSearch()
}

function handleSearch() {
  pageNo.value = 1
  fetchData()
}

function handleReset() {
  queryForm.exceptionType = undefined
  queryForm.exceptionStatus = undefined
  queryForm.orderId = undefined
  queryForm.vehicleId = undefined
  queryForm.date = ''
  pageNo.value = 1
  fetchData()
}

function handleRefresh() {
  fetchData()
}

async function handleExport(info: { key: unknown }) {
  try {
    if (String(info.key) === 'page') {
      const csv = buildCsv(
        ['exceptionType', 'status', 'occurTime', 'resolvedTime'],
        store.list.map((item) => [
          item.exceptionType, item.exceptionStatus, item.occurTime, item.resolvedTime,
        ]),
      )
      downloadCsvText(csv, `exceptions-page-${pageNo.value}.csv`)
    } else {
      await downloadAnalyticsFile(
        getAnalyticsExportUrl('exceptions', 'week', parkScope.selectedParkId, {
          status: queryForm.exceptionStatus,
          date: queryForm.date || undefined,
        }),
        `exceptions-${queryForm.date || 'filtered'}.csv`,
      )
    }
    message.success('异常导出已开始')
  } catch (err) {
    message.error(err instanceof Error && err.message ? err.message : '异常导出失败，请重试')
  }
}

function handleTableChange(pag: any) {
  pageNo.value = pag.current
  pageSize.value = pag.pageSize
  fetchData()
}

const drawerVisible = ref(false)
const resolveLoading = ref(false)
const currentException = ref<ExceptionAdminListItem | null>(null)
const availableVehicles = ref<VehicleAdminListItem[]>([])
const loadingVehicles = ref(false)
const reassignVehicleOptions = computed(() =>
  availableVehicles.value.map((vehicle) => ({
    value: vehicle.vehicleId,
    label: vehicle.vehicleCode + '（在线·空闲）',
  })),
)
const resolveForm = reactive<{
  action: ResolveExceptionAction
  remark: string
  vehicleId: number | undefined
}>({
  action: 'CLOSE',
  remark: '',
  vehicleId: undefined,
})

const selectedRowKeys = ref<number[]>([])
const batchResolveLoading = ref(false)
const batchSummary = ref('')
const batchIssues = ref('')

function onSelectionChange(keys: Key[]) {
  selectedRowKeys.value = keys as number[]
}

async function loadAvailableVehicles() {
  loadingVehicles.value = true
  availableVehicles.value = []
  try {
    const response = await getVehicleList(parkScope.selectedParkId ?? undefined)
    availableVehicles.value = (response.data || []).filter(
      (vehicle) =>
        vehicle.onlineStatus === OnlineStatus.ONLINE && vehicle.dispatchStatus === DispatchStatus.IDLE,
    )
  } catch {
    // The request interceptor surfaces the API error; no stale vehicle options remain selectable.
  } finally {
    loadingVehicles.value = false
  }
}

/**
 * 处置人必须是真实登录身份。§7.2：这里以前两处写死 `u1001` / `管理员`，
 * 于是异常台账里"谁处置的"整列是假数据 —— 后端只校验非空、不校验来源，所以只能由前端保证。
 */
function resolverIdentity(): { resolverId: string; resolverName: string } | null {
  const resolverId = authStore.user?.username
  if (!resolverId) return null
  return { resolverId, resolverName: authStore.displayName }
}

async function handleBatchClose() {
  if (!selectedRowKeys.value.length || batchResolveLoading.value) return
  const version = parkScope.scopeVersion
  const resolver = resolverIdentity()
  if (!resolver) {
    message.error('未获取到登录身份，无法记录处置人，请重新登录后再试')
    return
  }
  const confirmed = await window.confirm(
    `确定要批量关闭 ${selectedRowKeys.value.length} 个异常吗？`,
  )
  if (!confirmed || version !== parkScope.scopeVersion) return
  batchResolveLoading.value = true
  try {
    const result = await store.handleBatchResolve([...selectedRowKeys.value], {
      ...resolver,
      action: 'CLOSE',
      remark: '批量关闭异常',
    })
    if (version !== parkScope.scopeVersion) return
    const already = result.items.filter(item => item.status === 'ALREADY_RESOLVED')
    const issues = result.items.filter(item => !['CLOSED', 'ALREADY_RESOLVED'].includes(item.status))
    batchSummary.value = `关闭 ${result.successCount} 条，已处理 ${already.length} 条`
    batchIssues.value = issues.map(item => `#${item.exceptionId} ${item.message}`).join('，')
    selectedRowKeys.value = issues.filter(item => item.status === 'FAILED').map(item => item.exceptionId)
    fetchData()
    store.fetchOpenCount()
  } catch {
    // handled by interceptor
  } finally {
    batchResolveLoading.value = false
  }
}

function openResolveDrawer(record: ExceptionAdminListItem) {
  currentException.value = record
  resolveForm.action = 'CLOSE'
  resolveForm.remark = ''
  resolveForm.vehicleId = undefined
  drawerVisible.value = true
  if (record.taskId) void loadAvailableVehicles()
}

/** 已经处理过（打开或给出状态说明）的深链异常，避免每次列表刷新都重复提示。 */
let handledRouteExceptionId: number | null = null

function openExceptionOrExplain(record: ExceptionAdminListItem) {
  if (record.exceptionStatus !== 'OPEN') {
    const state = record.exceptionStatus === 'RESOLVED' ? '已关闭' : `状态为 ${record.exceptionStatus}`
    message.info(`该异常${state}，无法继续处置`)
    return
  }
  openResolveDrawer(record)
}

function errorCodeOf(error: unknown): string | null {
  if (!error || typeof error !== 'object') return null
  const candidate = error as { code?: string; response?: { data?: { code?: string } } }
  return candidate.response?.data?.code ?? candidate.code ?? null
}

/**
 * P0-03：从工作台/通知面板深链到指定异常。
 *
 * 先看当前页；不在当前页时按 ID 直接读取，能定位第二页及之后的记录。
 * 关闭、删除、跨园区三种情况都要给出具体状态，不能静默什么都不发生。
 */
async function openRouteException() {
  const exceptionId = Number(route.query.exceptionId)
  if (!exceptionId || currentException.value?.id === exceptionId) return
  if (handledRouteExceptionId === exceptionId) return

  const item = store.list.find((record) => record.id === exceptionId)
  if (item) {
    handledRouteExceptionId = exceptionId
    openExceptionOrExplain(item)
    return
  }
  try {
    const response = await getExceptionById(exceptionId, parkScope.selectedParkId)
    handledRouteExceptionId = exceptionId
    if (response.data) openExceptionOrExplain(response.data)
  } catch (error) {
    const code = errorCodeOf(error)
    if (code === 'DISPATCH_EXCEPTION_NOT_FOUND') {
      handledRouteExceptionId = exceptionId
      message.warning('该异常记录不存在或已删除，无法打开')
    } else if (code === 'PARK_SCOPE_DENIED') {
      handledRouteExceptionId = exceptionId
      message.warning('该异常不属于当前园区，请切换园区后再试')
    } else {
      message.error('异常记录读取失败，请稍后重试')
    }
  }
}

async function handleResolve() {
  if (!currentException.value) return
  if (
    resolveForm.action === 'REASSIGN' &&
    !availableVehicles.value.some((vehicle) => vehicle.vehicleId === resolveForm.vehicleId)
  ) {
    message.warning('请选择当前在线空闲车辆')
    return
  }
  if (resolveForm.remark.length < 10) {
    message.warning('处理说明至少10个字符')
    return
  }
  const resolver = resolverIdentity()
  if (!resolver) {
    message.error('未获取到登录身份，无法记录处置人，请重新登录后再试')
    return
  }
  resolveLoading.value = true
  try {
    await store.handleResolve(currentException.value.id, {
      ...resolver,
      action: resolveForm.action,
      remark: resolveForm.remark,
      vehicleId: resolveForm.action === 'REASSIGN' ? resolveForm.vehicleId : undefined,
    })
    message.success('异常已处理')
    drawerVisible.value = false
    fetchData()
    store.fetchOpenCount()
  } catch {
    // handled by interceptor
  } finally {
    resolveLoading.value = false
  }
}

onMounted(() => {
  const statusParam = route.query.status as string
  if (statusParam === 'OPEN') {
    queryForm.exceptionStatus = 'OPEN' as ExceptionStatus
  }
  const dateParam = (route.query.date || route.query.trendLabel) as string
  if (dateParam) queryForm.date = dateParam
  const parkParam = Number(route.query.parkId)
  if (Number.isFinite(parkParam) && parkParam > 0) parkScope.setParkId(parkParam)
  fetchData()
})

watch(
  () => parkScope.scopeVersion,
  () => {
    pageNo.value = 1
    // 换园区后同一条深链的可见性可能改变，允许重新尝试定位。
    handledRouteExceptionId = null
    fetchData()
  },
)
</script>

<style scoped lang="less">
.form-hint-icon {
  margin-left: var(--fsd-space-1);
  color: var(--fsd-text-tertiary);
}

.aggregate-warning {
  color: var(--fsd-warning);
  border-color: var(--fsd-warning);
  background: var(--fsd-warning-bg);
}

.exception-type-cell {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
}

.link-cell {
  color: var(--fsd-accent);
  font-family: 'JetBrains Mono', monospace;
  font-size: 13px;

  &:hover {
    text-decoration: underline;
  }
}

.link {
  color: var(--fsd-accent);
  font-family: 'JetBrains Mono', monospace;
}

.msg-truncate {
  display: inline-block;
  max-width: 220px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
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
}

.drawer-section {
  .section-title {
    font-size: 14px;
    font-weight: 600;
    color: var(--fsd-text-primary);
    margin: 0 0 12px;
  }
}
</style>
