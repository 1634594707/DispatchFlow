import { PARK_PILOT_GEO } from '../parkPilotGeo'
import type {
  GeoMapCircle,
  GeoMapHandle,
  GeoMapInitOptions,
  GeoMapMarker,
  GeoMapPolygon,
  GeoMapPolyline,
  MapProvider,
} from '../types'

/**
 * 园区示意图兜底适配器（provider id `PARK_DIAGRAM`）。
 *
 * 职责边界：
 * - 不请求瓦片、不访问任何外部服务；在容器内用 SVG 渲染标记 / 多边形 / 折线 / 圆。
 * - 作为降级链末位兜底：Leaflet 不可用时由本适配器承接，保证页面不空白。
 * - 复用本地锚点常量（`parkPilotGeo`）作为可用性判据与缺省中心；围栏/站点点位由上层
 *   builder（`parkGeoMapLayers` 等）以通用 `GeoMap*` 类型传入，本类不直接读后端布局接口。
 *
 * 坐标口径与剩余偏差（不在本轮改动后端或通用类型语义）：
 * - 通用 `GeoMapMarker.position` 等业务口径为 GCJ-02 `[lng, lat]`；本适配器把这些地理点位
 *   投影到 SVG 视口（等矩形近似），**不消费** schematic 像素 `x/y`。
 * - 真正按园区像素布局（roadNodes / roadSegments、等距投影）渲染的示意图仍由现有 canvas
 *   组件（`ParkInfraPreview` / `TrafficZoneMap` / 数字孪生页）承担；本适配器是通用几何兜底，
 *   不保证与像素级园区图纸逐点对齐。
 * - `GeoMapCircle.radiusMeters` 在示意图上按视口比例近似绘制，非真实米制测距。
 */
export class DiagramProvider implements MapProvider {
  readonly id = 'PARK_DIAGRAM' as const

  isAvailable(): boolean {
    return Number.isFinite(PARK_PILOT_GEO.anchorLng) && Number.isFinite(PARK_PILOT_GEO.anchorLat)
  }

  async createMap(options: GeoMapInitOptions): Promise<GeoMapHandle> {
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg')
    svg.setAttribute('viewBox', '0 0 100 100')
    svg.setAttribute('preserveAspectRatio', 'xMidYMid meet')
    svg.style.position = 'absolute'
    svg.style.inset = '0'
    svg.style.width = '100%'
    svg.style.height = '100%'
    svg.style.display = 'block'
    options.container.appendChild(svg)

    let markers: GeoMapMarker[] = []
    let polygons: GeoMapPolygon[] = []
    let polylines: GeoMapPolyline[] = []
    let circles: GeoMapCircle[] = []
    let fitOverride: [number, number][] = []

    const collectPoints = (): [number, number][] => {
      const points: [number, number][] = []
      markers.forEach((m) => points.push(m.position))
      polygons.forEach((p) => points.push(...p.path))
      polylines.forEach((p) => points.push(...p.path))
      circles.forEach((c) => points.push(c.center))
      if (fitOverride.length) points.push(...fitOverride)
      return points
    }

    const project = (point: [number, number], bounds: Bounds): { x: number; y: number } => {
      const spanLng = bounds.maxLng - bounds.minLng || 1
      const spanLat = bounds.maxLat - bounds.minLat || 1
      const x = ((point[0] - bounds.minLng) / spanLng) * 100
      const y = 100 - ((point[1] - bounds.minLat) / spanLat) * 100
      return { x: Math.max(0, Math.min(100, x)), y: Math.max(0, Math.min(100, y)) }
    }

    interface Bounds {
      minLng: number
      maxLng: number
      minLat: number
      maxLat: number
    }

    const computeBounds = (): Bounds => {
      const points = collectPoints()
      if (!points.length) {
        return {
          minLng: PARK_PILOT_GEO.anchorLng - 0.01,
          maxLng: PARK_PILOT_GEO.anchorLng + 0.01,
          minLat: PARK_PILOT_GEO.anchorLat - 0.01,
          maxLat: PARK_PILOT_GEO.anchorLat + 0.01,
        }
      }
      let [minLng, maxLng] = [points[0][0], points[0][0]]
      let [minLat, maxLat] = [points[0][1], points[0][1]]
      points.forEach(([lng, lat]) => {
        minLng = Math.min(minLng, lng)
        maxLng = Math.max(maxLng, lng)
        minLat = Math.min(minLat, lat)
        maxLat = Math.max(maxLat, lat)
      })
      return { minLng, maxLng, minLat, maxLat }
    }

    const clearSvg = () => {
      while (svg.firstChild) svg.removeChild(svg.firstChild)
    }

    const render = () => {
      clearSvg()
      const bounds = computeBounds()

      polygons.forEach((item) => {
        const points = item.path.map((p) => project(p, bounds))
        const polygon = document.createElementNS('http://www.w3.org/2000/svg', 'polygon')
        polygon.setAttribute('points', points.map((p) => `${p.x},${p.y}`).join(' '))
        polygon.setAttribute('fill', item.fillColor ?? 'rgba(103, 197, 135, 0.12)')
        polygon.setAttribute('fill-opacity', String(item.fillOpacity ?? 0.35))
        polygon.setAttribute('stroke', item.strokeColor ?? '#67C587')
        polygon.setAttribute('stroke-width', String(item.strokeWeight ?? 2))
        svg.appendChild(polygon)
      })

      polylines.forEach((item) => {
        const points = item.path.map((p) => project(p, bounds))
        const polyline = document.createElementNS('http://www.w3.org/2000/svg', 'polyline')
        polyline.setAttribute('points', points.map((p) => `${p.x},${p.y}`).join(' '))
        polyline.setAttribute('fill', 'none')
        polyline.setAttribute('stroke', item.strokeColor ?? '#56B9C8')
        polyline.setAttribute('stroke-width', String(item.strokeWeight ?? 4))
        polyline.setAttribute('stroke-opacity', String(item.strokeOpacity ?? 0.85))
        svg.appendChild(polyline)
      })

      circles.forEach((item) => {
        const center = project(item.center, bounds)
        // 半径按视口短边近似；示意图不做真实米制测距（见类注释偏差说明）。
        const radius = Math.max(2, Math.min(8, item.radiusMeters / 1000))
        const circle = document.createElementNS('http://www.w3.org/2000/svg', 'circle')
        circle.setAttribute('cx', String(center.x))
        circle.setAttribute('cy', String(center.y))
        circle.setAttribute('r', String(radius))
        circle.setAttribute('fill', item.fillColor ?? 'rgba(100, 149, 237, 0.06)')
        circle.setAttribute('fill-opacity', String(item.fillOpacity ?? 0.2))
        circle.setAttribute('stroke', item.strokeColor ?? 'rgba(100, 149, 237, 0.5)')
        circle.setAttribute('stroke-width', String(item.strokeWeight ?? 1))
        svg.appendChild(circle)
      })

      markers.forEach((item) => {
        const pos = project(item.position, bounds)
        const group = document.createElementNS('http://www.w3.org/2000/svg', 'g')
        group.setAttribute('transform', `translate(${pos.x}, ${pos.y})`)
        group.style.cursor = 'pointer'
        group.addEventListener('click', () => options.onMarkerClick?.(item))

        if (item.iconUrl) {
          const image = document.createElementNS('http://www.w3.org/2000/svg', 'image')
          const size = item.selected ? 9 : 7
          image.setAttribute('href', item.iconUrl)
          image.setAttribute('width', String(size))
          image.setAttribute('height', String(size))
          image.setAttribute('x', String(-size / 2))
          image.setAttribute('y', String(-size / 2))
          group.appendChild(image)
        } else {
          const dot = document.createElementNS('http://www.w3.org/2000/svg', 'circle')
          dot.setAttribute('r', String(item.selected ? 4 : 3))
          dot.setAttribute('fill', '#56B9C8')
          group.appendChild(dot)
        }

        if (item.label && item.showLabel !== false) {
          const text = document.createElementNS('http://www.w3.org/2000/svg', 'text')
          text.setAttribute('x', '0')
          text.setAttribute('y', '-7')
          text.setAttribute('text-anchor', 'middle')
          text.setAttribute('font-size', '3')
          text.setAttribute('fill', 'currentColor')
          text.textContent = item.label
          group.appendChild(text)
        }
        svg.appendChild(group)
      })
    }

    return {
      destroy() {
        markers = []
        polygons = []
        polylines = []
        circles = []
        fitOverride = []
        clearSvg()
        svg.remove()
      },
      setCenter() {
        // 示意图视口由点位边界自适应；中心设置不单独保留（保留接口以满足契约）。
      },
      setZoom() {
        // 示意图不维护缩放级别（保留接口以满足契约）。
      },
      setMarkers(nextMarkers: GeoMapMarker[]) {
        markers = nextMarkers
        render()
      },
      setPolygons(nextPolygons: GeoMapPolygon[]) {
        polygons = nextPolygons
        render()
      },
      setPolylines(nextPolylines: GeoMapPolyline[]) {
        polylines = nextPolylines
        render()
      },
      setCircles(nextCircles: GeoMapCircle[]) {
        circles = nextCircles
        render()
      },
      fitViewToPoints(points) {
        fitOverride = points ?? []
        render()
      },
      resize() {
        // SVG viewBox 随容器自适应，无需手动重排。
      },
    }
  }
}
