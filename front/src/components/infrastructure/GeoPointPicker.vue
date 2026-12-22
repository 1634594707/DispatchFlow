<template>
  <div class="geo-point-picker">
    <div ref="hostRef" class="geo-point-picker__host" />
    <div v-if="loading" class="geo-point-picker__overlay">地图加载中…</div>
    <div v-if="picked" class="geo-point-picker__info">
      <span>经纬度: {{ picked.lng.toFixed(6) }}, {{ picked.lat.toFixed(6) }}</span>
      <span v-if="picked.x != null && picked.y != null"> | 园区坐标: ({{ picked.x }}, {{ picked.y }})</span>
    </div>
    <p v-if="outOfRange" class="geo-point-picker__reject" role="alert" data-testid="picker-out-of-range">
      这里不在可下单范围内，请在亮色区域里选点 —— 刚才那个点没有采用，当前选点未改动
    </p>
  </div>
</template>

<script setup lang="ts">
import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import { onMounted, onUnmounted, ref, watch } from 'vue'
import { toLeaflet, wgs84ToGcj02 } from '@/maps/coordinates'
import { getMapConfig } from '@/maps/config'
import { isOrderablePoint, type ServiceAreaShape } from '@/maps/parkGeoMapLayers'
import { transformGeoCoordinates } from '@/api/park'

interface PickedPoint { lng: number; lat: number; x?: number; y?: number }
const props = withDefaults(defineProps<{
  center?: [number, number]
  zoom?: number
  modelValue?: PickedPoint | null
  serviceAreas?: ServiceAreaShape | null
}>(), { center: undefined, zoom: 16, modelValue: null, serviceAreas: null })
const emit = defineEmits<{ 'update:modelValue': [point: PickedPoint | null] }>()
const hostRef = ref<HTMLElement>()
const loading = ref(true)
const picked = ref<PickedPoint | null>(props.modelValue)
const outOfRange = ref(false)
let map: L.Map | null = null
let marker: L.CircleMarker | null = null
let rejectPin: L.CircleMarker | null = null
let areaLayer: L.LayerGroup | null = null
let resizeObserver: ResizeObserver | null = null
let pickVersion = 0

function drawServiceAreas() {
  if (!map) return
  areaLayer?.remove()
  areaLayer = L.layerGroup().addTo(map)
  const shape = props.serviceAreas
  if (!shape) return
  for (const path of shape.allowed) {
    L.polygon(path.map(toLeaflet),
      { color: '#67C587', weight: 3, fillColor: '#67C587', fillOpacity: 0.16, bubblingMouseEvents: true }).addTo(areaLayer)
  }
  for (const path of shape.excluded) {
    L.polygon(path.map(toLeaflet),
      { color: '#EB7474', weight: 3, fillColor: '#EB7474', fillOpacity: 0.26, bubblingMouseEvents: true }).addTo(areaLayer)
  }
}

function placePin(lng: number, lat: number, rejected = false) {
  if (!map) return
  const [wgsLat, wgsLng] = toLeaflet([lng, lat])
  const target = rejected ? rejectPin : marker
  if (target) target.setLatLng([wgsLat, wgsLng])
  else if (rejected) rejectPin = L.circleMarker([wgsLat, wgsLng], { radius: 9, color: '#fff', weight: 2, fillColor: '#EB7474', fillOpacity: 1 }).addTo(map)
  else marker = L.circleMarker([wgsLat, wgsLng], { radius: 9, color: '#fff', weight: 3, fillColor: '#1677ff', fillOpacity: 1 }).addTo(map)
}

async function handlePick(lng: number, lat: number) {
  const version = ++pickVersion
  if (props.serviceAreas && !isOrderablePoint(props.serviceAreas, [lng, lat])) {
    outOfRange.value = true
    placePin(lng, lat, true)
    return
  }
  outOfRange.value = false
  rejectPin?.remove()
  rejectPin = null
  placePin(lng, lat)
  picked.value = { lng, lat }
  emit('update:modelValue', picked.value)
  try {
    const res = await transformGeoCoordinates({ longitude: lng, latitude: lat })
    if (version === pickVersion && res.data?.parkX != null && res.data.parkY != null
      && picked.value?.lng === lng && picked.value?.lat === lat) {
      picked.value = { lng, lat, x: res.data.parkX, y: res.data.parkY }
      emit('update:modelValue', picked.value)
    }
  } catch { /* Keep the valid longitude and latitude when schematic conversion is unavailable. */ }
}

function mountMap() {
  if (!hostRef.value) return
  const config = getMapConfig()
  const center = props.center ?? (props.modelValue ? [props.modelValue.lng, props.modelValue.lat] as [number, number] : config.defaultCenter)
  const [lat, lng] = toLeaflet(center)
  map = L.map(hostRef.value).setView([lat, lng], props.zoom ?? config.defaultZoom)
  const tileUrl = config.tileUrl || 'https://tile.openstreetmap.org/{z}/{x}/{y}.png'
  const attribution = config.attribution || '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
  L.tileLayer(tileUrl, { maxZoom: 19, attribution }).addTo(map)
  map.on('click', (event: L.LeafletMouseEvent) => {
    const [lng, lat] = wgs84ToGcj02([event.latlng.lng, event.latlng.lat])
    void handlePick(lng, lat)
  })
  drawServiceAreas()
  if (props.modelValue) placePin(props.modelValue.lng, props.modelValue.lat)
  resizeObserver = new ResizeObserver(() => map?.invalidateSize())
  resizeObserver.observe(hostRef.value)
  loading.value = false
}

onMounted(mountMap)
onUnmounted(() => {
  pickVersion++
  resizeObserver?.disconnect()
  map?.remove()
  map = null
})
watch(() => props.serviceAreas, drawServiceAreas, { deep: true })
watch(() => props.modelValue, (next) => {
  picked.value = next
  if (!next) {
    pickVersion++
    marker?.remove()
    marker = null
    rejectPin?.remove()
    rejectPin = null
    outOfRange.value = false
    return
  }
  placePin(next.lng, next.lat)
})
</script>

<style scoped>
.geo-point-picker { width: 100%; border-radius: 8px; border: 1px solid var(--fsd-border, #1f2937); overflow: hidden; position: relative; }
.geo-point-picker__host { width: 100%; height: 320px; }
.geo-point-picker__overlay { position: absolute; inset: 0; display: grid; place-items: center; background: var(--fsd-bg-deep); color: var(--fsd-text-secondary); font-size: 13px; }
.geo-point-picker__info { padding: 6px 12px; font-size: 12px; color: var(--fsd-text-secondary); background: var(--fsd-bg-deep); border-top: 1px solid var(--fsd-border, #1f2937); }
.geo-point-picker__reject { margin: 0; padding: 8px 12px; font-size: 12px; color: var(--fsd-error); background: var(--fsd-error-bg); border-top: 1px solid color-mix(in srgb, var(--fsd-error) 40%, transparent); }
</style>
