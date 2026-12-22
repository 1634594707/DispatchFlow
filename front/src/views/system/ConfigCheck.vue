<template>
  <PageContainer title="试点配置自检" subtitle="开源地图 · 本地路网 · 移动下单">
    <template #actions>
      <a-button :loading="loading" @click="load"><ReloadOutlined /> 刷新</a-button>
    </template>
    <a-spin :spinning="loading">
      <a-alert
        :type="routeReady ? 'success' : 'warning'" show-icon
        :message="routeReady ? '本地道路配送已就绪' : '本地道路配送待检查'"
        :description="roadHealth?.detail || roadHealthError || '等待本地路网检查…'" />
      <a-descriptions bordered :column="1" class="checks">
        <a-descriptions-item label="地图引擎">{{ mapConfig.provider }}</a-descriptions-item>
        <a-descriptions-item label="瓦片来源">{{ mapConfig.tileUrl || 'OpenStreetMap 公共瓦片' }}</a-descriptions-item>
        <a-descriptions-item label="道路图">{{ roadHealth?.localGraphSegments ?? 0 }} 段可通行道路</a-descriptions-item>
        <a-descriptions-item label="移动下单 API Key">{{ mobileKey ? '已配置' : '移动页可手动输入' }}</a-descriptions-item>
      </a-descriptions>
      <a-card size="small" title="配置指引">
        <ul>
          <li>车辆取货和送货路线由本地道路图规划，包含单行道、道路通行状态与建筑碰撞检查。</li>
          <li>私有化瓦片可通过 <code>VITE_MAP_TILE_URL</code> 和 <code>VITE_MAP_ATTRIBUTION</code> 配置，同源瓦片可使用相对路径。</li>
          <li>业务数据采用 GCJ-02，显示到开源瓦片时转换到 WGS-84，点选后转换回业务坐标。</li>
          <li>移动下单配置 <code>VITE_MOBILE_API_KEY</code> 或在移动页输入有效的下单 Key。</li>
        </ul>
      </a-card>
    </a-spin>
  </PageContainer>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ReloadOutlined } from '@ant-design/icons-vue'
import PageContainer from '@/components/common/PageContainer.vue'
import { getRoadRouteHealth, type RoadRouteHealth } from '@/api/park'
import { getMapConfig } from '@/maps'
import { readRuntimeConfigValue } from '@/config/runtime'

const mapConfig = getMapConfig()
const mobileKey = readRuntimeConfigValue('VITE_MOBILE_API_KEY')
const loading = ref(false)
const roadHealth = ref<RoadRouteHealth | null>(null)
const roadHealthError = ref('')
const routeReady = computed(() => roadHealth.value?.localGraph === true)

async function load() {
  loading.value = true
  roadHealthError.value = ''
  try {
    roadHealth.value = (await getRoadRouteHealth()).data
  } catch (error) {
    roadHealth.value = null
    roadHealthError.value = error instanceof Error ? error.message : '本地路网检查失败'
  } finally {
    loading.value = false
  }
}
onMounted(load)
</script>

<style scoped>
.checks { margin: 16px 0; }
ul { margin: 0; padding-left: 20px; line-height: 1.8; }
</style>
