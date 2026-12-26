// Copy to runtime-config.js on the server (same directory as index.html).
// Nginx: add `location = /runtime-config.js { add_header Cache-Control "no-store"; }`
window.__DISPATCHFLOW_RUNTIME_CONFIG__ = {
  VITE_MAP_PROVIDER: 'LEAFLET',
  VITE_MAP_DEFAULT_CENTER: '121.080354,31.961977',
  VITE_MAP_DEFAULT_ZOOM: '15',
  VITE_MAP_TILE_URL: 'https://tile.openstreetmap.org/{z}/{x}/{y}.png',
  VITE_MAP_ATTRIBUTION: '&copy; OpenStreetMap contributors',
  VITE_MOBILE_API_KEY: 'your-mobile-api-key',
}
