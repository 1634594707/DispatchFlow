/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_API_PROXY?: string
  readonly VITE_ADMIN_AUTH_ENABLED?: string
  readonly VITE_MAP_PROVIDER?: string
  readonly VITE_MAP_TILE_SOURCE?: string
  readonly VITE_MAP_TILE_URL?: string
  readonly VITE_MAP_ATTRIBUTION?: string
  readonly VITE_AMAP_KEY?: string
  readonly VITE_AMAP_SECURITY_CODE?: string
  readonly VITE_AMAP_DEFAULT_CENTER?: string
  readonly VITE_AMAP_DEFAULT_ZOOM?: string
  readonly VITE_MOBILE_API_KEY?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}

interface DispatchFlowRuntimeConfig {
  VITE_MAP_PROVIDER?: string
  VITE_MAP_TILE_SOURCE?: string
  VITE_MAP_TILE_URL?: string
  VITE_MAP_ATTRIBUTION?: string
  VITE_AMAP_KEY?: string
  VITE_AMAP_SECURITY_CODE?: string
  VITE_AMAP_DEFAULT_CENTER?: string
  VITE_AMAP_DEFAULT_ZOOM?: string
  VITE_MOBILE_API_KEY?: string
}

interface Window {
  __DISPATCHFLOW_RUNTIME_CONFIG__?: DispatchFlowRuntimeConfig
}
