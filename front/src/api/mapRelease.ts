import request from '@/utils/request'
import type { ApiResponse } from '@/types/api'

/** 地图发布状态（P1-01）。reasonCode 非空表示这个园区当前不该被受理。 */
export interface MapReleaseState {
  published: boolean
  releaseId: number | null
  versionCode: string | null
  digest: string | null
  publishedAt: string | null
  reasonCode: string | null
  reasonMessage: string | null
}

/** 发布前预览：不写库，只回答"现在发布会得到什么摘要"。 */
export interface MapDigestPreview {
  sha256: string
  nodeCount: number
  segmentCount: number
  geofenceCount: number
  stationCount: number
  buildingCount: number
  chargingPileCount: number
  swapCabinetCount: number
}

export interface MapReleaseSnapshot {
  id: number
  parkId: number
  versionCode: string
  versionLabel: string | null
  digest: string
  digestScope: string
  nodeCount: number
  segmentCount: number
  geofenceCount: number
  stationCount: number
  buildingCount: number
  chargingPileCount: number
  swapCabinetCount: number
  publishedAt: string
  publishedBy: string | null
  created: boolean
}

export interface MapReleaseHistoryItem {
  id: number
  parkId: number
  versionCode: string
  versionLabel: string | null
  checksum: string | null
  digestScope: string | null
  isActive: number
  publishedAt: string
  publishedBy: string | null
  roadNodeCount: number
  roadSegmentCount: number
  geofenceCount: number
  stationCount: number
  remark: string | null
}

export function getMapReleaseState(parkId: number) {
  return request.get<any, ApiResponse<MapReleaseState>>('/admin/park/map-releases/state', {
    params: { parkId },
  })
}

export function previewMapRelease(parkId: number) {
  return request.get<any, ApiResponse<MapDigestPreview>>('/admin/park/map-releases/preview', {
    params: { parkId },
  })
}

export function listMapReleaseHistory(parkId: number) {
  return request.get<any, ApiResponse<MapReleaseHistoryItem[]>>('/admin/park/map-releases/history', {
    params: { parkId },
  })
}

export function publishMapRelease(parkId: number, label?: string, remark?: string) {
  return request.post<any, ApiResponse<MapReleaseSnapshot>>(
    '/admin/park/map-releases/publish',
    null,
    { params: { parkId, label, remark } },
  )
}

export function rollbackMapRelease(parkId: number) {
  return request.post<any, ApiResponse<MapReleaseSnapshot>>(
    '/admin/park/map-releases/rollback',
    null,
    { params: { parkId } },
  )
}
