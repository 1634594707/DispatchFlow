<template>
  <PageContainer title="地图发布版本" subtitle="发布、预览与回滚园区地图；内容摘要随路段/方向/门点变化">
    <template #actions>
      <a-select
        v-model:value="parkId"
        :options="parkOptions"
        placeholder="选择园区"
        style="width: 200px"
        @change="loadAll"
      />
      <a-button :loading="loading" @click="loadAll">刷新</a-button>
    </template>

    <a-alert
      v-if="state && !state.published"
      type="warning"
      show-icon
      message="该园区尚未发布地图版本"
      :description="state.reasonMessage || '发布首版后再打开受理闸门（fsd.park.map-release.enforce）'"
      style="margin-bottom: 16px"
    />

    <a-row :gutter="16">
      <a-col :span="12">
        <a-card title="当前生效版本" size="small">
          <a-descriptions :column="1" size="small">
            <a-descriptions-item label="发布号">{{ state?.versionCode || '—' }}</a-descriptions-item>
            <a-descriptions-item label="内容摘要">
              <code>{{ state?.digest?.slice(0, 16) || '—' }}</code>
            </a-descriptions-item>
            <a-descriptions-item label="发布时间">{{ formatTime(state?.publishedAt) }}</a-descriptions-item>
            <a-descriptions-item label="受理状态">
              <span :class="state?.published ? 'ok' : 'bad'">
                {{ state?.published ? '已发布' : '未发布' }}
              </span>
            </a-descriptions-item>
          </a-descriptions>
        </a-card>
      </a-col>
      <a-col :span="12">
        <a-card title="发布前预览（只读）" size="small">
          <a-descriptions :column="1" size="small">
            <a-descriptions-item label="当前数据摘要">
              <code>{{ preview?.sha256?.slice(0, 16) || '—' }}</code>
            </a-descriptions-item>
            <a-descriptions-item label="节点 / 路段">
              {{ preview ? `${preview.nodeCount} / ${preview.segmentCount}` : '—' }}
            </a-descriptions-item>
            <a-descriptions-item label="围栏 / 站点">
              {{ preview ? `${preview.geofenceCount} / ${preview.stationCount}` : '—' }}
            </a-descriptions-item>
            <a-descriptions-item label="桩 / 柜">
              {{ preview ? `${preview.chargingPileCount} / ${preview.swapCabinetCount}` : '—' }}
            </a-descriptions-item>
          </a-descriptions>
          <a-button block style="margin-top: 12px" :loading="previewing" @click="loadPreview">
            重算摘要
          </a-button>
        </a-card>
      </a-col>
    </a-row>

    <a-card title="发布当前地图" size="small" style="margin-top: 16px">
      <a-form layout="inline">
        <a-form-item label="版本名称">
          <a-input v-model:value="label" placeholder="如：摘除高德几何后近场基线" style="width: 280px" />
        </a-form-item>
        <a-form-item label="备注">
          <a-input v-model:value="remark" placeholder="变更原因、影响范围" style="width: 280px" />
        </a-form-item>
        <a-form-item>
          <a-button type="primary" :loading="publishing" :disabled="!parkId" @click="doPublish">
            发布并生效
          </a-button>
        </a-form-item>
        <a-form-item>
          <a-button danger :loading="rollingBack" :disabled="!parkId || !state?.published" @click="doRollback">
            回滚到上一版
          </a-button>
        </a-form-item>
      </a-form>
      <p class="hint">
        内容未变时发布是幂等的：不会新建版本，直接返回当前生效版本。回滚按发布时间取紧邻的上一版；
        发布与回滚都会让图缓存立即失效。
      </p>
    </a-card>

    <a-card title="历史版本" size="small" style="margin-top: 16px">
      <a-table
        :columns="columns"
        :data-source="history"
        :loading="loading"
        row-key="id"
        :pagination="false"
        size="small"
      >
        <template #bodyCell="{ column, record }">
          <template v-if="column.key === 'counts'">
            {{ record.roadNodeCount }} / {{ record.roadSegmentCount }}
          </template>
          <template v-if="column.key === 'digest'">
            <code>{{ String(record.checksum || '').slice(0, 16) || '—' }}</code>
          </template>
          <template v-if="column.key === 'active'">
            <a-tag :color="record.isActive === 1 ? 'green' : 'default'">
              {{ record.isActive === 1 ? '生效' : '历史' }}
            </a-tag>
          </template>
          <template v-if="column.key === 'publishedAt'">
            {{ formatTime(record.publishedAt) }}
          </template>
        </template>
      </a-table>
    </a-card>
  </PageContainer>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { message, Modal } from 'ant-design-vue'
import PageContainer from '@/components/common/PageContainer.vue'
import { useParkOptions } from '@/composables/useParkOptions'
import * as api from '@/api/mapRelease'
import type {
  MapDigestPreview,
  MapReleaseHistoryItem,
  MapReleaseState,
} from '@/api/mapRelease'

const { parkOptions } = useParkOptions()
const parkId = ref<number | undefined>(undefined)
const state = ref<MapReleaseState | null>(null)
const preview = ref<MapDigestPreview | null>(null)
const history = ref<MapReleaseHistoryItem[]>([])
const label = ref('')
const remark = ref('')
const loading = ref(false)
const previewing = ref(false)
const publishing = ref(false)
const rollingBack = ref(false)

const columns = [
  { title: '发布号', dataIndex: 'versionCode', key: 'versionCode' },
  { title: '名称', dataIndex: 'versionLabel', key: 'versionLabel' },
  { title: '摘要', key: 'digest' },
  { title: '节点 / 路段', key: 'counts' },
  { title: '发布时间', key: 'publishedAt' },
  { title: '发布人', dataIndex: 'publishedBy', key: 'publishedBy' },
  { title: '状态', key: 'active' },
]

function formatTime(value?: string | null) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 19)
}

async function loadAll() {
  if (!parkId.value) return
  loading.value = true
  try {
    const [s, h] = await Promise.all([
      api.getMapReleaseState(parkId.value),
      api.listMapReleaseHistory(parkId.value),
    ])
    state.value = s.data ?? null
    history.value = h.data ?? []
    await loadPreview()
  } finally {
    loading.value = false
  }
}

async function loadPreview() {
  if (!parkId.value) return
  previewing.value = true
  try {
    const res = await api.previewMapRelease(parkId.value)
    preview.value = res.data ?? null
  } finally {
    previewing.value = false
  }
}

async function doPublish() {
  if (!parkId.value) return
  publishing.value = true
  try {
    const res = await api.publishMapRelease(parkId.value, label.value || undefined, remark.value || undefined)
    message.success(res.data?.created ? `已发布 ${res.data.versionCode}` : '内容未变，沿用当前版本')
    await loadAll()
  } finally {
    publishing.value = false
  }
}

function doRollback() {
  if (!parkId.value) return
  Modal.confirm({
    title: '回滚到上一版？',
    content: '当前生效版本会退回历史状态，图缓存立即失效；在途任务请让调度先确认受影响路段。',
    okText: '确认回滚',
    okType: 'danger',
    cancelText: '取消',
    onOk: async () => {
      rollingBack.value = true
      try {
        const res = await api.rollbackMapRelease(parkId.value!)
        message.success(`已回滚到 ${res.data?.versionCode || '上一版'}`)
        await loadAll()
      } finally {
        rollingBack.value = false
      }
    },
  })
}

// parkOptions 由 composable 在 onMounted 里异步加载，这里等它到位再选默认园区并拉数据。
watch(
  parkOptions,
  (options) => {
    if (!parkId.value && options.length) {
      parkId.value = Number(options[0].value)
      loadAll()
    }
  },
  { immediate: true },
)
</script>

<style scoped>
.ok { color: var(--fsd-success); }
.bad { color: var(--fsd-error); }
.hint { color: var(--fsd-text-tertiary); font-size: 12px; margin: 12px 0 0; }
code { font-family: monospace; }
</style>
