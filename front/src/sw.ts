/// <reference lib="webworker" />
import { cleanupOutdatedCaches, createHandlerBoundToURL, precacheAndRoute } from 'workbox-precaching'
import { NavigationRoute, registerRoute } from 'workbox-routing'
import { NetworkFirst, StaleWhileRevalidate } from 'workbox-strategies'
import { ExpirationPlugin } from 'workbox-expiration'

declare const self: ServiceWorkerGlobalScope

// Precache static assets
precacheAndRoute(self.__WB_MANIFEST)
cleanupOutdatedCaches()

// SPA fallback — serve index.html for all navigation requests
const handler = createHandlerBoundToURL('/index.html')
const navigationRoute = new NavigationRoute(handler, {
  denylist: [/^\/api\//],
})
registerRoute(navigationRoute)

// /runtime-config.js 是部署期配置：不进预缓存，也不走静态资源 SWR，
// 否则改了 Key 之后旧 Service Worker 仍会返回缓存里的空配置。
// 这里用 NetworkFirst，优先拿线上最新配置，离线时保留 5 分钟兜底。
registerRoute(
  ({ url }) => url.pathname === '/runtime-config.js',
  new NetworkFirst({
    cacheName: 'runtime-config',
    networkTimeoutSeconds: 3,
    plugins: [
      new ExpirationPlugin({
        maxEntries: 1,
        maxAgeSeconds: 60 * 5,
      }),
    ],
  }),
)

// API cache: NetworkFirst with timeout
// P1-3 安全加固：仅缓存 GET 只读请求，排除敏感路径，缩短缓存时长
registerRoute(
  ({ url, request }) => {
    if (request.method !== 'GET') return false
    const path = url.pathname
    // 排除认证、用户管理、操作日志等敏感路径
    if (/^\/api\/auth\//.test(path)) return false
    if (/^\/api\/admin\/users\//.test(path)) return false
    if (/^\/api\/admin\/operate-log\//.test(path)) return false
    // 仅缓存只读查询接口
    return /^\/api\/(park|vehicle|dashboard|station|infrastructure|analytics)\//.test(path)
  },
  new NetworkFirst({
    cacheName: 'api-cache',
    plugins: [
      new ExpirationPlugin({
        maxEntries: 50,
        maxAgeSeconds: 60 * 60, // 1 hour
      }),
    ],
    networkTimeoutSeconds: 10,
  }),
)

// Static assets: StaleWhileRevalidate
// 预缓存只含应用外壳，路由块/字体在首次访问时进入此缓存；拆包后块数增多，上限放宽到 200
registerRoute(
  /\.(?:js|css|svg|png|ico|woff2?)$/,
  new StaleWhileRevalidate({
    cacheName: 'static-assets',
    plugins: [
      new ExpirationPlugin({
        maxEntries: 200,
        maxAgeSeconds: 60 * 60 * 24 * 30, // 30 days
      }),
    ],
  }),
)

// 阶段七 7.6：高德地图瓦片离线缓存。
// 使用 StaleWhileRevalidate 策略：优先使用缓存瓦片（弱网/离线可用），
// 同时在后台更新缓存。高德瓦片域名包括 webapi.amap.com、*.autonavi.com 等。
// 缓存上限 500 张瓦片，过期 30 天（瓦片更新频率低）。
registerRoute(
  ({ url }) => {
    const host = url.hostname.toLowerCase()
    return host.endsWith('.amap.com')
        || host.endsWith('.autonavi.com')
        || host === 'webapi.amap.com'
        || host === 'restapi.amap.com'
  },
  new StaleWhileRevalidate({
    cacheName: 'amap-tiles-cache',
    plugins: [
      new ExpirationPlugin({
        maxEntries: 500,
        maxAgeSeconds: 60 * 60 * 24 * 30, // 30 天
      }),
    ],
  }),
)

// ── Push Notifications ──────────────────────────────────────────

self.addEventListener('push', (event) => {
  if (!event.data) return

  try {
    const data = event.data.json()
    const { title, body, icon, badge, tag, data: payload } = data

    const options: NotificationOptions = {
      body: body || '',
      icon: icon || '/icons/icon-192x192.svg',
      badge: badge || '/badge-72x72.svg',
      tag: tag || 'dispatchflow-notification',
      vibrate: [200, 100, 200],
      requireInteraction: true,
      data: payload || {},
    }

    event.waitUntil(
      self.registration.showNotification(title || 'DispatchFlow', options),
    )
  } catch {
    // Fallback: show raw text if not JSON
    event.waitUntil(
      self.registration.showNotification(event.data.text(), {
        icon: '/icons/icon-192x192.svg',
        badge: '/badge-72x72.svg',
      }),
    )
  }
})

self.addEventListener('notificationclick', (event) => {
  event.notification.close()

  const clickTarget = event.notification.data?.url || '/workbench'

  event.waitUntil(
    self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((clientList) => {
      // Focus existing tab if available
      for (const client of clientList) {
        if (client.url.includes(self.location.origin) && 'focus' in client) {
          client.postMessage({ type: 'NOTIFICATION_CLICK', data: event.notification.data })
          return client.focus()
        }
      }
      // Open new tab
      return self.clients.openWindow(clickTarget)
    }),
  )
})

self.addEventListener('message', (event) => {
  if (event.data?.type === 'SKIP_WAITING') {
    self.skipWaiting()
  }
})

export {}