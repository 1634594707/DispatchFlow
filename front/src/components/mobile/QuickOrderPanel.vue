<template>
  <section
    class="quick-order-panel"
    :class="{ 'quick-order-panel--tracking-visible': hasTrackedOrder }"
  >
    <header class="order-header">
      <div class="header-titles">
        <span class="order-kicker">同城即时送</span>
        <h2 class="order-title">送货下单</h2>
        <p class="order-subtitle">园区短驳配送</p>
      </div>
      <span v-if="parkLocked" class="park-tag">{{ parkName }}</span>
    </header>

    <div class="service-strip">
      <span><ThunderboltOutlined />即时派车</span>
      <span><EnvironmentOutlined />服务位交接</span>
      <span><InboxOutlined />一件代发</span>
    </div>

    <section class="order-section">
      <div class="section-head">
        <span class="section-title">取送地址</span>
        <button
          type="button"
          class="recommend-btn"
          :disabled="submitting"
          @click="$emit('quickFill')"
        >
          <ThunderboltOutlined />默认取货点
        </button>
      </div>

      <a-form layout="vertical" class="order-form">
        <a-form-item v-if="!parkLocked" label="所属园区">
          <a-select
            :value="parkId"
            placeholder="选择园区"
            size="large"
            popup-class-name="mobile-order-select-dropdown"
            :loading="loadingParks"
            :options="parkOptions"
            @update:value="onParkChange"
          />
        </a-form-item>

        <div class="address-card">
          <OrderEndpointInput
            :model-value="pickupEndpoint"
            :groups="pickupGroups"
            title="从哪里取"
            test-id="pickup"
            :open="openRow === 'pickup'"
            size="large"
            :disabled="submitting"
            :loading-stations="loadingStations"
            station-placeholder="选择取货服务点"
            :map-center="mapCenter"
            :service-areas="serviceAreas"
            @update:model-value="$emit('update:pickupEndpoint', $event)"
            @toggle="openRow = $event ? 'pickup' : 'none'"
          />
          <OrderEndpointInput
            :model-value="dropoffEndpoint"
            :groups="dropoffGroups"
            title="送到哪里"
            test-id="dropoff"
            :open="openRow === 'dropoff'"
            size="large"
            default-mode="coord"
            :disabled="submitting"
            :loading-stations="loadingStations"
            station-placeholder="选择送货服务点"
            :map-center="mapCenter"
            :service-areas="serviceAreas"
            @update:model-value="$emit('update:dropoffEndpoint', $event)"
            @toggle="openRow = $event ? 'dropoff' : 'none'"
          />
          <button type="button" class="swap-btn" title="交换取送货点" @click="swapEndpoints">
            <SwapOutlined /> 交换取送
          </button>
        </div>
      </a-form>

      <div
        v-if="rejection"
        class="reject-note"
        role="alert"
        data-testid="order-rejection"
        :data-code="rejection.code"
      >
        <strong>{{ rejection.headline }}</strong>
        <span>{{ rejection.detail }}</span>
        <!-- 吸附失败/围栏外这两类给"下一步去哪选点"的引导（§4 T2-f），其余原因不引导。 -->
        <strong v-if="rejection.guidance" class="reject-guidance" data-testid="order-rejection-guidance">
          {{ rejection.guidance }}
        </strong>
        <em>系统不会自动换成最近的服务点，请改一个范围内的位置或换用服务点下单。</em>
      </div>

      <div v-if="pauseReason" class="pause-note" role="alert" data-testid="order-pause-note">
        <strong>当前园区已暂停派单</strong>
        <span>{{ pauseReason }}</span>
      </div>

      <div class="route-preview">
        <span class="preview-station">{{ pickupPreview }}</span>
        <span class="arrow">→</span>
        <span class="preview-station">{{ dropoffPreview }}</span>
      </div>

      <div v-if="precheck?.accepted" class="precheck-note" data-testid="order-precheck">
        <strong>交接点已核验</strong>
        <span>{{ precheck.pickupName }} → {{ precheck.dropoffName }}</span>
        <span v-if="precheck.pickupSnapMeters != null || precheck.dropoffSnapMeters != null">
          吸附距离：取 {{ formatSnap(precheck.pickupSnapMeters) }} / 送 {{ formatSnap(precheck.dropoffSnapMeters) }}
        </span>
        <span v-if="precheck.serviceHours">服务时段：{{ precheck.serviceHours }}</span>
      </div>

      <div class="spec-block">
        <div class="spec-head">
          <span class="spec-label">
            <InboxOutlined class="spec-icon" />
            货物重量
          </span>
          <span class="spec-value">{{ weight ? `${weight} kg` : '请选择' }}</span>
        </div>
        <div class="weight-selector">
          <button
            v-for="preset in weightPresets"
            :key="preset.value"
            type="button"
            class="weight-chip"
            :class="{ active: isPresetActive(preset.value) }"
            @click="selectWeight(preset.value)"
          >
            {{ preset.label }}
          </button>
          <button
            type="button"
            class="weight-chip weight-chip-custom"
            :class="{ active: customWeightActive }"
            @click="enableCustomWeight"
          >
            自定义
          </button>
        </div>
        <a-input-number
          v-show="customWeightActive"
          class="weight-input"
          :value="weight ?? undefined"
          :min="0.01"
          :max="99999999.99"
          :step="0.5"
          :precision="2"
          placeholder="输入重量 kg，如 1.5"
          size="large"
          style="width: 100%"
          @update:value="onWeightChange"
        />
      </div>

      <div class="spec-block">
        <div class="spec-head">
          <span class="spec-label">订单备注</span>
        </div>
        <a-textarea
          :value="remark"
          :rows="2"
          :maxlength="120"
          placeholder="选填，如易碎品、加急、代发要求等"
          @update:value="onRemarkChange"
        />
      </div>
    </section>

    <footer class="submit-bar">
      <div class="submit-summary">
        <span class="summary-route">{{ pickupPreview }} → {{ dropoffPreview }}</span>
        <span v-if="etaPreview" class="summary-eta" data-testid="order-eta-preview">{{ etaPreview }}</span>
        <span v-if="weight" class="summary-weight">配重 {{ weight }}kg</span>
      </div>
      <button
        type="button"
        class="submit-btn"
        :disabled="submitting || !!pauseReason"
        @click="$emit('submitCustom')"
      >
        {{ submitting ? '正在叫车…' : pauseReason ? '暂停派单' : '确认下单' }}
      </button>
    </footer>
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from 'vue'
import {
  EnvironmentOutlined,
  InboxOutlined,
  SwapOutlined,
  ThunderboltOutlined,
} from '@ant-design/icons-vue'
import OrderEndpointInput from '@/components/order/OrderEndpointInput.vue'
import { endpointSummary } from '@/constants/orderEndpoints'
import { formatDeliveryEta, formatDistance, haversineMeters } from '@/maps/geoDistance'
import type { OrderRejection } from '@/constants/orderEndpoints'
import { buildGroupedMobileStationOptions, filterMobileOrderStations } from '@/maps/stationLayers'
import type { ServiceAreaShape } from '@/maps/parkGeoMapLayers'
import type { ParkOrderEndpoint, ParkOrderPrecheckResult, ParkStation } from '@/types/park'

const props = defineProps<{
  stations: ParkStation[]
  submitting: boolean
  parkLocked: boolean
  parkName: string
  parkId?: number
  pickupEndpoint: ParkOrderEndpoint | null
  dropoffEndpoint: ParkOrderEndpoint | null
  rejection?: OrderRejection | null
  precheck?: ParkOrderPrecheckResult | null
  precheckLoading?: boolean
  pauseReason?: string | null
  priority: string
  orderPriority: 'HIGH' | 'NORMAL' | 'LOW'
  weight?: number | null
  remark: string
  loadingParks?: boolean
  loadingStations?: boolean
  hasTrackedOrder?: boolean
  parkOptions?: { value: number; label: string }[]
  mapCenter?: [number, number]
  /** 可下单范围：透传给两个端点的地图选点，让用户在选点时就看得见范围 */
  serviceAreas?: ServiceAreaShape | null
}>()

const emit = defineEmits<{
  submitCustom: []
  quickFill: []
  'update:parkId': [value: number]
  'update:pickupEndpoint': [value: ParkOrderEndpoint | null]
  'update:dropoffEndpoint': [value: ParkOrderEndpoint | null]
  'update:weight': [value: number | undefined]
  'update:remark': [value: string]
}>()

function onParkChange(value: unknown) {
  emit('update:parkId', Number(value))
}

/** 交换取送：端点整体交换，坐标端与站点端可以互换（ kinds 跟着值走）。 */
function swapEndpoints() {
  const pickup = props.pickupEndpoint
  const dropoff = props.dropoffEndpoint
  if (!pickup || !dropoff) return
  emit('update:pickupEndpoint', dropoff)
  emit('update:dropoffEndpoint', pickup)
}

function onRemarkChange(value: string) {
  emit('update:remark', value)
}

function formatSnap(meters?: number | null): string {
  return meters == null ? '—' : `${Math.round(meters)} m`
}

function onWeightChange(value: unknown) {
  emit('update:weight', value == null ? undefined : Number(value))
}

// 配重档位预设（电商规格选择器风格）
const weightPresets = [
  { value: 1, label: '1kg' },
  { value: 5, label: '5kg' },
  { value: 10, label: '10kg' },
  { value: 20, label: '20kg' },
] as const

// 自定义重量模式：用户主动点击"自定义"时启用，或当前重量不在预设档位中时自动激活
const customWeightMode = ref(false)

function isPresetActive(val: number) {
  return props.weight === val && !customWeightMode.value
}

const customWeightActive = computed(() => {
  if (customWeightMode.value) return true
  return props.weight != null && !weightPresets.some((p) => p.value === props.weight)
})

function selectWeight(val: number) {
  customWeightMode.value = false
  emit('update:weight', val)
}

function enableCustomWeight() {
  customWeightMode.value = true
  // 切换到自定义时，若当前是预设值则清空，便于用户重新输入
  if (props.weight != null && weightPresets.some((p) => p.value === props.weight)) {
    emit('update:weight', undefined)
  }
}

const orderableStations = computed(() => filterMobileOrderStations(props.stations))

/** 只有取货端也是登记站点时才要去重；坐标端没有 stationId，排除不了也不该排除。 */
const pickupStationIdForExclusion = computed(() =>
  props.pickupEndpoint?.kind === 'station' ? props.pickupEndpoint.stationId : null,
)

const pickupGroups = computed(() => buildGroupedMobileStationOptions(orderableStations.value))

const dropoffGroups = computed(() =>
  buildGroupedMobileStationOptions(orderableStations.value, {
    excludeStationId: pickupStationIdForExclusion.value,
  }),
)

/**
 * 一次只展开一行（顺丰那张卡的开合方式）。
 *
 * 初始展开“送到哪里”：设施 v2 之后送货端是用户任意点，是这条流里唯一必须动手的字段；
 * 取货端有页面同步的默认仓库，收成一行摘要正好让人先确认它。
 */
const openRow = ref<'pickup' | 'dropoff' | 'none'>('dropoff')

const pickupPreview = computed(() => endpointSummary(props.pickupEndpoint, props.stations))

const dropoffPreview = computed(() => endpointSummary(props.dropoffEndpoint, props.stations))

/** 端点落到坐标：站点查它自己的经纬度，坐标端直接用。 */
function endpointCoord(endpoint: ParkOrderEndpoint | null): [number, number] | null {
  if (!endpoint) return null
  if (endpoint.kind === 'coord') return [endpoint.lng, endpoint.lat]
  const station = props.stations.find((item) => item.stationId === endpoint.stationId)
  return station?.coordLng != null && station?.coordLat != null
    ? [Number(station.coordLng), Number(station.coordLat)]
    : null
}

/**
 * 下单前的用时预估。
 *
 * 写的是**直线**距离而不是"预计送达 X 分钟"：路网里程要后端规划，提交前拿不到；
 * 车速 `MEASURED_NETWORK_SPEED_MPS` 是实测值，但直线距离不是车实际会走的路。
 * 把两者混成一句"预计送达"就是编数，所以这里让"直线"两个字留在界面上。
 */
const etaPreview = computed(() => {
  const from = endpointCoord(props.pickupEndpoint)
  const to = endpointCoord(props.dropoffEndpoint)
  if (!from || !to) return ''
  const meters = haversineMeters(from, to)
  if (!(meters > 0)) return ''
  return `直线 ${formatDistance(meters)} · ${formatDeliveryEta(meters)}`
})
</script>

<style scoped lang="less">
.quick-order-panel {
  padding: var(--fsd-space-4) var(--fsd-space-4) 0;
  border: 0;
  border-radius: 0;
  background: var(--fsd-bg-base);
  position: relative;

  &::before {
    display: none;
  }
}

/* ── 顶部下单引导区 ── */
.order-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 14px;
  position: relative;
}

.order-kicker {
  display: block;
  margin-bottom: 4px;
  color: var(--fsd-accent);
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 0;
}

.header-titles {
  min-width: 0;
}

.order-title {
  margin: 0;
  font-family: var(--fsd-font-display);
  font-size: var(--fsd-text-xl);
  font-weight: var(--fsd-font-bold);
  color: var(--fsd-text-heading);
  letter-spacing: 0;
  line-height: var(--fsd-leading-tight);
}

.order-subtitle {
  margin: 4px 0 0;
  font-size: var(--fsd-text-xs);
  color: var(--fsd-text-tertiary);
  letter-spacing: 0;
}

.park-tag {
  flex-shrink: 0;
  padding: 4px 10px;
  border-radius: 4px;
  background: var(--fsd-accent-bg);
  border: 1px solid var(--fsd-accent-border);
  color: var(--fsd-accent);
  font-size: 10px;
  font-weight: var(--fsd-font-semibold);
  font-family: var(--fsd-font-mono);
  letter-spacing: 0;
}

.service-strip {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 1px;
  margin: 0 calc(-1 * var(--fsd-space-4)) var(--fsd-space-4);
  padding: var(--fsd-space-2) var(--fsd-space-4);
  border-block: 1px solid var(--fsd-border-split);
  background: var(--fsd-bg-hover);

  span {
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 5px;
    min-width: 0;
    color: var(--fsd-text-secondary);
    font-size: 10px;
    white-space: nowrap;
  }

  :deep(.anticon) {
    color: var(--fsd-accent);
    font-size: 12px;
  }
}

/* ── 模式切换 ── */
.mode-switch {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px;
  margin-bottom: 12px;
  padding: 3px;
  border-radius: var(--fsd-radius-md);
  background: var(--fsd-bg-deep);
  border: 1px solid var(--fsd-border);
  position: relative;
}

.mode-chip {
  min-height: var(--fsd-touch-target-min);
  border: 1px solid transparent;
  border-radius: var(--fsd-radius-sm);
  background: transparent;
  color: var(--fsd-text-secondary);
  font-size: 12px;
  font-weight: var(--fsd-font-semibold);
  letter-spacing: -0.005em;
  transition:
    background-color var(--fsd-transition-base),
    border-color var(--fsd-transition-base),
    color var(--fsd-transition-base);

  &:hover:not(.active) {
    color: var(--fsd-text-primary);
  }
}

.mode-chip.active {
  border-color: var(--fsd-accent-border);
  background: var(--fsd-accent-selected);
  color: var(--fsd-accent-strong);
}

/* ── 快速下单按钮 ── */
.quick-fill-btn {
  width: 100%;
  min-height: var(--fsd-touch-target-min);
  margin-bottom: var(--fsd-space-4);
  border: 1px solid var(--fsd-accent-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-accent-selected);
  color: var(--fsd-accent-strong);
  font-size: 13px;
  font-weight: var(--fsd-font-semibold);
  letter-spacing: -0.005em;
  cursor: pointer;
  transition:
    background-color var(--fsd-transition-base),
    border-color var(--fsd-transition-base),
    color var(--fsd-transition-base);

  &:hover:not(:disabled) {
    border-color: var(--fsd-border-active);
    background: var(--fsd-bg-hover);
  }

  &:active:not(:disabled) {
    background: var(--fsd-bg-active);
  }

  &:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }
}

/* ── 区块通用样式 ── */
.order-section {
  margin-bottom: 16px;
  position: relative;
}

.section-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--fsd-border-split);
}

.section-title {
  font-family: var(--fsd-font-display);
  font-size: var(--fsd-text-base);
  font-weight: var(--fsd-font-semibold);
  color: var(--fsd-text-primary);
  letter-spacing: 0;

  &::before {
    content: '';
    display: inline-block;
    width: 3px;
    height: 12px;
    margin-right: 8px;
    vertical-align: -1px;
    border-radius: 2px;
    background: var(--fsd-accent);
  }
}

.recommend-btn {
  display: inline-flex;
  align-items: center;
  gap: var(--fsd-space-1);
  min-height: var(--fsd-touch-target-min);
  padding: 0 9px;
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-bg-hover);
  color: var(--fsd-accent-strong);
  font-size: 11px;
  font-weight: 600;
  cursor: pointer;

  &:disabled {
    opacity: 0.55;
    cursor: not-allowed;
  }
}

/* ── 取送两点卡：一张卡两行，每行自己带点、自己展开（顺丰那张卡的形态） ── */
.address-card {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: var(--fsd-space-2);
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-lg);
  background: var(--fsd-bg-elevated);
}

/* 两行之间一条虚线，代替原来那根画在左边的"轨道"：点已经在每行里了 */
.address-card :deep(.endpoint-input + .endpoint-input) {
  margin-top: 2px;
  padding-top: 4px;
  border-top: 1px dashed var(--fsd-border);
}

.swap-btn {
  align-self: flex-end;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: var(--fsd-touch-target-min);
  padding: 0 14px;
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-full);
  background: var(--fsd-bg-hover);
  color: var(--fsd-text-secondary);
  font-size: 13px;
  cursor: pointer;

  &:active {
    background: var(--fsd-bg-active);
    color: var(--fsd-accent-strong);
  }
}

.section-hint {
  font-size: 11px;
  color: var(--fsd-text-tertiary);
  letter-spacing: 0.02em;
}

/* ── 路线卡片（商品列表风格） ── */
.route-cards {
  display: flex;
  flex-direction: column;
  border-top: 1px solid var(--fsd-border);
}

.route-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--fsd-space-3);
  min-height: var(--fsd-touch-target-min);
  padding: var(--fsd-space-3) 0;
  border: 0;
  border-bottom: 1px solid var(--fsd-border);
  background: transparent;
  text-align: left;
  cursor: pointer;
  transition: background-color var(--fsd-transition-base);

  &:hover:not(:disabled),
  &:active:not(:disabled) {
    background: var(--fsd-bg-hover);
  }
}

.route-card:disabled {
  opacity: 0.55;
}

.route-card-main {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.route-label {
  font-family: var(--fsd-font-display);
  font-size: var(--fsd-text-md);
  font-weight: var(--fsd-font-semibold);
  color: var(--fsd-text-primary);
  letter-spacing: 0;
}

.route-codes {
  font-family: var(--fsd-font-mono);
  font-size: 11px;
  color: var(--fsd-text-tertiary);
  letter-spacing: 0;
}

.route-action {
  flex-shrink: 0;
  padding: 6px 9px;
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-accent-selected);
  color: var(--fsd-accent-strong);
  font-size: 11px;
  font-weight: var(--fsd-font-bold);
  white-space: nowrap;
  letter-spacing: 0;
  box-shadow: none;
}

/* ── 表单 ── */
.order-form {
  :deep(.ant-form-item) {
    margin-bottom: 12px;
  }
}

/* ── 路线预览 ── */
.route-preview {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
  padding: 14px 16px;
  border-radius: 6px;
  background: var(--fsd-bg-deep);
  border: 1px solid var(--fsd-border);
  font-family: var(--fsd-font-mono);
  font-size: var(--fsd-text-md);
  font-weight: var(--fsd-font-semibold);
  color: var(--fsd-text-primary);
  letter-spacing: 0;
}

.preview-station {
  flex: 1;
  text-align: center;
}

.arrow {
  color: var(--fsd-warning);
  font-weight: var(--fsd-font-bold);
  font-size: 16px;
}

/* ── 拒单原因（必须常驻，不能只是一个飘过的 toast） ── */
.reject-note {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 14px;
  padding: 10px 12px;
  border: 1px solid color-mix(in srgb, var(--fsd-error) 40%, transparent);
  border-left-width: 3px;
  border-radius: 6px;
  background: color-mix(in srgb, var(--fsd-error) 8%, transparent);

  strong {
    color: var(--fsd-error);
    font-size: var(--fsd-text-sm);
    font-weight: var(--fsd-font-semibold);
  }

  /* 引导语不是错误，是"下一步"：用强调色而不是又一个红。 */
  .reject-guidance {
    color: var(--fsd-accent-strong);
    font-size: 11px;
  }

  span {
    color: var(--fsd-text-secondary);
    font-family: var(--fsd-font-mono);
    font-size: 11px;
    word-break: break-all;
  }

  em {
    color: var(--fsd-text-tertiary);
    font-size: 11px;
    font-style: normal;
  }
}

/* ── 预检确认 / 暂停派单 ── */
.precheck-note,
.pause-note {
  display: flex;
  flex-direction: column;
  gap: 4px;
  margin-bottom: 14px;
  padding: 10px 12px;
  border-radius: 6px;
  border: 1px solid color-mix(in srgb, var(--fsd-success) 40%, transparent);
  border-left-width: 3px;
  background: color-mix(in srgb, var(--fsd-success) 8%, transparent);

  strong {
    color: var(--fsd-success);
    font-size: var(--fsd-text-sm);
    font-weight: var(--fsd-font-semibold);
  }

  span {
    color: var(--fsd-text-secondary);
    font-size: 11px;
  }
}

.pause-note {
  border-color: color-mix(in srgb, var(--fsd-warning) 40%, transparent);
  background: color-mix(in srgb, var(--fsd-warning) 8%, transparent);

  strong {
    color: var(--fsd-warning);
  }
}

/* ── 规格选择块（配重 / 优先级） ── */
.spec-block {
  margin-bottom: 14px;
  padding: 12px;
  border-radius: 0;
  background: transparent;
  border: 0;
  border-top: 1px solid var(--fsd-border-split);
}

.spec-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}

.spec-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: var(--fsd-text-sm);
  font-weight: var(--fsd-font-semibold);
  color: var(--fsd-text-secondary);
  letter-spacing: 0;
}

.spec-icon {
  font-size: 14px;
  color: var(--fsd-accent);
}

.spec-value {
  font-family: var(--fsd-font-mono);
  font-size: var(--fsd-text-sm);
  font-weight: var(--fsd-font-bold);
  color: var(--fsd-accent);
}

.common-routes {
  padding-top: 2px;
}

/* ── 配重选择器（按钮组） ── */
.weight-selector {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.weight-chip {
  min-width: 56px;
  min-height: var(--fsd-touch-target-min);
  padding: 0 14px;
  border-radius: 6px;
  border: 1px solid var(--fsd-border);
  background: var(--fsd-bg-deep);
  color: var(--fsd-text-secondary);
  font-size: var(--fsd-text-sm);
  font-weight: var(--fsd-font-semibold);
  letter-spacing: 0;
  transition:
    background-color var(--fsd-transition-base),
    border-color var(--fsd-transition-base),
    color var(--fsd-transition-base);
  cursor: pointer;

  &:hover {
    border-color: var(--fsd-border-active);
    color: var(--fsd-text-primary);
  }
}

.weight-chip.active {
  border-color: var(--fsd-accent);
  background: var(--fsd-accent-bg);
  color: var(--fsd-accent);
}

.weight-chip-custom.active {
  border-style: dashed;
}

.weight-input {
  margin-top: 10px;
}

/* ── 优先级选择 ── */
.priority-row {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.priority-chip {
  min-width: 56px;
  min-height: var(--fsd-touch-target-min);
  padding: 0 14px;
  border-radius: var(--fsd-radius-sm);
  border: 1px solid var(--fsd-border);
  background: var(--fsd-bg-deep);
  color: var(--fsd-text-secondary);
  font-size: var(--fsd-text-sm);
  font-weight: var(--fsd-font-semibold);
  transition:
    background-color var(--fsd-transition-base),
    border-color var(--fsd-transition-base),
    color var(--fsd-transition-base);
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 4px;

  &:hover {
    border-color: var(--fsd-border-active);
    color: var(--fsd-text-primary);
  }
}

.priority-chip.active {
  border-color: var(--fsd-accent);
  background: var(--fsd-accent-bg);
  color: var(--fsd-accent);
}

.chip-code {
  font-family: var(--fsd-font-mono);
  font-weight: var(--fsd-font-bold);
}

.chip-text {
  font-size: 11px;
  color: var(--fsd-text-tertiary);
}

.priority-chip.active .chip-text {
  color: var(--fsd-accent);
}

/* ── 底部固定提交栏（京东结算栏风格） ── */
.submit-bar {
  position: sticky;
  right: 0;
  bottom: calc(56px + env(safe-area-inset-bottom, 0px));
  left: 0;
  z-index: 5;
  display: flex;
  align-items: center;
  gap: var(--fsd-space-3);
  margin: var(--fsd-space-1) calc(-1 * var(--fsd-space-4)) 0;
  padding: var(--fsd-space-3) var(--fsd-space-4);
  border-top: 1px solid var(--fsd-border);
  background: var(--fsd-bg-base);
}

.quick-order-panel--tracking-visible .submit-bar {
  position: static;
}

.submit-summary {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.summary-eta {
  font-size: 11px;
  color: var(--fsd-text-tertiary);
  letter-spacing: 0.02em;
}

.summary-route {
  font-family: var(--fsd-font-mono);
  font-size: var(--fsd-text-sm);
  font-weight: var(--fsd-font-bold);
  color: var(--fsd-text-primary);
  letter-spacing: 0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.summary-weight {
  font-size: 11px;
  color: var(--fsd-accent);
  font-weight: var(--fsd-font-semibold);
}

.submit-btn {
  flex-shrink: 0;
  min-width: 132px;
  min-height: 48px;
  padding: 0 var(--fsd-space-4);
  border: 1px solid transparent;
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-action-primary);
  color: var(--fsd-text-on-action);
  font-size: var(--fsd-text-md);
  font-weight: var(--fsd-font-semibold);
  letter-spacing: 0;
  cursor: pointer;
  transition: background-color var(--fsd-transition-base);

  &:hover:not(:disabled) {
    background: var(--fsd-action-primary-hover);
  }

  &:active:not(:disabled) {
    background: var(--fsd-action-primary-active);
  }
}

.submit-btn:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

/* ── Ant Design 组件深色适配 ── */
:deep(.ant-form-item-label > label) {
  color: var(--fsd-text-secondary);
  font-size: 12px;
  font-weight: var(--fsd-font-medium);
  letter-spacing: 0.02em;
}

:deep(.ant-select-selector),
:deep(.ant-input),
:deep(.ant-input-number),
:deep(.ant-input-affix-wrapper) {
  background: var(--fsd-bg-elevated) !important;
  border-color: var(--fsd-border) !important;
  color: var(--fsd-text-primary) !important;
  border-radius: var(--fsd-radius-sm) !important;
}

:deep(.ant-select-selection-placeholder),
:deep(.ant-input::placeholder),
:deep(.ant-input-number-input::placeholder) {
  color: var(--fsd-text-tertiary) !important;
}

:deep(.ant-input-number-input) {
  color: var(--fsd-text-primary) !important;
}
</style>
