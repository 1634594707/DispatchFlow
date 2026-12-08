import { defineStore } from 'pinia'
import { computed, ref, watch, type WatchStopHandle } from 'vue'
import { REALTIME_REFRESH_COALESCE_MS, REALTIME_FALLBACK_POLL_MS } from '@/config'
import { createDispatchStreamClient } from '@/utils/dispatchStreamClient'
import type { DispatchStreamClient } from '@/types/realtime'
import { useDashboardStore } from '@/stores/dashboard'
import { useWorkbenchStore } from '@/stores/workbench'
import { useAlertStore } from '@/stores/alert'
import { useParkScopeStore } from '@/stores/parkScope'

export const useRealtimeStore = defineStore('realtime', () => {
  const connected = ref(false)
  const degraded = ref(false)
  const lastEventAt = ref<string | null>(null)
  const lastSnapshotAt = ref<string | null>(null)
  /** P1-02：把"连接已打开"「快照已收到」「工作台数据已更新」拆成三个可观察状态。 */
  const snapshotReceived = ref(false)
  const workbenchSyncedAt = ref<string | null>(null)
  const pageVisible = ref(typeof document === 'undefined' ? true : document.visibilityState === 'visible')
  let client: DispatchStreamClient | null = null
  let stopParkSubscription: WatchStopHandle | null = null
  let fallbackTimer: ReturnType<typeof setInterval> | null = null
  let refreshNotifyTimer: ReturnType<typeof setTimeout> | null = null
  let visibilityHandler: (() => void) | null = null
  /**
   * §6.5：换园区/收流是"计划内拆线"，客户端会同步回调 onClose —— 若照单全收，
   * 每次都会被判成断线并立刻跑一遍降级兜底（workbench+summary+task-pool 全量重拉），
   * 于是每个页面首屏都白打两份。计划内动作期间屏蔽这个副作用。
   */
  let plannedDisconnect = false
  const refreshListeners = new Set<() => void | Promise<void>>()

  const status = computed(() => {
    // P1-02：降级态优先于"连接已打开"—— 重连后要等快照+权威补读完成才算恢复，
    // 否则界面会在数据仍然陈旧时先亮成 online。
    if (degraded.value) return 'degraded'
    if (connected.value) return 'connected'
    return 'disconnected'
  })

  async function refreshFallback() {
    if (!degraded.value || !pageVisible.value) return
    const dashboardStore = useDashboardStore()
    const workbenchStore = useWorkbenchStore()
    await Promise.all([
      workbenchStore.fetchQueue({ silent: true }),
      dashboardStore.fetchSummary({ silent: true }),
    ])
    await notifyRefreshListeners()
  }

  async function notifyRefreshListeners() {
    await Promise.all([...refreshListeners].map((listener) => Promise.resolve(listener())))
  }

  function scheduleRefreshListeners() {
    if (refreshNotifyTimer) return
    refreshNotifyTimer = setTimeout(() => {
      refreshNotifyTimer = null
      void notifyRefreshListeners()
    }, REALTIME_REFRESH_COALESCE_MS)
  }

  function subscribeRefresh(listener: () => void | Promise<void>) {
    refreshListeners.add(listener)
    return () => refreshListeners.delete(listener)
  }

  function stopFallbackPolling() {
    if (fallbackTimer) {
      clearInterval(fallbackTimer)
      fallbackTimer = null
    }
  }

  function startFallbackPolling() {
    if (fallbackTimer || !pageVisible.value) return
    // SSE 断开时统一由 realtime store 降级刷新，避免页面各自维护定时器。
    void refreshFallback()
    fallbackTimer = setInterval(() => { void refreshFallback() }, REALTIME_FALLBACK_POLL_MS)
  }

  /**
   * P1-02：连接打开不等于数据恢复。降级期间（断线/错误）重连后继续保持降级态与兜底轮询，
   * 直到收到工作台快照并完成一次权威补读；只有首次连接（本来就没降级）才立即视为可用。
   */
  function markConnected() {
    connected.value = true
    if (!degraded.value) {
      stopFallbackPolling()
    }
  }

  function markWorkbenchSynced() {
    workbenchSyncedAt.value = new Date().toISOString()
    degraded.value = false
    stopFallbackPolling()
  }

  function markDisconnected() {
    if (plannedDisconnect) return
    connected.value = false
    degraded.value = true
    startFallbackPolling()
  }

  function runAsPlannedDisconnect(run: () => void) {
    plannedDisconnect = true
    try {
      run()
    } finally {
      plannedDisconnect = false
    }
  }

  function createClient(parkId: number | undefined) {
    const dashboardStore = useDashboardStore()
    const workbenchStore = useWorkbenchStore()
    const alertStore = useAlertStore()
    const parkScope = useParkScopeStore()
    /** P0-04：这条 SSE 属于创建时的园区；切换后旧客户端即使还有回调，也不许写入当前状态。 */
    const inScope = () => (parkScope.selectedParkId ?? undefined) === (parkId ?? undefined)

    async function applyWorkbenchSnapshot(payload: { parkId?: number | null; ts?: string }) {
      if (!inScope()) return
      lastSnapshotAt.value = payload.ts || new Date().toISOString()
      snapshotReceived.value = true
      const applied = workbenchStore.applyWorkbenchSnapshot(payload)
      if (!applied || !degraded.value) return
      // 重连后：快照只给计数，任务/异常列表要用一次权威读取补齐，成功后才结束降级态。
      await workbenchStore.fetchQueue({ silent: true, force: true })
      if (!inScope()) return
      if (workbenchStore.queueError) {
        // 补读失败：界面继续显示"数据已停止更新"，不因连接恢复就假装修好了。
        return
      }
      markWorkbenchSynced()
      scheduleRefreshListeners()
    }

    return createDispatchStreamClient({
      onOpen: markConnected,
      onClose: markDisconnected,
      // 浏览器还会自己重试的失败只回调 onError（readyState 仍为 CONNECTING），
      // 这段时间数据已经不更新了 —— 按降级处理并起兜底轮询，连上后由快照+补读收回。
      onError: () => { markDisconnected() },
      onDashboard: (summary) => {
        if (!inScope()) return
        lastSnapshotAt.value = new Date().toISOString()
        dashboardStore.applySummary(summary)
      },
      onWorkbench: (payload) => {
        void applyWorkbenchSnapshot(payload)
      },
      onWorkbenchRefresh: (payload) => {
        if (!inScope()) return
        lastEventAt.value = payload.ts || new Date().toISOString()
        workbenchStore.fetchQueue({ silent: true })
        scheduleRefreshListeners()
      },
      onDashboardRefresh: (payload) => {
        if (!inScope()) return
        lastEventAt.value = payload.ts || new Date().toISOString()
        dashboardStore.fetchSummary({ silent: true })
        scheduleRefreshListeners()
      },
      onException: (payload) => {
        if (!inScope()) return
        lastEventAt.value = payload.eventTime || payload.ts || new Date().toISOString()
        alertStore.handleExceptionAlert(payload)
        workbenchStore.fetchQueue({ silent: true })
        scheduleRefreshListeners()
      },
      onEvent: (payload) => {
        if (!inScope()) return
        lastEventAt.value = payload.eventTime || payload.ts || new Date().toISOString()
        scheduleRefreshListeners()
      },
      onPing: (payload) => {
        if (!inScope()) return
        lastEventAt.value = payload.ts || new Date().toISOString()
      },
    }, parkId)
  }

  function start() {
    if (client) return
    const alertStore = useAlertStore()
    const parkScope = useParkScopeStore()

    client = createClient(parkScope.selectedParkId)
    client.start()
    // $subscribe 会命中整个 state（loadParks 的 loading/parks/scopeVersion 都算一次），
    // 换园区只需关心 selectedParkId 这一个字段的变化。
    stopParkSubscription = watch(
      () => parkScope.selectedParkId,
      (nextParkId) => {
        if (!client) return
        snapshotReceived.value = false
        workbenchSyncedAt.value = null
        runAsPlannedDisconnect(() => {
          client?.stop()
          client = createClient(nextParkId)
          client.start()
        })
      },
    )
    alertStore.ensureNotifyPermission()
    if (typeof document !== 'undefined') {
      visibilityHandler = () => {
        pageVisible.value = document.visibilityState === 'visible'
        if (pageVisible.value && degraded.value) {
          void refreshFallback()
          startFallbackPolling()
        } else if (!pageVisible.value) {
          stopFallbackPolling()
        }
      }
      document.addEventListener('visibilitychange', visibilityHandler)
    }
  }

  function stop() {
    runAsPlannedDisconnect(() => client?.stop())
    stopParkSubscription?.()
    stopParkSubscription = null
    stopFallbackPolling()
    if (refreshNotifyTimer) {
      clearTimeout(refreshNotifyTimer)
      refreshNotifyTimer = null
    }
    if (visibilityHandler && typeof document !== 'undefined') {
      document.removeEventListener('visibilitychange', visibilityHandler)
    }
    visibilityHandler = null
    client = null
    connected.value = false
    degraded.value = false
    refreshListeners.clear()
  }

  /**
   * 阶段八 8.2：销毁 realtime 流客户端，用于 BasicLayout onUnmounted 最终清理。
   * 调用后需要重新调用 start() 创建新客户端。
   */
  function destroy() {
    runAsPlannedDisconnect(() => client?.destroy())
    stopParkSubscription?.()
    stopParkSubscription = null
    stopFallbackPolling()
    if (refreshNotifyTimer) {
      clearTimeout(refreshNotifyTimer)
      refreshNotifyTimer = null
    }
    if (visibilityHandler && typeof document !== 'undefined') {
      document.removeEventListener('visibilitychange', visibilityHandler)
    }
    visibilityHandler = null
    client = null
    connected.value = false
    degraded.value = false
    refreshListeners.clear()
  }

  return {
    connected,
    degraded,
    status,
    pageVisible,
    lastEventAt,
    lastSnapshotAt,
    snapshotReceived,
    workbenchSyncedAt,
    start,
    stop,
    destroy,
    subscribeRefresh,
  }
})
