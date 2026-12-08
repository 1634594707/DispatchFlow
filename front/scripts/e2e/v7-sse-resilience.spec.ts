import { expect, test, type Page } from '@playwright/test'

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

async function seedAdminSession(page: Page) {
  await page.addInitScript(() => {
    sessionStorage.setItem('fsd_admin_token', 'e2e-admin-token')
    sessionStorage.setItem('fsd_admin_user', JSON.stringify({ userId: 1, username: 'admin', role: 'ADMIN', displayName: 'admin' }))
  })
  await page.route(api('/admin/auth/me'), route =>
    route.fulfill({ json: ok({ userId: 1, username: 'admin', role: 'ADMIN', displayName: 'admin' }) }))
}

async function installCatchAll(page: Page) {
  await page.route(api('/admin/**'), route => route.fulfill({ json: ok({ records: [], total: 0 }) }))
}

/** 路线图 8.1/8.2：SSE 断连后顶栏进入降级模式（假时钟加速 10 次退避重试）。 */
test('SSE stream failure drives header into degraded mode', async ({ page }) => {
  await seedAdminSession(page)
  await installCatchAll(page)
  await page.route(api('/admin/sse-ticket'), route =>
    route.fulfill({ json: ok({ ticket: 'e2e-ticket' }) }))
  // 阻断 SSE 流：每次连接尝试立即失败
  await page.route('**/api/admin/dispatch/stream**', route => route.abort())

  await page.clock.install()
  await page.goto('/workbench')

  const status = page.getByTestId('realtime-status')
  await expect(status).toBeVisible()
  // 初始未连接：不出现在线态
  await expect(status.locator('.stream-indicator.online')).toHaveCount(0)

  // 快进约 200s：烧完 10 次指数退避（1..30s 封顶）触发 onClose → 降级
  for (let i = 0; i < 20; i++) {
    await page.clock.runFor(15_000)
    await page.waitForTimeout(50)
  }

  await expect(status).toContainText('降级')
})

/**
 * 路线图 8.2：流开 ⇒ 实时态；流挂 ⇒ 降级态（两个方向都断言）。
 *
 * 这里必须换一个可控的 EventSource 双替身：`page.route` 的 `fulfill` 会把响应头、响应体
 * 一次性交给浏览器，EventSource 只能"开一下就立刻关闭"，在线窗口是毫秒级 —— 原来那条
 * 用例其实是靠 store 里多余的拆线抖动蹭到在线态的，一旦拆线次数收敛就再也抓不住。
 * 真实浏览器里的 SSE 行为由上一条用例（abort 真实请求）与 v12 的建连次数闸门负责。
 */
/** 可编程 EventSource：既能切换 open/fail，也能派发后端 typed 事件（snapshot/refresh）。 */
async function installControllableEventSource(page: Page) {
  await page.addInitScript(() => {
    interface Emittable {
      emit(name: string, payload: unknown): void
      emitOpen(): void
      emitFail(): void
    }
    const instances: Emittable[] = []
    class ControllableEventSource {
      static CONNECTING = 0
      static OPEN = 1
      static CLOSED = 2
      readyState = 0
      onopen: ((ev: unknown) => void) | null = null
      onerror: ((ev: unknown) => void) | null = null
      readonly listeners = new Map<string, ((event: unknown) => void)[]>()
      constructor() { instances.push(this) }
      addEventListener(name: string, handler: (event: unknown) => void) {
        this.listeners.set(name, [...(this.listeners.get(name) ?? []), handler])
      }
      removeEventListener(name: string, handler: (event: unknown) => void) {
        this.listeners.set(name, (this.listeners.get(name) ?? []).filter((item) => item !== handler))
      }
      close() { this.readyState = 2 }
      emitOpen() {
        this.readyState = 1
        this.onopen?.({ type: 'open' })
      }
      emitFail() {
        this.readyState = 2
        this.onerror?.({ type: 'error' })
      }
      emit(name: string, payload: unknown) {
        for (const handler of this.listeners.get(name) ?? []) {
          handler({ data: JSON.stringify(payload) })
        }
      }
    }
    Object.defineProperty(window, 'EventSource', { configurable: true, value: ControllableEventSource })
    Object.defineProperty(window, '__fsdEs', {
      configurable: true,
      get: () => instances[instances.length - 1] ?? null,
    })
  })
}

async function emitStream(page: Page, method: 'emitOpen' | 'emitFail') {
  await page.evaluate((name) => {
    const es = (window as unknown as { __fsdEs?: Record<string, () => void> }).__fsdEs
    if (!es) throw new Error('EventSource 尚未被创建')
    es[name]()
  }, method)
}

async function emitStreamEvent(page: Page, name: string, payload: unknown) {
  await page.evaluate(([eventName, data]) => {
    const es = (window as unknown as { __fsdEs?: { emit(name: string, payload: unknown): void } }).__fsdEs
    if (!es) throw new Error('EventSource 尚未被创建')
    es.emit(eventName as string, data)
  }, [name, payload])
}

/**
 * P1-02：重连后不能只凭"连接已打开"就退出降级态。工作台快照只带计数，
 * 收到快照后还要做一次权威补读（任务/异常列表），补齐后才算恢复；期间也不接受刷新事件兜底。
 */
test('reconnect applies the workbench snapshot and completes one authoritative refresh', async ({ page }) => {
  await seedAdminSession(page)
  await installCatchAll(page)
  await page.route(api('/admin/parks'), route => route.fulfill({ json: ok([
    { parkId: 1, parkCode: 'PARK', parkName: '园区 L1', defaultPark: true },
  ]) }))
  await page.route(api('/admin/park/geofences**'), route => route.fulfill({ json: ok([]) }))
  await page.route(api('/admin/park/stations**'), route => route.fulfill({ json: ok([]) }))
  await page.route(api('/admin/park/layout**'), route => route.fulfill({ json: ok({ parkingSpots: [] }) }))
  await page.route(api('/admin/sse-ticket'), route => route.fulfill({ json: ok({ ticket: 'e2e-ticket' }) }))

  let serverPending = 1
  let workbenchCalls = 0
  await page.route(api('/admin/dispatch/workbench'), route => {
    workbenchCalls += 1
    return route.fulfill({ json: ok({
      intervention: {
        pendingCount: serverPending,
        manualPendingCount: 0,
        openExceptionCount: 0,
        pendingTasks: [],
        manualPendingTasks: [],
        openExceptions: [],
      },
      fleetMetrics: { assignableVehicleCount: 1, pluggedStandbyCount: 0, chargingCount: 0, onlineVehicleCount: 1 },
      parkLayout: { parkingSpots: [] },
      vehicles: [],
    }) })
  })
  let poolTaskNo = 'TK-OLD'
  await page.route(api('/admin/dispatch/task-pool/query'), route => route.fulfill({ json: ok({
    records: [{ taskId: 101, taskNo: poolTaskNo, orderId: 201, status: 'PENDING', orderPriority: 'P1', waitMinutes: 1 }],
    total: 1,
    pageNo: 1,
    pageSize: 20,
  }) }))

  await installControllableEventSource(page)
  await page.addInitScript(() => localStorage.setItem('fsd_selected_park_id', '1'))

  await page.goto('/workbench')
  const status = page.getByTestId('realtime-status')

  await expect.poll(() => page.evaluate(() => Boolean((window as unknown as { __fsdEs?: unknown }).__fsdEs))).toBe(true)
  await emitStream(page, 'emitOpen')
  await expect(page.locator('.pulse-metric', { hasText: '待派任务' })).toContainText('1')

  // 断开后服务端数据发生变化
  await emitStream(page, 'emitFail')
  await expect(status).toContainText('降级')
  await page.waitForTimeout(500) // 让断线兜底的即时刷新先落地，便于数"重连补读"只有一次
  serverPending = 5
  poolTaskNo = 'TK-NEW'
  const callsAfterDisconnect = workbenchCalls

  await emitStream(page, 'emitOpen')
  // 只恢复连接、还没收到快照：仍必须保持降级态
  await expect(status).toContainText('降级')

  await emitStreamEvent(page, 'workbench', { parkId: 1, pendingCount: 5, manualPendingCount: 0, openExceptionCount: 2, ts: '2026-12-03T10:00:00Z' })
  await expect(status).not.toContainText('降级')
  await expect(page.locator('.pulse-metric', { hasText: '待派任务' })).toContainText('5')
  await expect(page.getByText('TK-NEW')).toBeVisible()
  expect(workbenchCalls - callsAfterDisconnect).toBe(1)
})

/** P1-02：重连成功但快照/补读失败时，必须继续显示"数据已停止更新"，不能假装恢复。 */
test('reconnect without a usable snapshot keeps the stalled state', async ({ page }) => {
  await seedAdminSession(page)
  await installCatchAll(page)
  await page.route(api('/admin/parks'), route => route.fulfill({ json: ok([
    { parkId: 1, parkCode: 'PARK', parkName: '园区 L1', defaultPark: true },
  ]) }))
  await page.route(api('/admin/park/geofences**'), route => route.fulfill({ json: ok([]) }))
  await page.route(api('/admin/park/stations**'), route => route.fulfill({ json: ok([]) }))
  await page.route(api('/admin/park/layout**'), route => route.fulfill({ json: ok({ parkingSpots: [] }) }))
  await page.route(api('/admin/sse-ticket'), route => route.fulfill({ json: ok({ ticket: 'e2e-ticket' }) }))

  let workbenchFails = false
  await page.route(api('/admin/dispatch/workbench'), route => (workbenchFails
    ? route.fulfill({ status: 503, json: { success: false, code: 'DISPATCH_DOWN', message: 'dispatch api unavailable' } })
    : route.fulfill({ json: ok({
      intervention: { pendingCount: 1, manualPendingCount: 0, openExceptionCount: 0, pendingTasks: [], manualPendingTasks: [], openExceptions: [] },
      fleetMetrics: { assignableVehicleCount: 1, pluggedStandbyCount: 0, chargingCount: 0, onlineVehicleCount: 1 },
      parkLayout: { parkingSpots: [] },
      vehicles: [],
    }) })))
  await page.route(api('/admin/dispatch/task-pool/query'), route => route.fulfill({ json: ok({ records: [], total: 0, pageNo: 1, pageSize: 20 }) }))
  await installControllableEventSource(page)
  await page.addInitScript(() => localStorage.setItem('fsd_selected_park_id', '1'))

  await page.goto('/workbench')
  const status = page.getByTestId('realtime-status')
  await expect.poll(() => page.evaluate(() => Boolean((window as unknown as { __fsdEs?: unknown }).__fsdEs))).toBe(true)
  await emitStream(page, 'emitOpen')
  await expect(status).not.toContainText('降级')

  // 断线期间服务端不可用；重连后快照到了但权威补读仍失败
  workbenchFails = true
  await emitStream(page, 'emitFail')
  await expect(status).toContainText('降级')
  await emitStream(page, 'emitOpen')
  await emitStreamEvent(page, 'workbench', { parkId: 1, pendingCount: 5, manualPendingCount: 0, openExceptionCount: 2, ts: '2026-12-03T10:00:00Z' })

  await expect(status).toContainText('降级')
  await expect(page.locator('.pulse-metric', { hasText: '待派任务' })).toContainText('5')
  await expect(page.getByText(/数据已停止更新/).first()).toBeVisible()
})

test('SSE stream success returns header to live mode', async ({ page }) => {
  await seedAdminSession(page)
  await installCatchAll(page)
  await page.route(api('/admin/sse-ticket'), route =>
    route.fulfill({ json: ok({ ticket: 'e2e-ticket' }) }))
  await page.addInitScript(() => {
    interface Openable {
      emitOpen(): void
      emitFail(): void
    }
    const instances: Openable[] = []
    class ControllableEventSource {
      static CONNECTING = 0
      static OPEN = 1
      static CLOSED = 2
      readyState = 0
      onopen: ((ev: unknown) => void) | null = null
      onerror: ((ev: unknown) => void) | null = null
      constructor() {
        instances.push(this)
      }
      addEventListener() {}
      removeEventListener() {}
      close() { this.readyState = 2 }
      emitOpen() {
        this.readyState = 1
        this.onopen?.({ type: 'open' })
      }
      emitFail() {
        this.readyState = 2
        this.onerror?.({ type: 'error' })
      }
    }
    Object.defineProperty(window, 'EventSource', { configurable: true, value: ControllableEventSource })
    Object.defineProperty(window, '__fsdEs', {
      configurable: true,
      get: () => instances[instances.length - 1] ?? null,
    })
  })

  await page.goto('/workbench')

  const status = page.getByTestId('realtime-status')
  await expect(status).toBeVisible()
  await expect(status).not.toContainText('降级')

  const emit = (method: 'emitOpen' | 'emitFail') => page.evaluate((name) => {
    const es = (window as unknown as { __fsdEs?: Record<string, () => void> }).__fsdEs
    if (!es) throw new Error('EventSource 尚未被创建')
    es[name]()
  }, method)

  // 换票请求回来之后客户端才会建流，先等替身就位再驱动状态
  await expect
    .poll(() => page.evaluate(() => Boolean((window as unknown as { __fsdEs?: unknown }).__fsdEs)))
    .toBe(true)

  await emit('emitOpen')
  await expect(status.locator('.stream-indicator.online')).toHaveCount(1)
  await expect(status).not.toContainText('降级')

  await emit('emitFail')
  await expect(status).toContainText('降级')
  await expect(status.locator('.stream-indicator.online')).toHaveCount(0)
})