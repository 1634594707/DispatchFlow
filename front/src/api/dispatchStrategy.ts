import request from '@/utils/request'
import type { ApiResponse } from '@/types/api'
import type {
  DispatchStrategyProfile,
  DispatchStrategyUpsertPayload,
  EffectivePolicy,
  StrategyChangeLog,
} from '@/types/dispatchStrategy'

export function fetchEffectivePolicy(parkId?: number) {
  return request.get<any, ApiResponse<EffectivePolicy>>('/admin/dispatch/strategy/effective-policy', {
    params: parkId != null ? { parkId } : undefined,
    // 工作台自己展示"策略读取失败/最后一次成功值"，不让全局 toast 抢先报错。
    skipErrorToast: true,
  })
}

export function fetchStrategyProfiles(parkId?: number) {
  return request.get<any, ApiResponse<DispatchStrategyProfile[]>>('/admin/dispatch/strategy/profiles', {
    params: parkId != null ? { parkId } : undefined,
  })
}

export function fetchStrategyChangeLogs() {
  return request.get<any, ApiResponse<StrategyChangeLog[]>>('/admin/dispatch/strategy/change-logs')
}

export function createStrategyProfile(payload: DispatchStrategyUpsertPayload) {
  return request.post<any, ApiResponse<DispatchStrategyProfile>>('/admin/dispatch/strategy/profiles', payload)
}

export function updateStrategyProfile(id: number, payload: DispatchStrategyUpsertPayload) {
  return request.put<any, ApiResponse<DispatchStrategyProfile>>(`/admin/dispatch/strategy/profiles/${id}`, payload)
}

export function activateStrategyProfile(id: number) {
  return request.post<any, ApiResponse<void>>(`/admin/dispatch/strategy/profiles/${id}/activate`)
}
