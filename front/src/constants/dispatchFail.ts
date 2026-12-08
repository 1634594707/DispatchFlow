export interface DispatchFailExplain {
  reasonCode: string
  reasonMessage: string
  suggestions: string[]
}

export const DISPATCH_FAIL_REASON: Record<string, string> = {
  NO_VEHICLE: '无可用车辆',
  NO_IDLE_VEHICLE: '无在线空闲车辆',
  LOW_SOC: '电量不足',
  LOW_BATTERY: '电量不足',
  NO_MATCHING_VEHICLE: '车辆约束不满足（非电量）',
  UNREACHABLE: '取货点不可达',
  // 运营态与拓扑态分开：这一条要去的是交通态势页，不是路网页。
  // 生产上曾因两者共用 UNREACHABLE，把一次"缓存里残留管制区"排查带向图/缓存/锚点三条错路。
  ZONE_PAUSED: '取货点所在区域已暂停派单（交通管制）',
  ROUTE_BLOCKED: '路网不可达或路段管制',
  TELEMETRY_STALE: '车辆遥测过期，禁派',
  HUB_CAPACITY_FULL: '枢纽容量已满',
  ROUTE_OCCUPANCY_FULL: '线路并发已满',
  CONFLICT: '占车/占桩冲突',
}

export const DISPATCH_FAIL_LINKS: Record<string, { label: string; path: string }[]> = {
  NO_IDLE_VEHICLE: [
    { label: '车辆列表', path: '/vehicles' },
    { label: '异常队列', path: '/exceptions?status=OPEN' },
  ],
  LOW_BATTERY: [
    { label: '车辆列表', path: '/vehicles?onlineStatus=ONLINE' },
    { label: '充电报表', path: '/analytics/charging' },
  ],
  NO_MATCHING_VEHICLE: [
    { label: '车辆列表', path: '/vehicles?onlineStatus=ONLINE' },
    { label: '线路管理', path: '/vertical/routes' },
  ],
  ROUTE_BLOCKED: [
    { label: '路网管理', path: '/infrastructure/road-network' },
    { label: '交通态势', path: '/infrastructure/traffic' },
  ],
  // 运营态（有人挂了这块区域）与拓扑态（图上到不了）必须分开：两者处置页面不同，
  // 合成一个码时读者会去查路网，而真因在交通管制页。
  ZONE_PAUSED: [
    { label: '交通态势', path: '/infrastructure/traffic' },
    { label: '异常队列', path: '/exceptions?status=OPEN' },
  ],
  HUB_CAPACITY_FULL: [{ label: '母港分流', path: '/vertical/hub' }],
  ROUTE_OCCUPANCY_FULL: [{ label: '线路管理', path: '/vertical/routes' }],
  CONFLICT: [{ label: '异常队列', path: '/exceptions?status=OPEN' }],
}

export function normalizeFailCode(code?: string | null): string {
  if (!code) return 'NO_IDLE_VEHICLE'
  switch (code.toUpperCase()) {
    case 'NO_VEHICLE':
      return 'NO_IDLE_VEHICLE'
    case 'LOW_SOC':
      return 'LOW_BATTERY'
    case 'UNREACHABLE':
      return 'ROUTE_BLOCKED'
    default:
      return code.toUpperCase()
  }
}

export function failReasonLabel(code?: string | null, fallbackMsg?: string | null): string {
  const normalized = normalizeFailCode(code)
  return DISPATCH_FAIL_REASON[normalized] || fallbackMsg || '派车失败'
}

export function failActionLinks(code?: string | null) {
  const normalized = normalizeFailCode(code)
  return DISPATCH_FAIL_LINKS[normalized] || [{ label: '异常队列', path: '/exceptions?status=OPEN' }]
}

export function explainFromAssignResponse(res: {
  reasonCode?: string | null
  reasonMessage?: string | null
  failReasonCode?: string | null
  message?: string | null
  suggestions?: string[] | null
}): DispatchFailExplain {
  const code = res.reasonCode || normalizeFailCode(res.failReasonCode)
  return {
    reasonCode: code,
    reasonMessage: res.reasonMessage || res.message || failReasonLabel(code),
    suggestions: res.suggestions?.length ? res.suggestions : [],
  }
}

export type AssignOutcomeKind = 'ASSIGNED' | 'MANUAL_PENDING' | 'FAILED'

export interface AssignOutcome extends DispatchFailExplain {
  kind: AssignOutcomeKind
  links: { label: string; path: string }[]
}

/**
 * 自动派车接口在"无可派车辆"时仍返回 success=true，业务结果在响应体里：
 * `MANUAL_PENDING` + reasonCode/failReasonCode。只看 HTTP/axios 是否 resolve 就会把
 * 待人工处理误报成"派车完成"（P0-01）。
 */
export function describeAssignOutcome(res: {
  status?: string | null
  vehicleId?: number | null
  reasonCode?: string | null
  reasonMessage?: string | null
  failReasonCode?: string | null
  message?: string | null
  suggestions?: string[] | null
}): AssignOutcome {
  const hasFailureCode = Boolean(res.reasonCode || res.failReasonCode)
  const manualPending = res.status === 'MANUAL_PENDING' || hasFailureCode
  const assigned = Boolean(res.vehicleId) && !manualPending
    && res.status !== 'FAILED'
    && res.status !== 'ASSIGNING'
    && res.status !== 'PENDING'
  if (assigned) {
    return {
      kind: 'ASSIGNED',
      reasonCode: '',
      reasonMessage: res.message || '派车成功',
      suggestions: [],
      links: [],
    }
  }
  const explained = explainFromAssignResponse(res)
  return {
    kind: manualPending ? 'MANUAL_PENDING' : 'FAILED',
    ...explained,
    links: failActionLinks(explained.reasonCode),
  }
}
