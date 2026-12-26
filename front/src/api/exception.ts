import request from '@/utils/request'
import type { ApiResponse, PageResponse } from '@/types/api'
import type { ExceptionBatchResult, ExceptionQueryRequest, ExceptionAdminListItem, ResolveExceptionRequest } from '@/types/exception'

export function getExceptionList(parkId?: number) {
  return request.get<any, ApiResponse<ExceptionAdminListItem[]>>('/admin/exceptions', { params: { parkId } })
}

export function queryExceptions(data: ExceptionQueryRequest) {
  return request.post<any, ApiResponse<PageResponse<ExceptionAdminListItem>>>('/admin/exceptions/query', data)
}

/** 按 ID 定位单条异常（P0-03）：不依赖当前列表页，关闭/删除/跨园区由后端给出明确状态码。 */
export function getExceptionById(exceptionId: number, parkId?: number) {
  return request.get<any, ApiResponse<ExceptionAdminListItem>>(`/admin/exceptions/${exceptionId}`, {
    params: parkId != null ? { parkId } : undefined,
    skipErrorToast: true,
  })
}

export function resolveException(exceptionId: number, data: ResolveExceptionRequest) {
  return request.post<any, ApiResponse<null>>(`/admin/exceptions/${exceptionId}/resolve`, data)
}

export function batchResolveExceptions(exceptionIds: number[], data: ResolveExceptionRequest) {
  return request.post<any, ApiResponse<ExceptionBatchResult>>('/admin/exceptions/batch-resolve', {
    exceptionIds,
    ...data,
  })
}
