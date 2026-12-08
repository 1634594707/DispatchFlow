import {
  buildOperationalStationMarkers,
  isInsideBase,
  stationGeoPosition,
} from './parkGeoMapLayers'
import type { GeoMapMarker } from './types'
import type { ParkStation } from '@/types/park'

/**
 * 服务点图层 + 一个"基地 POI"。
 *
 * <p>挂基地半径内的那些点（`PARK-IDLE-01` 与 `PARK-CHG-01` 在库里就是同一个坐标）不再各画一个图标，
 * 而是并进基地 POI 的 `· N 个点位` 计数里（§7.5「14 对象叠一点」的正解：数据层保留真实坐标，
 * 图层侧收成一个徽标）。
 */
export function buildOperationsStationMarkers(
  stations: ParkStation[],
  options: { basePosition: [number, number] | null; baseVehicleCount?: number },
): GeoMapMarker[] {
  const base = options.basePosition
  const atBase = base
    ? stations.filter((station) => {
        const position = stationGeoPosition(station)
        return position !== null && isInsideBase(position, base)
      })
    : []
  const atBaseIds = new Set(atBase.map((station) => station.stationId))
  const markers = buildOperationalStationMarkers(stations.filter((s) => !atBaseIds.has(s.stationId)))
  if (!base) return markers
  const label = [
    '调度基地',
    `${options.baseVehicleCount ?? 0} 辆车在场`,
    atBase.length ? `${atBase.length} 个点位` : null,
  ]
    .filter(Boolean)
    .join(' · ')
  markers.push({
    id: 'operations-base',
    position: base,
    label,
    status: 'charging',
    markerType: 'charging',
    iconUrl: '/icons/map-station-charging.svg',
    showLabel: false,
    aggregatedCount: atBase.length || undefined,
    aggregatedLabels: atBase.map((s) => s.stationCode ?? String(s.stationId)),
  })
  return markers
}
