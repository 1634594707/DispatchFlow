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
  const provider: MapProviderId = configuredProvider === 'PARK_DIAGRAM' ? 'PARK_DIAGRAM' : 'LEAFLET'
  return {
    provider,
    tileSource: readRuntimeConfigValue('VITE_MAP_TILE_SOURCE') || 'OpenStreetMap',
    tileUrl: readRuntimeConfigValue('VITE_MAP_TILE_URL') || 'https://tile.openstreetmap.org/{z}/{x}/{y}.png',
    attribution: readRuntimeConfigValue('VITE_MAP_ATTRIBUTION') || '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
    defaultCenter: parseCenter(readRuntimeConfigValue('VITE_MAP_DEFAULT_CENTER') || undefined),
    defaultZoom: Number(readRuntimeConfigValue('VITE_MAP_DEFAULT_ZOOM') || 15),
  }
}
