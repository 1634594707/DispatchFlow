import { AmapProvider } from './amapProvider'
import { getMapConfig } from './config'
import type { MapProvider } from './types'

export function resolveGeoMapProvider(): MapProvider | null {
  const { provider } = getMapConfig()
  if (provider !== 'AMAP') {
    return null
  }
  const amap = new AmapProvider()
  return amap.isAvailable() ? amap : null
}

export { AmapProvider } from './amapProvider'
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
