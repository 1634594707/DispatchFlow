import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import { readRuntimeConfigValue } from '@/config/runtime'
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
 * Leaflet 开源栅格底图适配器（provider id `LEAFLET`）。
 *
 * 职责边界：
 * - 只实现 `MapProvider` / `GeoMapHandle`；业务视图不 import 本类。
 * - 坐标交换只发生在本文件内部：业务口径 `[lng, lat]` 进入，Leaflet 用 `[lat, lng]`；
 *   点击回调向外回传原始 `[lng, lat]`。
 * - 瓦片 URL 来自运行时配置（`VITE_MAP_TILE_URL`），代码内不写死任何远程 CDN；
 *   未配置瓦片时地图仍可渲染标记与矢量图层（空背景）。
 * - 不新增 npm 依赖：`leaflet` / `@types/leaflet` 已在 package.json。
 *
 * 已知剩余偏差（不在本轮处理）：
 * - Leaflet 核心 `L.Marker` 不支持车头朝向旋转；`heading` 暂未映射到图标旋转。
 * - GCJ-02 点位叠加到 WGS-84 公共瓦片存在已知偏移，前端不做基准换算（归属后端）。
 */
export class LeafletProvider implements MapProvider {
  readonly id = 'LEAFLET' as const

  isAvailable(): boolean {
    // Leaflet 本地构造不依赖外网；瓦片层为可选项，空背景仍可渲染点位与矢量。
    return true
  }

  async createMap(options: GeoMapInitOptions): Promise<GeoMapHandle> {
    // Leaflet 坐标顺序：[lat, lng]；入参业务口径为 [lng, lat]。
    const toLeaflet = (point: [number, number]): [number, number] => [point[1], point[0]]

    const map = L.map(options.container, {
      center: toLeaflet(options.center),
      zoom: options.zoom,
      zoomControl: true,
      attributionControl: true,
    })
    options.container.style.isolation = 'isolate'

    const paneFor = (zIndex: number | undefined, name: string): string => {
      const paneName = `geo-${name}-${zIndex ?? 0}`
      const pane = map.getPane(paneName) ?? map.createPane(paneName)
      pane.style.zIndex = String(400 + (zIndex ?? 0))
      return paneName
    }

    const tileUrl = readRuntimeConfigValue('VITE_MAP_TILE_URL')
    if (tileUrl) {
      const attribution = readRuntimeConfigValue('VITE_MAP_ATTRIBUTION')
      L.tileLayer(tileUrl, {
        minZoom: 3,
        maxZoom: 19,
        attribution: attribution || undefined,
      }).addTo(map)
    }

    type MarkerLayer = L.Marker | L.CircleMarker
    const markerEntries = new Map<string, { layer: MarkerLayer; item: GeoMapMarker }>()
    let polygons: L.Polygon[] = []
    let polylines: L.Polyline[] = []
    let circles: L.Circle[] = []

    const clearLayers = <T extends L.Layer>(layers: T[]): T[] => {
      layers.forEach((layer) => layer.remove())
      return []
    }

    const markerIcon = (item: GeoMapMarker): L.Icon | undefined => {
      if (!item.iconUrl) return undefined
      const size = item.selected ? 44 : 36
      return L.icon({
        iconUrl: item.iconUrl,
        iconSize: [size, size],
        iconAnchor: [size / 2, size / 2],
      })
    }

    const buildMarker = (item: GeoMapMarker): MarkerLayer => {
      const position = toLeaflet(item.position)
      const icon = markerIcon(item)
      if (icon) {
        const marker = L.marker(position, {
          icon,
          title: item.label ?? item.id,
          zIndexOffset: item.selected ? 180 : item.markerType === 'vehicle' ? 160 : 140,
        })
        marker.on('click', () => {
          const current = markerEntries.get(item.id)
          options.onMarkerClick?.(current ? current.item : item)
        })
        if (item.label && item.showLabel !== false) {
          marker.bindTooltip(item.label, { permanent: true, direction: 'top', offset: [0, -18] })
        }
        return marker
      }
      // 无图标 URL 时用圆形标记，避免引用 Leaflet 默认缺失图片资源。
      const marker = L.circleMarker(position, {
        radius: item.selected ? 20 : 16,
        color: '#56B9C8',
        weight: 2,
        fillColor: '#56B9C8',
        fillOpacity: 0.85,
        pane: paneFor(item.selected ? 180 : 140, 'marker'),
      })
      marker.on('click', () => {
        const current = markerEntries.get(item.id)
        options.onMarkerClick?.(current ? current.item : item)
      })
      if (item.label && item.showLabel !== false) {
        marker.bindTooltip(item.label, { permanent: true, direction: 'top', offset: [0, -12] })
      }
      return marker
    }

    return {
      destroy() {
        markerEntries.forEach((entry) => entry.layer.remove())
        markerEntries.clear()
        polygons = clearLayers(polygons)
        polylines = clearLayers(polylines)
        circles = clearLayers(circles)
        map.remove()
      },
      setCenter(center) {
        map.setView(toLeaflet(center), map.getZoom())
      },
      setZoom(zoom) {
        map.setZoom(zoom)
      },
      setMarkers(nextMarkers: GeoMapMarker[], fitOptions?: { fitView?: boolean }) {
        const alive = new Set<string>()
        for (const item of nextMarkers) {
          alive.add(item.id)
          const existing = markerEntries.get(item.id)
          if (!existing) {
            const layer = buildMarker(item)
            layer.addTo(map)
            markerEntries.set(item.id, { layer, item })
            continue
          }
          // 位置/图标变化：简化为按 id 重建（与高德适配器的复用补间不同，Leaflet 侧首帧落位）。
          existing.layer.remove()
          const layer = buildMarker(item)
          layer.addTo(map)
          markerEntries.set(item.id, { layer, item })
        }
        markerEntries.forEach((entry, id) => {
          if (alive.has(id)) return
          entry.layer.remove()
          markerEntries.delete(id)
        })
        if (fitOptions?.fitView && markerEntries.size > 0) {
          const bounds = L.latLngBounds([...markerEntries.values()].map((entry) => toLeaflet(entry.item.position)))
          map.fitBounds(bounds, { padding: [80, 80], maxZoom: 19 })
        }
      },
      setPolygons(nextPolygons: GeoMapPolygon[]) {
        polygons = clearLayers(polygons)
        polygons = nextPolygons.map((item) =>
          L.polygon(item.path.map(toLeaflet), {
            color: item.strokeColor ?? '#67C587',
            weight: item.strokeWeight ?? 2,
            fillColor: item.fillColor ?? 'rgba(103, 197, 135, 0.12)',
            fillOpacity: item.fillOpacity ?? 0.35,
            dashArray: item.lineDash?.length ? item.lineDash.join(', ') : undefined,
            pane: paneFor(item.zIndex, 'polygon'),
          }).addTo(map),
        )
      },
      setPolylines(nextPolylines: GeoMapPolyline[]) {
        polylines = clearLayers(polylines)
        polylines = nextPolylines.map((item) =>
          L.polyline(item.path.map(toLeaflet), {
            color: item.strokeColor ?? '#56B9C8',
            weight: item.strokeWeight ?? 4,
            opacity: item.strokeOpacity ?? 0.85,
            dashArray: item.lineDash?.length ? item.lineDash.join(', ') : undefined,
            pane: paneFor(item.zIndex, 'polyline'),
          }).addTo(map),
        )
      },
      setCircles(nextCircles: GeoMapCircle[]) {
        circles = clearLayers(circles)
        circles = nextCircles.map((item) =>
          L.circle(toLeaflet(item.center), {
            radius: item.radiusMeters,
            color: item.strokeColor ?? 'rgba(100, 149, 237, 0.5)',
            weight: item.strokeWeight ?? 1,
            fillColor: item.fillColor ?? 'rgba(100, 149, 237, 0.06)',
            fillOpacity: item.fillOpacity ?? 0.2,
            pane: paneFor(item.zIndex, 'circle'),
          }).addTo(map),
        )
      },
      fitViewToPoints(points, padding = [72, 72, 72, 72]) {
        if (!points.length) return
        if (points.length === 1) {
          map.setView(toLeaflet(points[0]), 17)
          return
        }
        const bounds = L.latLngBounds(points.map(toLeaflet))
        map.fitBounds(bounds, { padding: [padding[0] ?? 72, padding[1] ?? 72], maxZoom: 19 })
      },
      resize() {
        map.invalidateSize()
      },
    }
  }
}
