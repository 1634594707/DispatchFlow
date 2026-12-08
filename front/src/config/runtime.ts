/**
 * 读取部署期配置：优先使用 /runtime-config.js 注入的 window 配置，
 * 其次回退到构建时 Vite 环境变量。
 *
 * 这样同一份构建产物可以在不同环境通过 runtime-config.js 热换 Key，
 * 不需要重新打包；Service Worker 也不会再缓存这份配置。
 */
export function readRuntimeConfigValue(key: keyof DispatchFlowRuntimeConfig): string {
  const runtimeValue = window.__DISPATCHFLOW_RUNTIME_CONFIG__?.[key]
  if (typeof runtimeValue === 'string' && runtimeValue.trim()) {
    return runtimeValue.trim()
  }
  const envValue = import.meta.env[key as keyof ImportMetaEnv]
  return typeof envValue === 'string' ? envValue.trim() : ''
}
