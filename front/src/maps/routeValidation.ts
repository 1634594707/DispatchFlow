import type { ParkVehicleSnapshot } from '@/types/park'

/** M8-R8：是否有车辆路线被判定为穿越建筑/水域。 */
export function hasInvalidRoute(vehicles: ParkVehicleSnapshot[]): boolean {
  return vehicles.some((vehicle) => vehicle.routeInvalid === true)
}

/**
 * 一条计划线里相邻顶点允许的最大跨度（米）。
 *
 * 现役路网的长边是 700–2,740 m，且长边在 `buildRouteFromNodePath` 里会被铺成折线；
 * 因此一段 >3 km 的顶点跳跃基本只可能是「直线兜底/旧数据残留」，不是沿路走出来的。
 * 演示库里就留着一条 2026-12-04 的 3 点路线：基地(121.080) → OSM0357(121.1305) → 目的地(121.074)，
 * 中间那 5.5 km 的跳跃在地图上看就是「不按正常线路走」。
 */
const MAX_PLANNED_HOP_METERS = 3_000

/** GCJ-02 两点球面距离（米）。 */
function hopMeters(a: { longitude?: number | null; latitude?: number | null; x?: number | null; y?: number | null },
                   b: { longitude?: number | null; latitude?: number | null; x?: number | null; y?: number | null }): number {
  const lng1 = a.longitude ?? a.x
  const lat1 = a.latitude ?? a.y
  const lng2 = b.longitude ?? b.x
  const lat2 = b.latitude ?? b.y
  if (lng1 == null || lat1 == null || lng2 == null || lat2 == null) return 0
  const r = 6_371_000
  const p1 = (lat1 * Math.PI) / 180
  const p2 = (lat2 * Math.PI) / 180
  const dp = p2 - p1
  const dl = ((lng2 - lng1) * Math.PI) / 180
  const h = Math.sin(dp / 2) ** 2 + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) ** 2
  return 2 * r * Math.asin(Math.sqrt(h))
}

/** 地理图顶栏路线异常文案。 */
export function routeAnomalyWarning(vehicles: ParkVehicleSnapshot[]): string {
  const busy = vehicles.filter((vehicle) => vehicle.dispatchStatus === 'BUSY')
  const staleCount = vehicles.filter((vehicle) => vehicle.telemetryStale).length
  if (hasInvalidRoute(busy)) {
    return '路线异常：部分计划线未通过道路校验，已隐藏（未沿路网或穿越建筑/水域）。'
  }
  if (busy.some((v) => v.routeSource === 'STRAIGHT_LINE')) {
    return '路线异常：部分车辆为直线兜底，计划线已隐藏（请检查路网或路线来源）。'
  }
  if (busy.some((v) => !isPlausibleGeometry(v))) {
    return '路线异常：部分计划线存在超长跳跃，疑似未沿路网，已隐藏。'
  }
  if (staleCount > 0) {
    return `${staleCount} 辆车位置超过 30 秒未更新，已隐藏其旧路线。`
  }
  return ''
}

/** 顶点够不够 + 有没有一段直线跳跃。 */
function isPlausibleGeometry(vehicle: ParkVehicleSnapshot): boolean {
  const path = vehicle.plannedRouteGeo
  if (!path || path.length < 3) return false
  if (vehicle.routeSource === 'STRAIGHT_LINE') return false
  for (let i = 1; i < path.length; i++) {
    if (hopMeters(path[i - 1]!, path[i]!) > MAX_PLANNED_HOP_METERS) return false
  }
  return true
}

/** 是否应绘制计划路线 polyline。 */
export function shouldDrawPlannedRoute(vehicle: ParkVehicleSnapshot): boolean {
  if (vehicle.routeInvalid || vehicle.telemetryStale) return false
  return isPlausibleGeometry(vehicle)
}
