import { expect, test, type Page } from '@playwright/test'

const api = (path: string) => `/api${path}`

function ok(data: unknown) {
  return { success: true, code: 'OK', message: 'ok', data }
}

/** 兜底 mock 必须最先注册：Playwright 路由为后注册优先（LIFO）。 */
async function installCatchAll(page: Page) {
  await page.route(api('/admin/**'), route => route.fulfill({ json: ok({ records: [], total: 0 }) }))
  await page.route(/\/(dev-sw|sw)\.js(\?.*)?$/, route =>
    route.fulfill({ contentType: 'application/javascript', body: 'self.addEventListener("install", () => self.skipWaiting())' }))
  await page.route(/\/manifest\.webmanifest(\?.*)?$/, route =>
    route.fulfill({ contentType: 'application/manifest+json', json: { name: 'DispatchFlow', icons: [] } }))
}

async function overrideAuthMe(page: Page, role: 'ADMIN' | 'VIEWER') {
  await page.addInitScript(([role]) => {
    sessionStorage.setItem('fsd_admin_token', 'e2e-token')
    sessionStorage.setItem('fsd_admin_user', JSON.stringify({ userId: 1, username: 'e2e', role, displayName: role }))
    sessionStorage.setItem('fsd_mobile_api_key', 'e2e-mobile-key')
  }, [role])
  await page.route(api('/admin/auth/me'), route =>
    route.fulfill({ json: ok({ userId: 1, username: 'e2e', role, displayName: role }) }))
}

test.use({ navigationTimeout: 30_000 })

/** 路线图 8.2：切换园区后，管理端查询必须携带新园区的 parkId。 */
test('park switch propagates selected parkId to admin queries', async ({ page }) => {
  await installCatchAll(page)
  await overrideAuthMe(page, 'ADMIN')
  await page.route(api('/admin/parks'), route => route.fulfill({ json: ok([
    { parkId: 1, parkName: '园区 L1', defaultPark: true },
    { parkId: 2, parkName: '二期园区', defaultPark: false },
  ]) }))

  const seenParkIds: (string | null)[] = []
  await page.route('**/api/admin/dispatch/workbench**', route => {
    seenParkIds.push(new URL(route.request().url()).searchParams.get('parkId'))
    return route.fulfill({ json: ok({ intervention: {}, fleetMetrics: {}, vehicles: [], pendingTasks: [], manualPendingTasks: [], openExceptions: [] }) })
  })

  await page.goto('/workbench')
  const selector = page.locator('.ant-select-selector').first()
  await expect(selector).toBeVisible()
  await selector.click()
  await page.waitForTimeout(500)
  await page.locator('.ant-select-item-option', { hasText: '二期园区' }).click()
  await page.waitForTimeout(800)

  await expect.poll(() => seenParkIds.filter(Boolean).pop()).toBe('2')
})

/**
 * P0-04：A 园区请求未完成时切到 B。B 先返回、A 后返回（且 A 的站点读取迟到失败），
 * 计数、任务池与地图图层都必须停在 B 的数据上，A 的迟到错误也不许覆盖 B。
 */
test('late responses from the previous park never overwrite the new park', async ({ page }) => {
  await installCatchAll(page)
  await overrideAuthMe(page, 'ADMIN')
  await page.route(api('/admin/parks'), route => route.fulfill({ json: ok([
    { parkId: 1, parkName: '园区 L1', defaultPark: true },
    { parkId: 2, parkName: '二期园区', defaultPark: false },
  ]) }))
  const delay = (ms: number) => new Promise(resolve => setTimeout(resolve, ms))

  await page.route('**/api/admin/dispatch/workbench**', async route => {
    const parkId = new URL(route.request().url()).searchParams.get('parkId')
    if (parkId === '1') {
      await delay(2_500)
      return route.fulfill({ json: ok({
        intervention: { pendingCount: 11, manualPendingCount: 1, openExceptionCount: 0, pendingTasks: [], manualPendingTasks: [], openExceptions: [] },
        fleetMetrics: { assignableVehicleCount: 1, pluggedStandbyCount: 0, chargingCount: 0, onlineVehicleCount: 1 },
        parkLayout: { parkingSpots: [] },
        vehicles: [],
      }) })
    }
    await delay(100)
    return route.fulfill({ json: ok({
      intervention: { pendingCount: 22, manualPendingCount: 2, openExceptionCount: 0, pendingTasks: [], manualPendingTasks: [], openExceptions: [] },
      fleetMetrics: { assignableVehicleCount: 2, pluggedStandbyCount: 0, chargingCount: 0, onlineVehicleCount: 2 },
      parkLayout: { parkingSpots: [] },
      vehicles: [],
    }) })
  })
  await page.route(api('/admin/dispatch/task-pool/query'), async route => {
    const parkId = String(route.request().postDataJSON()?.parkId)
    if (parkId === '1') {
      await delay(2_500)
      return route.fulfill({ json: ok({ records: [
        { taskId: 101, taskNo: 'TK-A', orderId: 201, status: 'PENDING', orderPriority: 'P1', waitMinutes: 1 },
      ], total: 1, pageNo: 1, pageSize: 20 }) })
    }
    await delay(100)
    return route.fulfill({ json: ok({ records: [
      { taskId: 202, taskNo: 'TK-B', orderId: 202, status: 'PENDING', orderPriority: 'P1', waitMinutes: 1 },
    ], total: 1, pageNo: 1, pageSize: 20 }) })
  })
  await page.route(api('/admin/park/geofences**'), route => route.fulfill({ json: ok([]) }))
  await page.route(api('/admin/park/layout**'), route => route.fulfill({ json: ok({ parkingSpots: [] }) }))
  await page.route(api('/admin/park/stations**'), async route => {
    const parkId = new URL(route.request().url()).searchParams.get('parkId')
    if (parkId === '1') {
      await delay(2_500)
      return route.fulfill({ status: 503, json: { success: false, code: 'STATIONS_DOWN', message: 'stations unavailable' } })
    }
    return route.fulfill({ json: ok([
      { parkId: 2, parkCode: 'PARK2', stationId: 601, stationCode: 'PARK2-PICK-01', stationName: '二期取货点', x: 100, y: 100, area: 'L1' },
    ]) })
  })

  await page.goto('/workbench')
  const selector = page.locator('.ant-select-selector').first()
  await expect(selector).toBeVisible()
  await selector.click()
  await page.waitForTimeout(300)
  await page.locator('.ant-select-item-option', { hasText: '二期园区' }).click()

  // B 的结果先到；A 的响应随后才回来
  await expect(page.locator('.pulse-metric', { hasText: '待派任务' })).toContainText('22', { timeout: 15_000 })
  await expect(page.getByText('TK-B')).toBeVisible({ timeout: 15_000 })
  await page.waitForTimeout(3_000)

  await expect(page.locator('.pulse-metric', { hasText: '待派任务' })).toContainText('22')
  await expect(page.getByText('TK-B')).toBeVisible()
  await expect(page.getByText('TK-A')).toHaveCount(0)
  // A 园区迟到的站点读取失败不能落到 B 的界面上
  await expect(page.getByText(/站点图层读取失败/)).toHaveCount(0)
})

/**
 * P1-01：服务端已建单但客户端没拿到响应时，刷新后必须能用原幂等键恢复同一订单，
 * 而不是生成新键重下一单。
 */
test('unconfirmed order submission survives reload and restores with the same key', async ({ page }) => {
  await installCatchAll(page)
  await overrideAuthMe(page, 'ADMIN')
  await page.route(api('/admin/parks'), route => route.fulfill({ json: ok([{ parkId: 1, parkName: '园区 L1', defaultPark: true }]) }))
  await page.route(api('/admin/park/layout**'), route => route.fulfill({ json: ok({ parkingSpots: [] }) }))
  await page.route(api('/admin/park/geofences**'), route => route.fulfill({ json: ok([]) }))
  await page.route(api('/admin/park/stations**'), route => route.fulfill({ json: ok([
    { stationId: 504, stationCode: 'PARK-PICK-01', stationName: '取货点', x: 100, y: 100, coordLng: 121.1, coordLat: 31.9, orderable: true },
    { stationId: 506, stationCode: 'PARK-DROP-01', stationName: '送货点', x: 800, y: 450, coordLng: 121.11, coordLat: 31.91, orderable: true },
  ]) }))
  await page.route(api('/admin/park/track**'), route => route.fulfill({ json: ok({ order: null, vehicle: null, recentOrders: [], activeCount: 0 }) }))

  const postedKeys: string[] = []
  let attempt = 0
  await page.route(api('/admin/park/orders'), async route => {
    if (route.request().method() !== 'POST') return route.fallback()
    attempt += 1
    postedKeys.push(JSON.parse(route.request().postData() ?? '{}').idempotencyKey)
    if (attempt === 1) {
      // 服务端可能已经建单，但响应在客户端丢失（网络中断）
      return route.abort('failed')
    }
    return route.fulfill({ json: ok({
      orderId: 5001, orderNo: 'MO-5001', orderStatus: 'WAITING_DISPATCH',
      taskId: 9001, taskNo: 'TK-9001', taskStatus: 'PENDING', vehicleId: null,
      message: 'ok', replayed: true,
    }) })
  })
  const trackOrderIds: (string | null)[] = []
  await page.route('**/api/admin/park/track**', route => {
    trackOrderIds.push(new URL(route.request().url()).searchParams.get('orderId'))
    return route.fulfill({ json: ok({ order: null, vehicle: null, recentOrders: [], activeCount: 0 }) })
  })

  await page.goto('/mobile/order')
  const submit = page.getByRole('button', { name: /确认下单/ })
  await expect(submit).toBeEnabled({ timeout: 20_000 })
  await submit.click()
  await expect(page.getByText('上次提交结果未确认')).toBeVisible({ timeout: 15_000 })

  await page.reload()
  await expect(page.getByText('上次提交结果未确认')).toBeVisible({ timeout: 15_000 })
  await page.getByRole('button', { name: '恢复提交' }).click()

  await expect(page.getByText(/已找回上次提交的原订单/)).toBeVisible({ timeout: 15_000 })
  expect(postedKeys).toHaveLength(2)
  expect(postedKeys[0]).toBe(postedKeys[1])
  await expect.poll(() => trackOrderIds.filter(Boolean).pop()).toBe('5001')
  await expect(page.getByText('上次提交结果未确认')).toHaveCount(0)
})

/** P2-01 用的历史订单快照：站点用 PARK-*，确保移动页的园区域过滤不会把它剔掉。 */
function historyOrder(orderId: number) {
  return {
    orderId,
    orderNo: `MO-${orderId}`,
    orderStatus: orderId % 2 === 0 ? 'COMPLETED' : 'WAITING_DISPATCH',
    taskId: orderId + 10000,
    taskNo: `TK-${orderId}`,
    taskStatus: orderId % 2 === 0 ? 'SUCCESS' : 'PENDING',
    vehicleId: null,
    vehicleCode: null,
    vehicleName: null,
    runtimeStage: orderId % 2 === 0 ? 'COMPLETED' : 'PENDING_ASSIGNMENT',
    pickupStation: {
      parkId: 1, parkCode: 'PARK', stationId: 504, stationCode: 'PARK-PICK-01',
      stationName: '取货点', x: 100, y: 100, coordLng: 121.1, coordLat: 31.9, area: 'PARK',
    },
    dropoffStation: {
      parkId: 1, parkCode: 'PARK', stationId: 506, stationCode: 'PARK-DROP-01',
      stationName: '送货点', x: 800, y: 450, coordLng: 121.11, coordLat: 31.91, area: 'PARK',
    },
    assignTime: null,
    startTime: null,
    finishTime: null,
    // 一笔明显超过 24 小时的终态单：个人历史不按整园快照的 24h 窗口截断
    updatedAt: '2025-12-31T08:00:00Z',
  }
}

/**
 * P2-01：我的订单按浏览器持久 clientId 分页查询，范围覆盖超过 24h 的终态单；
 * 加载更多要带 pageNo 递增，读取失败必须与空列表区分。
 */
test('personal order history pages by persistent client id and keeps old terminal orders', async ({ page }) => {
  await installCatchAll(page)
  await overrideAuthMe(page, 'ADMIN')
  await page.addInitScript(() => localStorage.setItem('fsd_mobile_client_id', 'client-aaaa-0001'))

  const requestedPages: { pageNo: string | null; clientId: string | null }[] = []
  await page.route('**/api/admin/park/orders/mine**', route => {
    const url = new URL(route.request().url())
    const pageNo = url.searchParams.get('pageNo')
    requestedPages.push({ pageNo, clientId: url.searchParams.get('clientId') })
    if (pageNo === '1') {
      return route.fulfill({ json: ok({
        records: Array.from({ length: 10 }, (_, i) => historyOrder(5001 + i)),
        total: 25, pageNo: 1, pageSize: 10,
      }) })
    }
    if (pageNo === '2') {
      return route.fulfill({ json: ok({
        records: Array.from({ length: 10 }, (_, i) => historyOrder(5011 + i)),
        total: 25, pageNo: 2, pageSize: 10,
      }) })
    }
    return route.fulfill({ json: ok({
      records: Array.from({ length: 5 }, (_, i) => historyOrder(5021 + i)),
      total: 25, pageNo: 3, pageSize: 10,
    }) })
  })

  await page.goto('/mobile/orders')
  await expect(page.getByText('#5001')).toBeVisible()
  await expect(page.getByText('加载更多（已加载 10/25）')).toBeVisible()

  await page.getByRole('button', { name: /加载更多/ }).click()
  await expect(page.getByText('#5011')).toBeVisible()
  await expect(page.getByText('加载更多（已加载 20/25）')).toBeVisible()

  expect(requestedPages.map((item) => item.pageNo)).toEqual(['1', '2'])
  expect(requestedPages.every((item) => item.clientId === 'client-aaaa-0001')).toBe(true)
})

test('personal order history distinguishes read failure from an empty list', async ({ page }) => {
  await installCatchAll(page)
  await overrideAuthMe(page, 'ADMIN')
  await page.addInitScript(() => localStorage.setItem('fsd_mobile_client_id', 'client-aaaa-0002'))
  let fail = true
  await page.route('**/api/admin/park/orders/mine**', route => {
    if (fail) {
      return route.fulfill({ status: 503, json: { success: false, code: 'ORDERS_DOWN', message: 'orders unavailable' } })
    }
    return route.fulfill({ json: ok({ records: [historyOrder(6001)], total: 1, pageNo: 1, pageSize: 10 }) })
  })

  await page.goto('/mobile/orders')
  await expect(page.getByText('订单读取失败')).toBeVisible()
  await expect(page.getByText('暂无订单')).toHaveCount(0)

  fail = false
  await page.getByRole('button', { name: '重试' }).click()
  await expect(page.getByText('#6001')).toBeVisible()
})

test('history order opens tracking and reuses its endpoints', async ({ page }) => {
  await installCatchAll(page)
  await overrideAuthMe(page, 'ADMIN')
  await page.addInitScript(() => localStorage.setItem('fsd_mobile_client_id', 'client-aaaa-0003'))
  await page.route('**/api/admin/park/orders/mine**', route => route.fulfill({ json: ok({
    records: [historyOrder(7001)], total: 1, pageNo: 1, pageSize: 10,
  }) }))

  await page.goto('/mobile/orders')
  await page.getByText('#7001').click()
  await expect(page).toHaveURL(/\/mobile\/order\?orderId=7001/)

  await page.goto('/mobile/orders')
  await page.getByRole('button', { name: '复用取送点' }).click()
  await expect(page).toHaveURL(/reusePickupLng=121\.1/)
  await expect(page).toHaveURL(/reuseDropoffLng=121\.11/)
})

/** 路线图 8.2/Phase 4：requiresAdmin 路由对 VIEWER 仅隐藏入口并重定向。 */
test('viewer role is redirected away from admin-only routes', async ({ page }) => {
  await installCatchAll(page)
  await overrideAuthMe(page, 'VIEWER')

  await page.goto('/system/users')

  await expect(page).toHaveURL(/\/workbench/, { timeout: 15_000 })
})

/** 路线图 8.2/3.3：重复点击下单不产生重复请求，且请求携带幂等键。 */
test('order submit carries idempotency key and rotates after success', async ({ page }) => {
  await installCatchAll(page)
  await overrideAuthMe(page, 'ADMIN')
  await page.route(api('/admin/parks'), route => route.fulfill({ json: ok([{ parkId: 1, parkName: '园区 L1', defaultPark: true }]) }))
  await page.route(api('/admin/park/layout**'), route =>
    route.fulfill({ json: ok({ parkId: 1, width: 1000, height: 600, centerLng: 121.1, centerLat: 31.9 }) }))
  await page.route(api('/admin/park/geofences**'), route => route.fulfill({ json: ok([]) }))
  await page.route(api('/admin/park/layout**'), route => route.fulfill({ json: ok({ parkingSpots: [] }) }))
  await page.route(api('/admin/park/stations**'), route => route.fulfill({ json: ok([
    { stationId: 504, stationCode: 'PARK-PICK-01', stationName: '取货点', x: 100, y: 100, coordLng: 121.1, coordLat: 31.9, orderable: true },
    { stationId: 506, stationCode: 'PARK-DROP-01', stationName: '送货点', x: 800, y: 450, coordLng: 121.11, coordLat: 31.91, orderable: true },
  ]) }))
  await page.route(api('/admin/park/orders**'), route => route.fulfill({ json: ok({ items: [], truncated: false }) }))
  // §16.3：这一页的追踪读已经合成一条 /track，所以"读侧挂了也不许挡住下单"这条注入跟着换过去
  await page.route(api('/admin/park/track**'), route => route.fulfill({ status: 503, json: { success: false } }))
  await page.route(api('/admin/park/vehicles**'), route => route.fulfill({ json: ok([
    { vehicleId: 1, vehicleCode: 'PARK-AV-01', linkMode: 'SIM', onlineStatus: 'ONLINE', dispatchStatus: 'IDLE', batteryLevel: 70, longitude: 121.105, latitude: 31.905 },
  ]) }))

  let orderPosts = 0
  let lastBody = ''
  await page.route(api('/admin/sse-ticket'), route => route.fulfill({ json: ok({ ticket: 't' }) }))
  await page.route('**/api/admin/park/orders', async route => {
    if (route.request().method() !== 'POST') return route.fallback()
    orderPosts++
    lastBody = route.request().postData() ?? ''
    await new Promise(resolve => setTimeout(resolve, 400))
    await route.fulfill({ json: ok({ orderId: 5001, orderNo: 'MO-5001', message: 'ok' }) })
  })

  const keys: string[] = []

  await page.goto('/mobile/order')
  const submit = page.getByRole('button', { name: /确认下单/ })
  await expect(submit).toBeEnabled({ timeout: 20_000 })

  // 第一次下单：请求必须携带幂等键（后端据此保证重复提交返回原订单）
  await submit.click()
  await expect(submit).toBeEnabled({ timeout: 15_000 })
  expect(orderPosts).toBe(1)
  expect(lastBody).toContain('idempotencyKey')
  expect(JSON.parse(lastBody)).toMatchObject({
    parkId: 1,
    pickupStationId: 504,
    dropoffStationId: 506,
  })
  keys.push(JSON.parse(lastBody).idempotencyKey)

  // 第二次下单意图：必须使用全新的幂等键，不得复用旧键
  await submit.click()
  await expect(submit).toBeEnabled({ timeout: 15_000 })
  expect(orderPosts).toBe(2)
  keys.push(JSON.parse(lastBody).idempotencyKey)
  expect(keys[0]).not.toBe(keys[1])
})