import { test, expect, type Page } from '@playwright/test'

/**
 * §6.5：逐页"首屏请求预算 + 静置不涨 + 无重复端点 + 无重连风暴"。
 *
 * 这组数字是 2026-09-22 用一次性探针在"SSE 建连正常"前提下实测出来的（不是估算）。
 * 探针同时暴露了三处真实浪费，本用例是它们的回归闸门：
 *   1. `realtime` store 用 `parkScope.$subscribe` 监听整个 state —— 连 `loading`/`parks`
 *      的写入都算一次"换园区"，冷加载就把 SSE 拆了重建（实测 4~5 次建连），
 *      每次拆除还会同步回调 onClose ⇒ 被判成断线、立刻全量重拉一遍角标数据。
 *   2. 布局角标与页面首屏在同一帧各要一次 workbench/summary —— 现在并发合并（/workbench 13→7）。
 *   3. `useParkMetadata` 自带 onMounted 又被客户页面 refresh() 一次；`loadParks` 同理（Tracking 页 /parks ×2）。
 *
 * 前提：`GLOBAL_TRIO` 三件出现在每个页面，是侧边栏角标（待派/异常/离线车）的代价，不是页面自己的取数。
 */

const api = (path: string) => {
  const apiPath = `/api${path}`
  if (apiPath.includes('**')) {
    const prefix = apiPath.replace(/\*\*/g, '')
    return (url: URL) => url.pathname.startsWith(prefix)
  }
  return (url: URL) => url.pathname === apiPath
}

function ok(data: unknown) {
  return { success: true, code: 'OK', message: 'ok', data }
}

// 与"页面查了几件事"无关：鉴权、通知、健康、操作日志
const INFRA = /\/admin\/(auth\/me|notifications|system\/health|operate-log)/
// 实时通道与换票：单独按"建连次数"计，不进请求预算
const STREAM = /\/admin\/(dispatch\/stream|fleet\/telemetry\/stream|sse-ticket)/

const GLOBAL_TRIO = [
  'GET /api/admin/dispatch/workbench',
  'GET /api/admin/dashboard/summary',
  'POST /api/admin/dispatch/task-pool/query',
]

interface PageBudget {
  route: string
  /** 页面自己的取数；GLOBAL_TRIO 由用例自动并入预算 */
  own: string[]
  /** 允许的实时通道建连次数（一次建连 = 换票 + 开流） */
  maxStreamHandshakes: number
}

const BUDGETS: PageBudget[] = [
  { route: '/workbench', own: ['GET /api/admin/park/metadata', 'GET /api/admin/park/geofences', 'GET /api/admin/park/stations', 'GET /api/admin/park/layout', 'GET /api/admin/parks', 'GET /api/admin/dispatch/strategy/effective-policy'], maxStreamHandshakes: 2 },
  { route: '/tasks', own: ['POST /api/admin/tasks/query', 'GET /api/admin/parks'], maxStreamHandshakes: 2 },
  { route: '/orders', own: ['POST /api/admin/orders/query', 'GET /api/admin/parks'], maxStreamHandshakes: 2 },
  { route: '/analytics', own: [
    'GET /api/admin/analytics/efficiency',
    'GET /api/admin/analytics/exceptions',
    'GET /api/admin/analytics/daily-summary',
    'GET /api/admin/analytics/chain-kpi',
    'GET /api/admin/analytics/peak-compare',
    'GET /api/admin/analytics/park-comparison',
    'GET /api/admin/analytics/station-hourly',
    'GET /api/admin/parks',
  ], maxStreamHandshakes: 2 },
  { route: '/vehicles', own: ['POST /api/admin/vehicles/query', 'GET /api/admin/parks'], maxStreamHandshakes: 2 },
  { route: '/gis/park-overview', own: [
    'GET /api/admin/park/metadata',
    'GET /api/admin/station-service-positions/map-versions/active',
    'GET /api/admin/parks',
    'GET /api/admin/park/overview',
    'GET /api/admin/park/vehicles',
    'GET /api/admin/park/orders',
    'GET /api/admin/park/geofences',
    'GET /api/admin/park/stations',
    'GET /api/admin/park/layout',
  ], maxStreamHandshakes: 2 },
  { route: '/vehicle-tracking?mode=geo', own: [
    'GET /api/admin/parks',
    'GET /api/admin/park/layout',
    'GET /api/admin/park/vehicles',
    'GET /api/admin/park/orders',
    'GET /api/admin/park/geofences',
    'GET /api/admin/vertical/peak-mode',
    'GET /api/admin/park/road-route/health',
  ], maxStreamHandshakes: 4 },
]

async function seed(page: Page) {
  await page.addInitScript(() => {
    sessionStorage.setItem('fsd_admin_token', 'e2e-budget-token')
    sessionStorage.setItem('fsd_admin_user', JSON.stringify({ userId: 1, username: 'admin', role: 'ADMIN', displayName: 'admin' }))
  })
  await page.route(api('/admin/auth/me'), (r) => r.fulfill({ json: ok({ userId: 1, username: 'admin', role: 'ADMIN', displayName: 'admin' }) }))
  await page.route(api('/admin/**'), (route) => {
    const url = new URL(route.request().url())
    if (url.pathname.endsWith('/query') || url.pathname.includes('/list')) {
      return route.fulfill({ json: ok({ records: [], total: 0, pageNo: 1, pageSize: 10 }) })
    }
    return route.fulfill({ json: ok({}) })
  })
  await page.route(api('/admin/parks'), (r) => r.fulfill({ json: ok([{ parkId: 1, parkCode: 'PARK', parkName: '园区 L1', defaultPark: true }]) }))
  await page.route(api('/admin/dispatch/workbench'), (r) => r.fulfill({ json: ok({
    intervention: { pendingCount: 0, manualPendingCount: 0, openExceptionCount: 0, pendingTasks: [], manualPendingTasks: [], openExceptions: [] },
    fleetMetrics: { assignableVehicleCount: 2, pluggedStandbyCount: 0, chargingCount: 0, onlineVehicleCount: 2 },
    parkLayout: { parkId: 1, width: 1600, height: 1854, centerLng: 121.093236, centerLat: 31.937344 },
    vehicles: [],
  }) }))
  await page.route(/\/manifest\.webmanifest(\?.*)?$/, (r) => r.fulfill({ contentType: 'application/manifest+json', json: { name: 'DispatchFlow', icons: [] } }))
  await page.route(/\/(dev-sw|sw)\.js(\?.*)?$/, (r) => r.fulfill({ contentType: 'application/javascript', body: 'self.addEventListener("install", () => self.skipWaiting())' }))
  // 最后注册才盖得过 /admin/**：把流永久挂起 —— 既不触发重连风暴，也不触发降级兜底轮询，
  // 于是量到的是"SSE 正常"这一生产常态，而不是"流必断"的额外代价。
  await page.route(/\/admin\/(dispatch\/stream|fleet\/telemetry\/stream)/, () => new Promise<void>(() => {}))
}

for (const budget of BUDGETS) {
  test(`${budget.route} 首屏请求在预算内、无重复、静置不涨`, async ({ page }) => {
    test.setTimeout(60_000)
    await seed(page)

    const hits: string[] = []
    let handshakes = 0
    page.on('request', (request) => {
      const url = new URL(request.url())
      if (!url.pathname.startsWith('/api/admin/')) return
      if (STREAM.test(url.pathname)) {
        handshakes += 1
        return
      }
      if (INFRA.test(url.pathname)) return
      hits.push(`${request.method()} ${url.pathname}`)
    })

    await page.goto(budget.route, { waitUntil: 'domcontentloaded' })
    await page.waitForTimeout(3_500)
    const firstPaint = [...hits]
    await page.waitForTimeout(8_000)

    const allowed = [...budget.own, ...GLOBAL_TRIO]
    const unexpected = firstPaint.filter((name) => !allowed.includes(name))
    const counts = new Map<string, number>()
    for (const name of firstPaint) counts.set(name, (counts.get(name) ?? 0) + 1)
    const repeated = [...counts.entries()].filter(([, n]) => n > 1).map(([name, n]) => `${name} ×${n}`)

    expect(unexpected, `首屏出现预算外端点：${unexpected.join(', ')}`).toEqual([])
    expect(repeated, `同一端点被重复请求：${repeated.join(', ')}`).toEqual([])
    expect(firstPaint.length).toBeLessThanOrEqual(allowed.length)
    expect(handshakes, '实时通道建连次数（换票+开流）超出预算').toBeLessThanOrEqual(budget.maxStreamHandshakes)
    // 静置 8 s 不许长出新请求：定时器/重连在"流正常"时不该自己拉数据
    expect(hits.length, `静置后新增：${hits.slice(firstPaint.length).join(', ')}`).toBe(firstPaint.length)
  })
}

/**
 * 移动追踪页的轮询预算（§16.3）。
 *
 * 它不进上面那张表：那一组断言里有"静置 8 s 不许长出新请求"，而这一页是**有意**每 1.5 s 轮一次的。
 * 所以要钉的是另一件事：这一页每拍只许打 `/park/track` 一条，**不许**再回去读整园快照 ——
 * 那两条整园接口一次轮询实测搬 209 KB（35 台车各带三条折线 + 全表读出来的订单列表），
 * 而用户要看的只有"我这一单和派给我的那台车"。
 */
test('移动追踪页只轮询 /park/track，不再读整园 orders/vehicles', async ({ page }) => {
  test.setTimeout(60_000)
  await seed(page)
  // seed 的通用 `/admin/**` 兜底回的是对象 `{}`，而这一页把 stations/geofences 当数组过滤 ——
  // 首屏就会在 onMounted 里抛掉、根本走不到轮询。这一条测的是轮询预算，所以先把这两样给成数组。
  await page.route(api('/admin/park/stations**'), (route) => route.fulfill({ json: ok([]) }))
  await page.route(api('/admin/park/geofences**'), (route) => route.fulfill({ json: ok([]) }))
  await page.route(api('/admin/park/track**'), (route) =>
    route.fulfill({ json: ok({ order: null, vehicle: null, recentOrders: [], activeCount: 0 }) }),
  )

  const paths: string[] = []
  page.on('request', (request) => {
    const url = new URL(request.url())
    if (url.pathname.startsWith('/api/admin/')) paths.push(url.pathname)
  })

  await page.goto('/mobile/order', { waitUntil: 'domcontentloaded' })
  await page.waitForTimeout(6_000) // 至少走完三拍轮询

  const wholePark = paths.filter(
    (p) => p === '/api/admin/park/orders' || p === '/api/admin/park/vehicles',
  )
  expect(wholePark, `移动页又在轮询整园快照：${[...new Set(wholePark)].join(', ')}`).toEqual([])
  const trackHits = paths.filter((p) => p === '/api/admin/park/track').length
  expect(
    trackHits,
    `移动页没有按节拍轮询 /park/track（聚合读没接上？实际打到的端点：${[...new Set(paths)].join(', ') || '（一个都没有）'}）`,
  ).toBeGreaterThanOrEqual(2)
  // P0-02：初始化与下单后刷新必须共用一条轮询链；两条链会让 6 s 内的请求数直接翻倍。
  expect(trackHits, `6 s 内 /park/track 打了 ${trackHits} 次，疑似存在第二条轮询链`).toBeLessThanOrEqual(5)
})

/** P0-02 用的订单快照：追踪面板要渲染的字段给全，避免假数据形状带来的噪声。 */
function trackingOrder(orderId: number, orderNo: string) {
  const station = (stationId: number, stationCode: string, stationName: string) => ({
    parkId: 1,
    parkCode: 'PARK',
    stationId,
    stationCode,
    stationName,
    x: 100,
    y: 100,
    coordLng: 121.1,
    coordLat: 31.9,
    area: 'L1',
  })
  return {
    orderId,
    orderNo,
    orderStatus: 'WAITING_DISPATCH',
    taskId: null,
    taskNo: null,
    taskStatus: null,
    vehicleId: null,
    vehicleCode: null,
    vehicleName: null,
    runtimeStage: 'PENDING_ASSIGN',
    pickupStation: station(504, 'PARK-PICK-01', '取货点'),
    dropoffStation: station(506, 'PARK-DROP-01', '送货点'),
    assignTime: null,
    startTime: null,
    finishTime: null,
    updatedAt: null,
  }
}

async function mockTrackingPage(page: Page) {
  await page.route(api('/admin/park/stations**'), (route) => route.fulfill({ json: ok([]) }))
  await page.route(api('/admin/park/geofences**'), (route) => route.fulfill({ json: ok([]) }))
  await page.route(api('/admin/park/layout**'), (route) => route.fulfill({ json: ok({ parkingSpots: [] }) }))
}

/** 一次网络失败后仍钉住原单：恢复后的下一拍继续问同一 orderId（P0-02）。 */
test('追踪请求失败后保留原单并继续查询同一订单', async ({ page }) => {
  test.setTimeout(60_000)
  await seed(page)
  await mockTrackingPage(page)
  const requestedOrderIds: (string | null)[] = []
  let calls = 0
  await page.route(api('/admin/park/track**'), (route) => {
    calls += 1
    requestedOrderIds.push(new URL(route.request().url()).searchParams.get('orderId'))
    if (calls === 2) {
      return route.fulfill({ status: 503, json: { success: false, code: 'TRACK_DOWN', message: 'track unavailable' } })
    }
    return route.fulfill({ json: ok({ order: trackingOrder(5001, 'MO-5001'), vehicle: null, recentOrders: [], activeCount: 1 }) })
  })

  await page.goto('/mobile/order?orderId=5001', { waitUntil: 'domcontentloaded' })
  await expect(page.getByText('MO-5001')).toBeVisible({ timeout: 15_000 })
  // 第二拍失败，第三拍恢复；恢复后必须继续带着 5001 去问
  await expect.poll(() => requestedOrderIds.length, { timeout: 15_000 }).toBeGreaterThanOrEqual(3)
  expect(requestedOrderIds.slice(2).filter((id) => id !== null)).toEqual(
    requestedOrderIds.slice(2).filter((id) => id !== null).map(() => '5001'),
  )
  await expect(page.getByText('MO-5001')).toBeVisible()
})

test('连续追踪失败显示最后更新时间，恢复后清除断线提示', async ({ page }) => {
  test.setTimeout(60_000)
  await seed(page)
  await mockTrackingPage(page)
  let calls = 0
  await page.route(api('/admin/park/track**'), (route) => {
    calls += 1
    if (calls >= 2 && calls <= 4) {
      return route.fulfill({ status: 503, json: { success: false, code: 'TRACK_DOWN', message: 'track unavailable' } })
    }
    return route.fulfill({ json: ok({ order: trackingOrder(5001, 'MO-5001'), vehicle: null, recentOrders: [], activeCount: 1 }) })
  })

  await page.goto('/mobile/order?orderId=5001', { waitUntil: 'domcontentloaded' })
  const freshness = page.locator('.tracking-freshness')
  await expect(freshness).toContainText('追踪信息最近更新于', { timeout: 15_000 })
  const lastSuccessfulUpdate = await freshness.innerText()

  await expect(page.getByText('追踪连接中断')).toBeVisible({ timeout: 25_000 })
  await expect(freshness).toHaveText(lastSuccessfulUpdate)
  await expect(page.locator('.panel-title')).toHaveText('已接单，正在安排车辆')

  await expect(page.getByText('追踪连接中断')).toBeHidden({ timeout: 20_000 })
  await expect(freshness).not.toHaveText(lastSuccessfulUpdate)
  expect(calls).toBeGreaterThanOrEqual(5)
})

test('失败、取消和完成订单显示各自的终态说明与操作', async ({ page }) => {
  await seed(page)
  await mockTrackingPage(page)
  let stage = 'FAILED'
  await page.route(api('/admin/park/track**'), (route) => {
    const order = {
      ...trackingOrder(5001, 'MO-5001'),
      orderStatus: stage,
      runtimeStage: stage,
      failReasonMsg: stage === 'FAILED' ? '取货点暂不可用' : null,
      finishTime: stage === 'COMPLETED' ? '2026-12-25T10:30:00' : null,
    }
    return route.fulfill({ json: ok({ order, vehicle: null, recentOrders: [], activeCount: 0 }) })
  })

  await page.goto('/mobile/order?orderId=5001', { waitUntil: 'domcontentloaded' })
  await expect(page.locator('.panel-title')).toHaveText('配送失败')
  await expect(page.getByText('配送未能完成。取货点暂不可用')).toBeVisible()
  await expect(page.getByRole('button', { name: '重新下单' })).toBeVisible()
  await expect(page.locator('.timeline')).toHaveCount(0)
  await expect(page.locator('.map-shell')).toHaveCount(0)

  stage = 'CANCELLED'
  await page.reload({ waitUntil: 'domcontentloaded' })
  await expect(page.locator('.panel-title')).toHaveText('订单已取消')
  await expect(page.getByText('此订单已取消，如仍需配送，可重新下单。')).toBeVisible()
  await expect(page.getByText('已取消', { exact: true })).toBeVisible()
  await expect(page.locator('.timeline')).toHaveCount(0)

  stage = 'COMPLETED'
  await page.reload({ waitUntil: 'domcontentloaded' })
  await expect(page.locator('.panel-title')).toHaveText('配送已完成')
  await expect(page.getByText(/完成时间.*10:30/)).toBeVisible()
  await expect(page.getByRole('button', { name: '再下一单' })).toBeVisible()
  await expect(page.locator('.timeline')).toHaveCount(1)
})

/** 快速 A→B 切换时，A 的迟到响应不能覆盖 B（P0-02）。 */
test('迟到的旧订单响应不会覆盖刚切换的新订单', async ({ page }) => {
  test.setTimeout(60_000)
  await seed(page)
  await mockTrackingPage(page)
  const requestedOrderIds: (string | null)[] = []
  let calls = 0
  await page.route(api('/admin/park/track**'), async (route) => {
    calls += 1
    const requested = new URL(route.request().url()).searchParams.get('orderId')
    requestedOrderIds.push(requested)
    const orderA = trackingOrder(5001, 'MO-5001')
    const orderB = trackingOrder(5002, 'MO-5002')
    const recentOrders = [
      { orderId: 5001, orderNo: 'MO-5001', orderStatus: 'WAITING_DISPATCH', runtimeStage: 'PENDING_ASSIGN', vehicleId: null, pickupStationCode: 'PARK-PICK-01', pickupStationArea: 'PARK', dropoffStationCode: 'PARK-DROP-01', dropoffStationArea: 'PARK' },
      { orderId: 5002, orderNo: 'MO-5002', orderStatus: 'WAITING_DISPATCH', runtimeStage: 'PENDING_ASSIGN', vehicleId: null, pickupStationCode: 'PARK-PICK-01', pickupStationArea: 'PARK', dropoffStationCode: 'PARK-DROP-01', dropoffStationArea: 'PARK' },
    ]
    if (calls === 2) {
      // A 的第二拍故意迟到：用户在这期间切到了 B
      await new Promise((resolve) => setTimeout(resolve, 3_000))
      return route.fulfill({ json: ok({ order: orderA, vehicle: null, recentOrders, activeCount: 2 }) })
    }
    const order = requested === '5002' ? orderB : orderA
    return route.fulfill({ json: ok({ order, vehicle: null, recentOrders, activeCount: 2 }) })
  })

  await page.goto('/mobile/order?orderId=5001', { waitUntil: 'domcontentloaded' })
  await expect(page.locator('.panel-sub')).toHaveText('MO-5001', { timeout: 15_000 })
  await expect(page.getByRole('button', { name: 'MO-5002' })).toBeVisible({ timeout: 15_000 })
  // 等 A 的第二拍（迟到 3 s）真正发出后再切到 B
  await expect.poll(() => requestedOrderIds.length, { timeout: 15_000 }).toBeGreaterThanOrEqual(2)
  await page.getByRole('button', { name: 'MO-5002' }).click()

  await expect(page.locator('.panel-sub')).toHaveText('MO-5002', { timeout: 15_000 })
  await page.waitForTimeout(4_000) // 让 A 的迟到响应落地
  await expect(page.locator('.panel-sub')).toHaveText('MO-5002')
})
