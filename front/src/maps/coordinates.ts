export type GeoPoint = [number, number]

function outsideChina([lng, lat]: GeoPoint): boolean {
  return lng < 72 || lng > 137.7 || lat < 0.29 || lat > 55.83
}

/** Same datum transform as scripts/geo/osm_to_road_graph.py used by the road importer. */
export function wgs84ToGcj02(point: GeoPoint): GeoPoint {
  if (outsideChina(point)) return [...point]
  const [lng, lat] = point
  const x = lng - 105
  const y = lat - 35
  const pi = Math.PI
  let dlat = -100 + 2 * x + 3 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x))
  dlat += (20 * Math.sin(6 * x * pi) + 20 * Math.sin(2 * x * pi)) * 2 / 3
  dlat += (20 * Math.sin(y * pi) + 40 * Math.sin(y / 3 * pi)) * 2 / 3
  dlat += (160 * Math.sin(y / 12 * pi) + 320 * Math.sin(y * pi / 30)) * 2 / 3
  let dlng = 300 + x + 2 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x))
  dlng += (20 * Math.sin(6 * x * pi) + 20 * Math.sin(2 * x * pi)) * 2 / 3
  dlng += (20 * Math.sin(x * pi) + 40 * Math.sin(x / 3 * pi)) * 2 / 3
  dlng += (150 * Math.sin(x / 12 * pi) + 300 * Math.sin(x / 30 * pi)) * 2 / 3
  const a = 6378245
  const ee = 0.006693421622965943
  const radlat = lat / 180 * pi
  const magic = 1 - ee * Math.sin(radlat) ** 2
  const sqrtmagic = Math.sqrt(magic)
  return [
    lng + dlng * 180 / (a / sqrtmagic * Math.cos(radlat) * pi),
    lat + dlat * 180 / ((a * (1 - ee)) / (magic * sqrtmagic) * pi),
  ]
}

/** Iterative inverse keeps persisted GCJ-02 points aligned with WGS-84 tiles. */
export function gcj02ToWgs84(point: GeoPoint): GeoPoint {
  if (outsideChina(point)) return [...point]
  let result: GeoPoint = [...point]
  for (let iteration = 0; iteration < 8; iteration++) {
    const projected = wgs84ToGcj02(result)
    const deltaLng = projected[0] - point[0]
    const deltaLat = projected[1] - point[1]
    result = [result[0] - deltaLng, result[1] - deltaLat]
    if (Math.max(Math.abs(deltaLng), Math.abs(deltaLat)) < 1e-9) break
  }
  return result
}

export function toLeaflet(point: GeoPoint): GeoPoint {
  const [lng, lat] = gcj02ToWgs84(point)
  return [lat, lng]
}
