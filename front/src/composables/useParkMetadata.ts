import { onMounted, ref } from 'vue'
import { getParkMetadata, type ParkMetadata } from '@/api/park'
import { PARK_PILOT_GEO } from '@/maps'

/**
 * 阶段七 7.3：园区元数据 composable。
 * 优先从后端 /api/admin/park/metadata 拉取园区元数据（数据库可配置多园区）；
 * 接口不可用时回退到硬编码 PARK_PILOT_GEO，保证旧部署不中断。
 */
export function useParkMetadata(parkId?: number) {
  const metadata = ref<ParkMetadata | null>(null)
  const loading = ref(false)
  const error = ref<string>('')

  async function load() {
    loading.value = true
    error.value = ''
    try {
      const response = await getParkMetadata(parkId)
      if (response?.success && response.data) {
        metadata.value = response.data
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
  let inFlight: Promise<void> | null = null

  function refresh() {
    if (inFlight) return inFlight
    const run = load()
    inFlight = run
    void run.finally(() => {
      if (inFlight === run) inFlight = null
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
