import { onMounted, ref } from 'vue'
import { getParkMetadata, type ParkMetadata } from '@/api/park'
import { PARK_PILOT_GEO } from '@/maps'

/**
 * 阶段七 7.3：园区元数据 composable。
 * 优先从后端 /api/admin/park/metadata 拉取园区元数据（数据库可配置多园区）；
 * 接口不可用时回退到硬编码 PARK_PILOT_GEO，保证旧部署不中断。
 *
 * P2-02：园区元数据是低频数据，多个页面（工作台/车辆监控/园区总览）各自 new 一次 composable。
 * 这里按 parkId 做 60 s 的模块级缓存，切页/切园回来不再重复请求；页面手动刷新仍可 `refresh(true)` 绕过。
 */
const METADATA_TTL_MS = 60_000
const metadataCache = new Map<string, { data: ParkMetadata; at: number }>()

export function useParkMetadata(parkId?: number) {
  const metadata = ref<ParkMetadata | null>(null)
  const loading = ref(false)
  const error = ref<string>('')
  const cacheKey = parkId == null ? 'default' : String(parkId)

  async function load(force = false) {
    const cached = metadataCache.get(cacheKey)
    if (!force && cached && Date.now() - cached.at < METADATA_TTL_MS) {
      metadata.value = cached.data
      error.value = ''
      return
    }
    loading.value = true
    error.value = ''
    try {
      const response = await getParkMetadata(parkId)
      if (response?.success && response.data) {
        metadata.value = response.data
        metadataCache.set(cacheKey, { data: response.data, at: Date.now() })
      } else {
        error.value = response?.message || 'Park metadata unavailable'
      }
    } catch (err) {
      error.value = err instanceof Error ? err.message : 'Failed to load park metadata'
    } finally {
      loading.value = false
    }
  }

  /** §6.5：composable 自带的 onMounted 与页面 refresh() 会在同一帧各拉一次，合并成一次。 */
  let inFlight: { promise: Promise<void>; force: boolean } | null = null

  function refresh(force = false) {
    if (inFlight && !force && !inFlight.force) return inFlight.promise
    const run = load(force)
    inFlight = { promise: run, force }
    void run.finally(() => {
      if (inFlight?.promise === run) inFlight = null
    })
    return run
  }

  onMounted(() => {
    void refresh()
  })

  /** 锚点 [lng, lat] — 优先后端元数据，回退 PARK_PILOT_GEO */
  function anchor(): [number, number] {
    const m = metadata.value
    if (m?.anchorLng != null && m?.anchorLat != null) {
      return [Number(m.anchorLng), Number(m.anchorLat)]
    }
    return [PARK_PILOT_GEO.anchorLng, PARK_PILOT_GEO.anchorLat]
  }

  /** 园区尺寸（米）— 优先后端元数据，回退 PARK_PILOT_GEO */
  function parkSizeMeters(): { width: number; height: number } {
    const m = metadata.value
    if (m?.parkWidthMeters != null && m?.parkHeightMeters != null) {
      return { width: Number(m.parkWidthMeters), height: Number(m.parkHeightMeters) }
    }
    return { width: PARK_PILOT_GEO.parkWidthMeters, height: PARK_PILOT_GEO.parkHeightMeters }
  }

  return {
    metadata,
    loading,
    error,
    refresh,
    anchor,
    parkSizeMeters,
  }
}
