<template>
  <PageContainer title="试点配置自检" subtitle="高德 JS · Web 服务 · 移动 Key · 贴路 health">
    <template #actions>
      <a-button :loading="loading" @click="load">
        <ReloadOutlined /> 刷新
      </a-button>
    </template>

    <a-spin :spinning="loading">
      <a-alert
        v-if="overallReady"
        type="success"
        show-icon
        message="演示关键项已就绪"
        description="当前使用高德地理底图与本地路网；可打开车辆监控与移动下单进行录屏验收。"
        class="overall-alert"
      />
      <a-alert
        v-else
        type="warning"
        show-icon
        message="部分配置缺失"
        description="请按下方卡片补齐 front/.env.local 或后端环境变量后刷新。"
        class="overall-alert"
      />

      <div class="check-grid">
        <article v-for="item in checks" :key="item.id" class="check-card" :class="`status-${item.status}`">
          <div class="card-head">
            <h3>{{ item.title }}</h3>
            <a-tag :color="tagColor(item.status)">{{ statusLabel(item.status) }}</a-tag>
          </div>
          <p class="card-detail">{{ item.detail }}</p>
          <p v-if="item.hint" class="card-hint">{{ item.hint }}</p>
        </article>
      </div>

      <a-card size="small" title="配置指引" class="guide-card">
        <ul class="guide-list">
          <li>地图模式：地理底图只有高德一条路；未配置 Key 时车辆监控与移动追踪会显示"底图未配置"提示（园区示意底图已随 §园区调度删除）</li>
          <li>高德模式：配置 <code>VITE_AMAP_KEY</code> 与安全密钥，并将<strong>线上域名</strong>加入白名单</li>
          <li>后端驾车路径：设置环境变量 <code>FSD_AMAP_WEB_SERVICE_KEY</code>（或依赖本地 OSM 路网）</li>
          <li>移动下单：<code>VITE_MOBILE_API_KEY</code> 与 Flyway V25 种子 Key 一致</li>
          <li>贴路验收：<code>.\scripts\m8-r7-accept.ps1 -JsonReport</code></li>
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
import { getMapConfig, getAmapWhitelistHosts, isAmapConfigured } from '@/maps'
import { readRuntimeConfigValue } from '@/config/runtime'

type CheckStatus = 'ok' | 'warn' | 'fail'

interface ConfigCheckItem {
  id: string
  title: string
  status: CheckStatus
  detail: string
  hint?: string
}

const loading = ref(false)
const roadHealth = ref<RoadRouteHealth | null>(null)
const roadHealthError = ref('')

const mapConfig = getMapConfig()
const mobileKey = readRuntimeConfigValue('VITE_MOBILE_API_KEY')

const whitelistHosts = getAmapWhitelistHosts()
/** 高德未启用 ⇒ 这页没有任何地图底图（园区示意底图已删除），所以地图项按"缺配置"处理。 */
const amapDisabled = mapConfig.provider !== 'AMAP'

const checks = computed<ConfigCheckItem[]>(() => {
  const jsKeyOk = !!mapConfig.amapKey
  const secOk = !!mapConfig.amapSecurityCode
  const mobileOk = mobileKey.length >= 8
  const routeOk = roadHealth.value != null
    && (roadHealth.value.amapDriving || roadHealth.value.localGraph)

  return [
    {
      id: 'amap-js',
      title: '高德 JS API Key',
      status: amapDisabled ? 'warn' : jsKeyOk ? 'ok' : 'fail',
      detail: amapDisabled
        ? '未启用高德（VITE_MAP_PROVIDER≠AMAP）：当前无地图底图'
        : jsKeyOk ? `已配置（${maskSecret(mapConfig.amapKey)}）` : '未配置 VITE_AMAP_KEY',
      hint: 'Web 端地图 Marker / 短驳地理场景',
    },
    {
      id: 'amap-sec',
      title: '高德安全密钥',
      status: amapDisabled ? 'warn' : secOk ? 'ok' : 'fail',
      detail: amapDisabled
        ? '未启用高德，此项暂不需要'
        : secOk ? '已配置 VITE_AMAP_SECURITY_CODE' : '未配置安全密钥',
    },
    {
      id: 'amap-bundle',
      title: '前端地图可用',
      status: isAmapConfigured() ? 'ok' : 'fail',
      detail: isAmapConfigured()
        ? 'AMAP 双 Key 就绪'
        : '无底图：园区示意底图已删除，必须配置高德双 Key',
    },
    {
      id: 'amap-domain',
      title: '高德域名白名单',
      status: amapDisabled ? 'ok' : isAmapConfigured() ? 'warn' : 'fail',
      detail: amapDisabled
        ? '未启用高德，无需域名白名单'
        : isAmapConfigured()
          ? `当前访问：${whitelistHosts.join(' · ')} — 须在高德控制台 JS Key 白名单中`
          : '先配置 Key 后再添加域名白名单',
      hint: '控制台报错 INVALID_USER_DOMAIN 即此项未配置；localhost 与线上域名需分别添加',
    },
    {
      id: 'mobile-key',
      title: '移动下单 API Key',
      status: mobileOk ? 'ok' : 'warn',
      detail: mobileOk ? `VITE_MOBILE_API_KEY=${maskSecret(mobileKey)}` : '未配置，移动页需手动输入 Key',
      hint: '演示默认 PARK-MOBILE-DEMO-2026（见 V25 迁移）',
    },
    {
      id: 'road-health',
      title: '贴路路径 health',
      status: routeOk ? 'ok' : roadHealthError.value ? 'fail' : 'warn',
      detail: roadHealth.value
        ? [
            roadHealth.value.amapDriving ? 'AMAP 驾车' : null,
            roadHealth.value.localGraph ? `本地路网 ${roadHealth.value.localGraphSegments ?? 0} 段` : null,
            `fallback=${roadHealth.value.fallbackCount ?? 0}`,
          ].filter(Boolean).join(' · ') || roadHealth.value.detail || '—'
        : roadHealthError.value || '等待检测…',
      hint: '需管理端登录；无 Web Key 时应 localGraph=true',
    },
  ]
})

const overallReady = computed(() =>
  checks.value.every(item =>
    item.status === 'ok'
    || (item.id === 'mobile-key' && item.status === 'warn')
    || (item.id === 'amap-domain' && item.status === 'warn')
    || (amapDisabled && (item.id === 'amap-js' || item.id === 'amap-sec') && item.status === 'warn'),
  ),
)

function maskSecret(value: string) {
  if (value.length <= 6) return '***'
  return `${value.slice(0, 4)}…${value.slice(-2)}`
}

function statusLabel(status: CheckStatus) {
  if (status === 'ok') return '通过'
  if (status === 'warn') return '可选'
  return '缺失'
}

function tagColor(status: CheckStatus) {
  if (status === 'ok') return 'success'
  if (status === 'warn') return 'warning'
  return 'error'
}

async function load() {
  loading.value = true
  roadHealthError.value = ''
  try {
    const res = await getRoadRouteHealth()
    roadHealth.value = res.data
  } catch (e) {
    roadHealth.value = null
    roadHealthError.value = e instanceof Error ? e.message : 'health 接口不可用'
  } finally {
    loading.value = false
  }
}

onMounted(load)
</script>

<style scoped lang="less">
.overall-alert {
  margin-bottom: 16px;
}

.check-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: 14px;
  margin-bottom: 16px;
}

.check-card {
  padding: 16px;
  border-radius: var(--fsd-radius-lg);
  border: 1px solid var(--fsd-border);
  background: var(--fsd-bg-elevated);
}

.check-card.status-fail {
  border-color: color-mix(in srgb, var(--fsd-error) 40%, transparent);
}

.check-card.status-warn {
  border-color: color-mix(in srgb, var(--fsd-warning) 40%, transparent);
}

.card-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;

  h3 {
    margin: 0;
    font-size: 15px;
  }
}

.card-detail {
  margin: 0;
  font-size: 13px;
  color: var(--fsd-text-secondary);
}

.card-hint {
  margin: 8px 0 0;
  font-size: 12px;
  color: var(--fsd-text-tertiary);
}

.guide-list {
  margin: 0;
  padding-left: 18px;
  font-size: 13px;
  color: var(--fsd-text-secondary);
  line-height: 1.7;

  code {
    font-size: 12px;
    color: var(--fsd-accent);
  }
}
</style>
