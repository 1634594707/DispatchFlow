import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import { getMapConfig } from '../config'
import { toLeaflet } from '../coordinates'
import type {
  GeoMapCircle,
  GeoMapHandle,
  GeoMapInitOptions,
  GeoMapMarker,
  GeoMapPolygon,
  GeoMapPolyline,
  MapProvider,
} from '../types'

/** Leaflet adapter. Converts business GCJ-02 geometry to WGS-84 tile coordinates. */
export class LeafletProvider implements MapProvider {
  readonly id = 'LEAFLET' as const

  isAvailable(): boolean {
    // Leaflet 本地构造不依赖外网；瓦片层为可选项，空背景仍可渲染点位与矢量。
    return true
  }

  async createMap(options: GeoMapInitOptions): Promise<GeoMapHandle> {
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

    const config = getMapConfig()
    const tileLayer = L.tileLayer(config.tileUrl, {
      minZoom: 3,
      maxZoom: 19,
      attribution: config.attribution,
    })
    tileLayer.on('tileerror', () => options.onBasemapStatusChange?.(false))
    tileLayer.on('tileload', () => options.onBasemapStatusChange?.(true))
    tileLayer.addTo(map)

    const markerEntries = new Map<string, { layer: L.Marker; item: GeoMapMarker }>()
    let polygons: L.Polygon[] = []
    let polylines: L.Polyline[] = []
    let circles: L.Circle[] = []

    const clearLayers = <T extends L.Layer>(layers: T[]): T[] => {
      layers.forEach((layer) => layer.remove())
      return []
    }

    const markerIcon = (item: GeoMapMarker): L.DivIcon => {
      const size = item.selected ? 44 : 36
      const host = document.createElement('div')
      host.style.cssText = 'position:relative;width:100%;height:100%'
      if (item.iconUrl) {
        const image = document.createElement('img')
        image.src = item.iconUrl
        image.alt = ''
        image.style.cssText = `width:100%;height:100%;transform:rotate(${item.heading ?? 0}deg)`
        host.append(image)
      } else {
        host.style.cssText += ';border-radius:50%;background:#56b9c8;border:2px solid #fff;box-sizing:border-box'
      }
      if ((item.aggregatedCount ?? 0) > 1) {
        const badge = document.createElement('span')
        badge.textContent = String(item.aggregatedCount)
        badge.style.cssText = 'position:absolute;top:-5px;right:-7px;min-width:18px;padding:2px;border-radius:10px;background:#163545;color:#fff;text-align:center;font:600 11px sans-serif'
        host.append(badge)
      }
      return L.divIcon({
        html: host,
        className: 'geo-map-marker',
        iconSize: [size, size],
        iconAnchor: [size / 2, size / 2],
      })
    }

    const updateLabel = (marker: L.Marker, item: GeoMapMarker) => {
      marker.unbindTooltip()
      const element = marker.getElement()
      if (element) {
        element.title = item.aggregatedLabels?.join('、') || item.label || item.id
        element.setAttribute('aria-label', element.title)
      }
      if (!item.label || item.showLabel === false) return
      const label = document.createElement('span')
      label.textContent = item.label
      marker.bindTooltip(label, {
        permanent: true,
        direction: item.labelDirection ?? 'top',
        offset: item.labelOffset ?? [0, -18],
      })
    }

    const markerOrder = (item: GeoMapMarker) =>
      item.selected ? 1000 : item.markerType === 'vehicle' ? 800 : 600

    const buildMarker = (item: GeoMapMarker): L.Marker => {
      const marker = L.marker(toLeaflet(item.position), {
        icon: markerIcon(item),
        title: item.label ?? item.id,
        zIndexOffset: markerOrder(item),
      })
      marker.on('click', () => {
        const current = markerEntries.get(item.id)
        options.onMarkerClick?.(current ? current.item : item)
      })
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
            updateLabel(layer, item)
            markerEntries.set(item.id, { layer, item })
            continue
          }
          const previous = existing.item
          existing.layer.setLatLng(toLeaflet(item.position))
          const iconChanged = previous.iconUrl !== item.iconUrl || previous.selected !== item.selected
            || previous.heading !== item.heading || previous.aggregatedCount !== item.aggregatedCount
          if (iconChanged) {
            existing.layer.setIcon(markerIcon(item))
          }
          existing.layer.setZIndexOffset(markerOrder(item))
          if (iconChanged || previous.label !== item.label || previous.showLabel !== item.showLabel
            || previous.labelDirection !== item.labelDirection || previous.labelOffset !== item.labelOffset
            || previous.aggregatedLabels !== item.aggregatedLabels) {
            updateLabel(existing.layer, item)
          }
          existing.item = item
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
        map.fitBounds(bounds, {
          paddingTopLeft: [padding[3] ?? 72, padding[0] ?? 72],
          paddingBottomRight: [padding[1] ?? 72, padding[2] ?? 72],
          maxZoom: 19,
        })
      },
      resize() {
        map.invalidateSize()
      },
    }
  }
}
