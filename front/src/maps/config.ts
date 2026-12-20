import type { MapProviderId } from './types'
import { defaultMapCenter } from './parkGeo'
import { readRuntimeConfigValue } from '@/config/runtime'

function parseCenter(raw?: string): [number, number] {
  if (!raw) return defaultMapCenter()
  const parts = raw.split(',').map((item) => Number(item.trim()))
  if (parts.length !== 2 || parts.some((value) => !Number.isFinite(value))) {
    return defaultMapCenter()
  }
  return [parts[0], parts[1]]
}

export function getMapConfig() {
  const configuredProvider = readRuntimeConfigValue('VITE_MAP_PROVIDER').toUpperCase()
  const amapKey = readRuntimeConfigValue('VITE_AMAP_KEY')
  const amapSecurityCode = readRuntimeConfigValue('VITE_AMAP_SECURITY_CODE')
  // AMap is opt-in when no provider or keys are supplied. This keeps the
  // local-graph/park-diagram fallback healthy instead of showing a false outage.
  const provider = (configuredProvider || (amapKey && amapSecurityCode ? 'AMAP' : 'PARK_DIAGRAM')) as MapProviderId
  return {
    provider,
    amapKey,
    amapSecurityCode,
    // 开源栅格适配器的瓦片源配置；未配置时 Leaflet 以空背景渲染点位与矢量图层。
    tileSource: readRuntimeConfigValue('VITE_MAP_TILE_SOURCE'),
    tileUrl: readRuntimeConfigValue('VITE_MAP_TILE_URL'),
    attribution: readRuntimeConfigValue('VITE_MAP_ATTRIBUTION'),
    defaultCenter: parseCenter(readRuntimeConfigValue('VITE_AMAP_DEFAULT_CENTER') || undefined),
    defaultZoom: Number(readRuntimeConfigValue('VITE_AMAP_DEFAULT_ZOOM') || 15),
  }
}

export function isAmapConfigured(): boolean {
  const config = getMapConfig()
  return config.provider === 'AMAP' && !!config.amapKey && !!config.amapSecurityCode
}
