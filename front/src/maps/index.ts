import { AmapProvider } from './amapProvider'
import { LeafletProvider } from './providers/LeafletProvider'
import { DiagramProvider } from './providers/DiagramProvider'
import { getMapConfig } from './config'
import type { MapProvider, MapProviderId } from './types'

/** 单个 provider 的可用性诊断，供容器/自检页展示降级状态（不含 adapter 实现类型）。 */
export interface ProviderDiagnostic {
  id: MapProviderId
  available: boolean
  reason: string
}

function buildCandidates(): MapProvider[] {
  const { provider } = getMapConfig()
  if (provider === 'AMAP') {
    // 高德为可选第三方适配器；仅在配置选中且双 Key 齐备时由其自身 isAvailable 判定，
    // 不进入开源 → 示意图的自动兜底链路。
    return [new AmapProvider()]
  }
  // 降级链：开源栅格（Leaflet）→ 园区示意图（PARK_DIAGRAM）。
  return [new LeafletProvider(), new DiagramProvider()]
}

/** 返回降级链上各 provider 的可用性诊断（按候选顺序）。 */
export function describeProviderChain(): ProviderDiagnostic[] {
  return buildCandidates().map((provider) => ({
    id: provider.id,
    available: provider.isAvailable(),
    reason: provider.isAvailable() ? '可用' : '当前 provider 不可用',
  }))
}

export function resolveGeoMapProvider(): MapProvider | null {
  for (const provider of buildCandidates()) {
    if (provider.isAvailable()) return provider
  }
  return null
}

/** Whether the configured neutral map provider can render the shared map component. */
export function isGeoMapAvailable(): boolean {
  return resolveGeoMapProvider() !== null
}

export { getMapConfig, isAmapConfigured } from './config'
export { formatAmapDomainAuthError, getAmapWhitelistHosts } from './amapAuth'
export type {
  GeoMapCircle,
  GeoMapHandle,
  GeoMapInitOptions,
  GeoMapMarker,
  GeoMapPolygon,
  GeoMapPolyline,
  MapProvider,
  MapProviderId,
} from './types'
export {
  formatDeliveryEta,
  formatDistance,
  haversineMeters,
  polylineLengthMeters,
} from './geoDistance'
export { defaultMapCenter, PARK_GEO } from './parkGeo'
export { toAvGeoMarker, resolveAvMapStatus, avMapIconUrl } from './vehicleMapIcon'
export { PARK_PILOT_GEO, PARK_L0_COVERAGE } from './parkPilotGeo'
export {
  PARK_BASE_GEO_RADIUS_METERS,
  PARK_DELIVERY_ZONES,
  PARK_REAL_WORLD_REFERENCE,
  type ParkDeliveryZone,
} from './parkStationAnchors'
export {
  GEO_DELIVERY_AREA,
  buildGroupedMobileStationOptions,
  filterGeoDeliveryOrders,
  filterGeoDeliveryStations,
  filterMobileOrderStations,
  findMobileOrderStation,
  syncDefaultOrderStations,
  filterGeoDeliverySimVehicles,
  isGeoDeliverySimVehicle,
  filterWorkbenchSituationStations,
  isGeoDeliveryOrder,
  isGeoDeliveryStation,
  isGeoDeliveryTrackRow,
  isParkDispatchOnlyStation,
  isAutoGeoEndpointStation,
  isEnergyFacilityStation,
  mobileOrderStationGroup,
  MOBILE_ORDER_STATION_GROUP_LABELS,
  workbenchStationColor,
  workbenchStationRole,
} from './stationLayers'
export {
  buildGeofencePolygons,
  buildGeoPolylines,
  L0_COVERAGE_CIRCLES,
  MOBILE_SERVICE_FENCE_PREFIX,
  buildStationGeoMarkers,
  buildOperationalStationMarkers,
  buildSlotMarkers,
  serviceAreaShape,
  buildVehicleGeoMarkers,
  markerColor,
  orderColor,
  shortVehicleCode,
  collectRouteFitPoints,
  pilotMapCenter,
  stationGeoPosition,
  vehicleGeoPosition,
  isVehiclePositionUnknown,
  countVehiclesWithUnknownPosition,
  splitVehiclesByBasePresence,
  aggregateMarkersByPosition,
  shouldAggregateMarkers,
  isInsideBase,
  basePositionFromStations,
  PARK_BASE_STATION_CODE,
  PARK_BASE_CHARGE_STATION_CODE,
  MAP_SCALE_TIERS,
  MARKER_BUDGET,
} from './parkGeoMapLayers'
