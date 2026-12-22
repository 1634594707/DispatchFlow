<template>
  <div class="geo-map">
    <div ref="hostRef" class="geo-map__host" />
    <div v-if="loading" class="geo-map__overlay">地图加载中…</div>
    <div v-else-if="error" class="geo-map__overlay geo-map__overlay--error">
      <p>{{ error }}</p>
      <p class="geo-map__hint">请检查本地路网数据或地图瓦片服务配置。</p>
    </div>
    <div v-if="!loading && !error && basemapUnavailable" class="geo-map__basemap-warning" role="status">
      底图瓦片暂不可用，园区道路与车辆数据仍可查看。
    </div>
    <!-- 阶段七 7.5：L0/L1/L2 地图层级切换器 -->
    <div
      v-if="!loading && !error && showLevelSwitcher"
      class="geo-map__level-switcher"
      role="group"
      aria-label="地图层级切换"
    >
      <button
        v-for="opt in LEVEL_OPTIONS"
        :key="opt.value"
        type="button"
        class="geo-map__level-btn"
        :class="{ 'geo-map__level-btn--active': currentLevel === opt.value }"
        :title="opt.description"
        @click="selectLevel(opt.value)"
      >
        <span class="geo-map__level-code">{{ opt.value }}</span>
        <span class="geo-map__level-label">{{ opt.label }}</span>
      </button>
    </div>

    <!-- 图层显隐控制器 -->
    <div
      v-if="!loading && !error && showLayerSwitcher && currentLevel !== 'L0'"
      class="geo-map__layer-switcher"
      role="group"
      aria-label="地图图层显隐"
    >
      <div class="geo-map__layer-title">图层</div>
      <button
        type="button"
        class="geo-map__layer-toggle"
        :class="{ active: layerVisibility.markers }"
        @click="toggleLayer('markers')"
      >
        <span class="layer-dot markers"></span>车辆与站点
      </button>
      <button
        type="button"
        class="geo-map__layer-toggle"
        :class="{ active: layerVisibility.polylines }"
        @click="toggleLayer('polylines')"
      >
        <span class="layer-dot polylines"></span>路径走廊
      </button>
      <button
        type="button"
        class="geo-map__layer-toggle"
        :class="{ active: layerVisibility.polygons }"
        @click="toggleLayer('polygons')"
      >
        <span class="layer-dot polygons"></span>电子围栏
      </button>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, shallowRef, watch } from 'vue'
import { getMapConfig, resolveGeoMapProvider } from '@/maps'
import type {
  GeoMapCircle,
  GeoMapHandle,
  GeoMapMarker,
  GeoMapPolygon,
  GeoMapPolyline,
} from '@/maps'

/**
 * 阶段七 7.5：地图层级 L0/L1/L2。
 * - L0 区域：低缩放（~10），展示双中心 20km 覆盖圈，不显示站点/车辆细节
 * - L1 试点  ：中缩放（~16，默认），展示园区围栏多边形与车辆轨迹
 * - L2 站点  ：高缩放（~18），展示单个站点 marker 与详细路径
 * 父组件可通过 v-model:mapLevel 双向绑定，并根据层级自行过滤传入的 markers/polygons。
 */
type MapLevel = 'L0' | 'L1' | 'L2'

interface LevelPreset {
  zoom: number
  /** 是否显示车辆/站点 marker（L0 隐藏，避免区域层级过于密集） */
  showMarkers: boolean
  /** 是否显示路径线条（L0 隐藏） */
  showPolylines: boolean
  /** 是否显示围栏多边形（L0 隐藏） */
  showPolygons: boolean
  /** 是否显示覆盖圈（仅 L0 显示） */
  showCircles: boolean
}

const LEVEL_PRESETS: Record<MapLevel, LevelPreset> = {
  L0: {
    zoom: 10,
    showMarkers: false,
    showPolylines: false,
    showPolygons: false,
    showCircles: true,
  },
  L1: { zoom: 16, showMarkers: true, showPolylines: true, showPolygons: true, showCircles: false },
  L2: { zoom: 18, showMarkers: true, showPolylines: true, showPolygons: true, showCircles: false },
}

const LEVEL_OPTIONS: Array<{ value: MapLevel; label: string; description: string }> = [
  { value: 'L0', label: '区域', description: '区域层级：展示 20km 覆盖范围' },
  { value: 'L1', label: '试点', description: '试点层级：展示园区围栏与车辆轨迹' },
  { value: 'L2', label: '站点', description: '站点层级：展示站点细节与路径' },
]

const props = withDefaults(
  defineProps<{
    center?: [number, number]
    zoom?: number
    markers?: GeoMapMarker[]
    polygons?: GeoMapPolygon[]
    polylines?: GeoMapPolyline[]
    circles?: GeoMapCircle[]
    /** When set, fit viewport to these route points instead of marker bbox. */
    fitViewPoints?: [number, number][]
    /** Re-fit when fitViewPoints change (e.g. follow-car). */
    fitViewOnChange?: boolean
    /** 自动把初始标记全部纳入视野。固定园区工作台应关闭，避免空闲车辆把视野拉到整个城市。 */
    fitMarkersOnMount?: boolean
    /** 阶段七 7.5：地图层级，支持 v-model:mapLevel */
    mapLevel?: MapLevel
    /** 是否显示右上角层级切换器（默认 true） */
    showLevelSwitcher?: boolean
    /** 是否显示图层控制器（默认 true） */
    showLayerSwitcher?: boolean
  }>(),
  {
    center: undefined,
    zoom: undefined,
    markers: () => [],
    polygons: () => [],
    polylines: () => [],
    circles: () => [],
    fitViewPoints: () => [],
    fitViewOnChange: false,
    fitMarkersOnMount: true,
    mapLevel: 'L1',
    showLevelSwitcher: true,
    showLayerSwitcher: true,
  },
)

const emit = defineEmits<{
  (event: 'update:mapLevel', level: MapLevel): void
  (event: 'levelChange', level: MapLevel): void
  (event: 'markerClick', marker: GeoMapMarker): void
}>()

const hostRef = ref<HTMLElement>()
const loading = ref(true)
const error = ref('')
const basemapUnavailable = ref(false)
const handle = shallowRef<GeoMapHandle | null>(null)
let disposed = false
const currentLevel = ref<MapLevel>(props.mapLevel)
const layerVisibility = ref({
  markers: true,
  polylines: true,
  polygons: true,
})

function toggleLayer(layer: 'markers' | 'polylines' | 'polygons') {
  layerVisibility.value[layer] = !layerVisibility.value[layer]
  if (layer === 'markers') handle.value?.setMarkers(visibleMarkers.value)
  if (layer === 'polylines') handle.value?.setPolylines(visiblePolylines.value)
  if (layer === 'polygons') handle.value?.setPolygons(visiblePolygons.value)
}

const preset = computed<LevelPreset>(() => LEVEL_PRESETS[currentLevel.value])

/** 按层级过滤后的可见元素 */
const visibleMarkers = computed<GeoMapMarker[]>(() =>
  preset.value.showMarkers && layerVisibility.value.markers ? props.markers : [],
)
const visiblePolylines = computed<GeoMapPolyline[]>(() =>
  preset.value.showPolylines && layerVisibility.value.polylines ? props.polylines : [],
)
const visiblePolygons = computed<GeoMapPolygon[]>(() =>
  preset.value.showPolygons && layerVisibility.value.polygons ? props.polygons : [],
)
const visibleCircles = computed<GeoMapCircle[]>(() =>
  preset.value.showCircles ? props.circles : [],
)

/** 当前生效的缩放级别：优先使用父组件显式传入的 zoom，否则使用层级预设 */
const effectiveZoom = computed(() => props.zoom ?? preset.value.zoom)

function selectLevel(level: MapLevel) {
  if (level === currentLevel.value) return
  currentLevel.value = level
  emit('update:mapLevel', level)
  emit('levelChange', level)
  // 切换层级后调整缩放（仅在父组件未显式锁定 zoom 时生效）
  if (props.zoom == null && handle.value) {
    handle.value.setZoom(preset.value.zoom)
  }
  // 立即应用可见性过滤
  handle.value?.setMarkers(visibleMarkers.value)
  handle.value?.setPolylines(visiblePolylines.value)
  handle.value?.setPolygons(visiblePolygons.value)
  handle.value?.setCircles(visibleCircles.value)
}

async function mountMap() {
  loading.value = true
  error.value = ''
  basemapUnavailable.value = false
  handle.value?.destroy()
  handle.value = null

  const provider = resolveGeoMapProvider()
  if (!provider || !hostRef.value) {
    loading.value = false
    error.value = provider ? '地图容器未就绪' : '地图底图未配置或当前 provider 不可用'
    return
  }

  const config = getMapConfig()
  try {
    const created = await provider.createMap({
      container: hostRef.value,
      center: props.center ?? config.defaultCenter,
      zoom: effectiveZoom.value,
      onMarkerClick: (marker) => emit('markerClick', marker),
      onBasemapStatusChange: (available) => {
        basemapUnavailable.value = !available
      },
    })
    if (disposed) {
      created.destroy()
      return
    }
    handle.value = created
    // 应用层级可见性过滤
    handle.value.setCircles(visibleCircles.value)
    handle.value.setPolygons(visiblePolygons.value)
    handle.value.setPolylines(visiblePolylines.value)
    const initialFit = props.fitViewPoints?.length ? props.fitViewPoints : undefined
    handle.value.setMarkers(visibleMarkers.value, {
      fitView: props.fitMarkersOnMount && !initialFit?.length,
    })
    if (initialFit?.length) {
      handle.value.fitViewToPoints(initialFit)
    }
  } catch (err) {
    error.value = err instanceof Error ? err.message : '地图加载失败'
  } finally {
    loading.value = false
  }
}

let resizeObserver: ResizeObserver | null = null

onMounted(() => {
  // 容器尺寸变化（面板折叠/展开、窗口缩放）时通知底层地图重排；示意图适配器内部 no-op。
  resizeObserver = new ResizeObserver(() => {
    handle.value?.resize()
  })
  if (hostRef.value) resizeObserver.observe(hostRef.value)
  void mountMap()
})

onUnmounted(() => {
  disposed = true
  resizeObserver?.disconnect()
  resizeObserver = null
  handle.value?.destroy()
  handle.value = null
})

watch(
  () => [props.center, props.zoom] as const,
  ([center, zoom]) => {
    if (!handle.value) return
    if (center) handle.value.setCenter(center)
    if (zoom != null) handle.value.setZoom(zoom)
  },
)

watch(
  () => props.mapLevel,
  (level) => {
    if (level && level !== currentLevel.value) {
      currentLevel.value = level
      // 同步可见性与缩放
      handle.value?.setMarkers(visibleMarkers.value)
      handle.value?.setPolylines(visiblePolylines.value)
      handle.value?.setPolygons(visiblePolygons.value)
      handle.value?.setCircles(visibleCircles.value)
      if (props.zoom == null && handle.value) {
        handle.value.setZoom(preset.value.zoom)
      }
    }
  },
)

watch(
  () => visibleMarkers.value,
  (markers) => {
    handle.value?.setMarkers(markers)
  },
  { deep: true },
)

watch(
  () => visiblePolygons.value,
  (polygons) => {
    handle.value?.setPolygons(polygons)
  },
  { deep: true },
)

watch(
  () => visiblePolylines.value,
  (polylines) => {
    handle.value?.setPolylines(polylines)
  },
  { deep: true },
)

watch(
  () => visibleCircles.value,
  (circles) => {
    handle.value?.setCircles(circles)
  },
  { deep: true },
)

watch(
  () => props.fitViewPoints,
  (points) => {
    if (!props.fitViewOnChange || !handle.value || !points?.length) return
    handle.value.fitViewToPoints(points)
  },
  { deep: true },
)
</script>

<style scoped lang="less">
.geo-map {
  /* 地图上的 marker / label / 面板节点永远画在深色浮层上。
     但外层页面可以重定主题：移动端亮色页在 ParkOrder.vue 里把
     --fsd-text-primary/secondary/tertiary/muted 改成 #1a1a1a/#666/#999/#ccc，
     还把 --fsd-bg-hover 改成了浅色 #edf2f3、把强调/语义色改成深色调
     （accent #438f9b、accent-strong #326f78、error #c45868）—— 于是深色芯片上落深色字：
     marker 标签 38 个全部隐形，L0/L1/L2 与图层面板对比度只剩 ~2.9:1，
     选中档的 L1试点 更只有 2.30:1，悬停态则是浅字压浅底。
     在组件根上把这几个名字钉回暗色档，比逐条规则换 token 更稳（新加的规则也一并罩住）。 */
  --fsd-text-primary: var(--fsd-text-on-overlay);
  --fsd-text-heading: var(--fsd-text-on-overlay);
  --fsd-text-secondary: var(--fsd-text-on-overlay-secondary);
  --fsd-text-tertiary: var(--fsd-text-on-overlay-tertiary);
  --fsd-text-muted: var(--fsd-text-on-overlay-muted);
  --fsd-accent: var(--fsd-accent-on-overlay);
  --fsd-accent-strong: var(--fsd-accent-strong-on-overlay);
  --fsd-error: var(--fsd-error-on-overlay);
  --fsd-bg-hover: var(--fsd-surface-hover);

  position: relative;
  width: 100%;
  height: 100%;
  min-height: 360px;
  background: var(--fsd-bg-deep);
}

.geo-map__host {
  width: 100%;
  height: 100%;
  min-height: inherit;
}

.geo-map__overlay {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  background: var(--fsd-surface-raised);
  color: var(--fsd-text-primary);
  font-size: 14px;
  z-index: 2;
}

.geo-map__overlay--error {
  color: var(--fsd-error);
}

.geo-map__hint {
  font-size: 12px;
  color: var(--fsd-text-secondary);
  code {
    color: var(--fsd-accent);
  }
}

.geo-map__basemap-warning {
  position: absolute;
  left: 12px;
  bottom: 12px;
  z-index: 3;
  max-width: min(420px, calc(100% - 24px));
  padding: 8px 12px;
  border: 1px solid var(--fsd-warning-border, #b97824);
  border-radius: var(--fsd-radius-sm);
  background: var(--fsd-surface-overlay);
  color: var(--fsd-text-primary);
  box-shadow: var(--fsd-shadow-popover);
  font-size: 12px;
  line-height: 1.4;
}

.geo-map__check-link {
  font-size: 13px;
  color: var(--fsd-accent);
  text-decoration: none;

  &:hover {
    text-decoration: underline;
  }
}

/* 阶段七 7.5：L0/L1/L2 层级切换器样式 */
.geo-map__level-switcher {
  position: absolute;
  top: 12px;
  right: 12px;
  z-index: 3;
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 6px;
  background: var(--fsd-surface-overlay);
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-md);
  box-shadow: var(--fsd-shadow-popover);
}

.geo-map__level-btn {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 108px;
  min-height: 32px;
  padding: 6px 10px;
  background: transparent;
  border: 1px solid transparent;
  border-radius: var(--fsd-radius-sm);
  color: var(--fsd-text-secondary);
  font-size: 12px;
  line-height: 1.2;
  cursor: pointer;
  transition:
    background-color var(--fsd-transition-base),
    border-color var(--fsd-transition-base),
    color var(--fsd-transition-base);

  &:hover {
    background: var(--fsd-bg-hover);
    color: var(--fsd-text-primary);
  }

  &:focus-visible {
    outline: 2px solid var(--fsd-accent-strong);
    outline-offset: 2px;
  }

  &--active {
    background: var(--fsd-accent-selected);
    border-color: var(--fsd-accent-border);
    color: var(--fsd-accent-strong);
  }
}

.geo-map__level-code {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 18px;
  background: var(--fsd-neutral-bg);
  border-radius: var(--fsd-radius-sm);
  font-weight: 600;
  font-size: 11px;
  letter-spacing: 0.5px;
}

.geo-map__level-btn--active .geo-map__level-code {
  background: var(--fsd-action-primary);
  color: var(--fsd-text-on-action);
}

.geo-map__level-label {
  flex: 1;
  text-align: left;
}

/* 图层显隐控制器样式 */
.geo-map__layer-switcher {
  position: absolute;
  top: 140px;
  right: 12px;
  z-index: 3;
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 6px;
  background: var(--fsd-surface-overlay);
  border: 1px solid var(--fsd-border);
  border-radius: var(--fsd-radius-md);
  box-shadow: var(--fsd-shadow-popover);
}

.geo-map__layer-title {
  padding: 2px 6px;
  font-size: 11px;
  font-weight: 600;
  color: var(--fsd-text-tertiary);
  text-transform: uppercase;
  letter-spacing: 0.5px;
}

.geo-map__layer-toggle {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 5px 8px;
  background: transparent;
  border: 1px solid transparent;
  border-radius: var(--fsd-radius-sm);
  color: var(--fsd-text-muted);
  font-size: 11px;
  cursor: pointer;
  transition:
    background-color var(--fsd-transition-base),
    color var(--fsd-transition-base);

  &:hover {
    background: var(--fsd-bg-hover);
    color: var(--fsd-text-primary);
  }

  &.active {
    color: var(--fsd-accent-strong);
    background: var(--fsd-accent-selected);
  }

  .layer-dot {
    width: 8px;
    height: 8px;
    border-radius: 50%;
    background: currentColor;

    // Layer names provide the primary distinction; color stays semantic.
    &.markers,
    &.polylines,
    &.polygons {
      background: currentColor;
    }
  }
}
</style>

<style lang="less">
.geo-map .leaflet-tooltip {
  max-width: 220px;
  padding: 6px 10px !important;
  overflow: hidden;
  border: 1px solid var(--fsd-border-active) !important;
  border-radius: var(--fsd-radius-sm) !important;
  background: var(--fsd-surface-overlay) !important;
  box-shadow: var(--fsd-shadow-popover) !important;
  color: var(--fsd-text-primary) !important;
  font-size: 11px !important;
  font-weight: 700;
  line-height: 1.25 !important;
  letter-spacing: 0 !important;
  text-overflow: ellipsis;
  white-space: nowrap;
  pointer-events: none;
}
</style>
