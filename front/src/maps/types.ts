/**
 * 前端底图 provider 标识。
 * - `AMAP`：高德 JS API（可选第三方适配器，仅在显式配置且双 Key 齐备时选中）
 * - `LEAFLET`：开源栅格底图适配器（Leaflet）
 * - `PARK_DIAGRAM`：园区示意图兜底适配器（无瓦片、无外部请求）
 *
 * 坐标基准：所有 `GeoMapMarker.position` / `GeoMapPolygon.path` 等点位业务口径为
 * GCJ-02、顺序 `[lng, lat]`；前端不做 GCJ-02 ↔ WGS-84 静默转换，基准换算归属后端。
 */
export type MapProviderId = 'AMAP' | 'LEAFLET' | 'PARK_DIAGRAM'

export type GeoMapMarkerStatus = 'idle' | 'busy' | 'charging' | 'offline' | 'lowBattery'

export interface GeoMapMarker {
  id: string
  position: [number, number]
  label?: string
  labelDirection?: 'top' | 'right' | 'bottom' | 'left' | 'center'
  labelOffset?: [number, number]
  iconUrl?: string
  heading?: number
  status?: GeoMapMarkerStatus | string
  markerType?: 'vehicle' | 'pickup' | 'dropoff' | 'express' | 'charging' | 'idle' | 'target' | 'swap' | 'warehouse' | 'slot'
  selected?: boolean
  showLabel?: boolean
  /** 由 `aggregateMarkersByPosition` 合并出来的计数徽标（§7.5「14 对象叠一点」）。 */
  aggregatedCount?: number
  aggregatedLabels?: string[]
}

export interface GeoMapPolygon {
  id: string
  path: [number, number][]
  strokeColor?: string
  fillColor?: string
  strokeWeight?: number
  fillOpacity?: number
  lineDash?: number[]
  zIndex?: number
}

export interface GeoMapPolyline {
  id: string
  path: [number, number][]
  strokeColor?: string
  strokeWeight?: number
  strokeOpacity?: number
  lineDash?: number[]
  zIndex?: number
}

export interface GeoMapCircle {
  id: string
  center: [number, number]
  radiusMeters: number
  strokeColor?: string
  fillColor?: string
  strokeWeight?: number
  fillOpacity?: number
  zIndex?: number
}

export interface GeoMapInitOptions {
  container: HTMLElement
  /** [lng, lat] GCJ-02 */
  center: [number, number]
  zoom: number
  onMarkerClick?: (marker: GeoMapMarker) => void
}

export interface GeoMapHandle {
  destroy(): void
  setCenter(center: [number, number]): void
  setZoom(zoom: number): void
  setMarkers(markers: GeoMapMarker[], options?: { fitView?: boolean }): void
  setPolygons(polygons: GeoMapPolygon[]): void
  setPolylines(polylines: GeoMapPolyline[]): void
  setCircles(circles: GeoMapCircle[]): void
  /** Fit map viewport to GCJ-02 points (e.g. current route polyline). */
  fitViewToPoints(points: [number, number][], padding?: number[]): void
  /**
   * 容器尺寸变化后通知底层地图重排（如 Leaflet `invalidateSize()`、高德 `resize()`）。
   * 由容器层 ResizeObserver 触发；示意图适配器可 no-op（SVG viewBox 随容器自适应）。
   */
  resize(): void
}

export interface MapProvider {
  readonly id: MapProviderId
  isAvailable(): boolean
  createMap(options: GeoMapInitOptions): Promise<GeoMapHandle>
}
