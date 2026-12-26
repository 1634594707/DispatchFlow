import request from '@/utils/request'
import { readRuntimeConfigValue } from '@/config/runtime'
import type { ApiResponse } from '@/types/api'
import type {
  ParkLayout,
  ParkOrderCreateRequest,
  ParkOrderCreateResponse,
  ParkOrderPrecheckResult,
  ParkOrderSnapshotList,
  ParkStation,
  ParkSummary,
  ParkVehicleSnapshot,
} from '@/types/park'

function resolveMobileApiKey(): string | undefined {
  return (
    sessionStorage.getItem('fsd_mobile_api_key')?.trim() ||
    readRuntimeConfigValue('VITE_MOBILE_API_KEY') ||
    undefined
  )
}

function mobileApiHeaders(): Record<string, string> | undefined {
  const key = resolveMobileApiKey()
  return key ? { 'X-Mobile-Api-Key': key } : undefined
}

export function listParks() {
  return request.get<any, ApiResponse<ParkSummary[]>>('/admin/parks', {
    headers: mobileApiHeaders(),
  })
}

export function getParkLayout(parkId?: number) {
  return request.get<any, ApiResponse<ParkLayout>>('/admin/park/layout', {
    params: parkId != null ? { parkId } : undefined,
    headers: mobileApiHeaders(),
  })
}

export function getParkStations(parkId?: number) {
  return request.get<any, ApiResponse<ParkStation[]>>('/admin/park/stations', {
    params: parkId != null ? { parkId } : undefined,
    headers: mobileApiHeaders(),
  })
}

/**
 * P2-01：个人订单历史分页。按浏览器持久 clientId 过滤，范围覆盖全部时间（不受整园快照
 * 的 20 条 / 24 小时窗口限制）。页面自己渲染读取失败，所以这里关掉全局 toast。
 */
export function getMyParkOrders(options: {
  clientId: string
  parkId?: number
  statusGroup?: string
  keyword?: string
  date?: string
  pageNo?: number
  pageSize?: number
}) {
  return request.get<any, ApiResponse<import('@/types/park').ParkOrderHistoryPage>>('/admin/park/orders/mine', {
    params: {
      clientId: options.clientId,
      ...(options.parkId != null ? { parkId: options.parkId } : {}),
      ...(options.statusGroup ? { statusGroup: options.statusGroup } : {}),
      ...(options.keyword ? { keyword: options.keyword } : {}),
      ...(options.date ? { date: options.date } : {}),
      pageNo: options.pageNo ?? 1,
      pageSize: options.pageSize ?? 10,
    },
    headers: mobileApiHeaders(),
    skipErrorToast: true,
  })
}

export function getParkVehicles(options?: { silent?: boolean; parkId?: number }) {
  return request.get<any, ApiResponse<ParkVehicleSnapshot[]>>('/admin/park/vehicles', {
    headers: mobileApiHeaders(),
    params: options?.parkId != null ? { parkId: options.parkId } : undefined,
    skipErrorToast: options?.silent,
  })
}

/**
 * 追踪聚合读（路线图 §16.3）：一单 + 那台车 + 最近几单的精简行。
 *
 * 移动页原来用 `getParkOrders` + `getParkVehicles` 两条整园读拼出同样的信息，实测一次轮询 209 KB、
 * 且订单侧是全表读后内存排序 —— 积压变多时 p95 从 155 ms 走到 1.07 s。这两个整园接口原样留给大屏。
 */
export function getParkTrack(options?: {
  silent?: boolean
  parkId?: number
  orderId?: number | null
  recentLimit?: number
}) {
  const params: Record<string, number> = {}
  if (options?.parkId != null) params.parkId = options.parkId
  if (options?.orderId != null) params.orderId = options.orderId
  if (options?.recentLimit != null) params.recentLimit = options.recentLimit
  return request.get<any, ApiResponse<import('@/types/park').ParkTrackResponse>>('/admin/park/track', {
    headers: mobileApiHeaders(),
    params: Object.keys(params).length > 0 ? params : undefined,
    skipErrorToast: options?.silent,
  })
}

export function getParkGeofences(parkId?: number) {
  return request.get<any, ApiResponse<import('@/types/park').ParkGeofence[]>>('/admin/park/geofences', {
    params: parkId != null ? { parkId } : undefined,
    headers: mobileApiHeaders(),
  })
}

export function getParkOverview() {
  return request.get<any, ApiResponse<import('@/types/park').ParkOverviewItem[]>>('/admin/park/overview')
}

export function getParkOrders(options?: { silent?: boolean; parkId?: number }) {
  return request.get<any, ApiResponse<ParkOrderSnapshotList>>('/admin/park/orders', {
    headers: mobileApiHeaders(),
    params: options?.parkId != null ? { parkId: options.parkId } : undefined,
    skipErrorToast: options?.silent,
  })
}

/**
 * 后端路由 provider 逐条健康快照（与后端新增 VO 字段对齐）。
 * 旧版六个标量字段全部保留不改；本数组为可选追加，供展示层做 provider 无关渲染。
 */
export interface RouteProviderHealthEntry {
  providerName: string
  capability: string
  available: boolean
  successCount: number
  fallbackCount: number
  lastError?: string | null
  basis?: string | null
}

export interface RoadRouteHealth {
  localGraph: boolean
  fallbackCount: number
  localGraphSegments: number
  detail?: string
  /** 各路由 provider 的逐条健康状态；缺省时后端仍返回旧版标量字段。 */
  providers?: RouteProviderHealthEntry[]
}

export interface RoadRouteValidateResult {
  invalid: boolean
  crossesBuilding: boolean
  crossesRiver: boolean
  nearestRoadDistanceMeters: number
  vertexCount: number
  source?: string | null
}

export function getRoadRouteHealth() {
  return request.get<any, ApiResponse<RoadRouteHealth>>('/admin/park/road-route/health')
}

/** 当前激活的地图数据版本（路线图 5.2 地图状态栏） */
export interface ActiveMapVersion {
  parkId: number
  versionCode: string
  versionLabel?: string | null
}

export function getActiveMapVersion(parkId: number) {
  return request.get<any, ApiResponse<ActiveMapVersion>>('/admin/station-service-positions/map-versions/active', {
    params: { parkId },
  })
}

export function validateRoadRoute(data: {
  originLng: number
  originLat: number
  destinationLng: number
  destinationLat: number
  polyline?: Array<{ longitude: number; latitude: number }>
}) {
  return request.post<any, ApiResponse<RoadRouteValidateResult>>('/admin/park/road-route/validate', data)
}

export interface ParkOrderPrecheckCommand {
  parkId?: number
  pickupStationId?: number
  pickupLng?: number
  pickupLat?: number
  dropoffStationId?: number
  dropoffLng?: number
  dropoffLat?: number
}

/** 下单前只读预检：与正式下单共用后端判据，不落自动站点；拒因以 accepted=false 返回。 */
export function precheckParkOrder(data: ParkOrderPrecheckCommand, mobileApiKey?: string) {
  const key = mobileApiKey?.trim() || resolveMobileApiKey()
  return request.post<any, ApiResponse<ParkOrderPrecheckResult>>('/admin/park/order-precheck', data, {
    headers: key ? { 'X-Mobile-Api-Key': key } : undefined,
    skipErrorToast: true,
  })
}

export function createParkOrder(data: ParkOrderCreateRequest, mobileApiKey?: string) {
  const key = mobileApiKey?.trim() || resolveMobileApiKey()
  return request.post<any, ApiResponse<ParkOrderCreateResponse>>('/admin/park/orders', data, {
    headers: key ? { 'X-Mobile-Api-Key': key } : undefined,
  })
}

/** Phase 5 任务 5.3：GCJ-02 ↔ 园区 schematic x/y 坐标互转。 */
export interface GeoTransformResult {
  parkX: number
  parkY: number
  longitude: number
  latitude: number
}

/**
 * 阶段七 7.3：园区元数据（替代硬编码 PARK_PILOT_GEO）。
 * 后端 GET /api/admin/park/metadata 返回园区锚点/尺寸/场景标识等元数据。
 */
export interface ParkMetadata {
  parkId: number
  parkCode: string
  parkName: string
  scenarioCode?: string | null
  anchorLng: number | null
  anchorLat: number | null
  centerLng: number | null
  centerLat: number | null
  parkWidthPx: number | null
  parkHeightPx: number | null
  parkWidthMeters: number | null
  parkHeightMeters: number | null
  mapProvider?: string | null
}

export function getParkMetadata(parkId?: number) {
  return request.get<any, ApiResponse<ParkMetadata>>('/admin/park/metadata', {
    params: parkId != null ? { parkId } : undefined,
    headers: mobileApiHeaders(),
  })
}

export function transformGeoCoordinates(params: {
  parkX?: number
  parkY?: number
  longitude?: number
  latitude?: number
}) {
  return request.get<any, ApiResponse<GeoTransformResult>>('/admin/park/geo/transform', {
    params,
    headers: mobileApiHeaders(),
  })
}
