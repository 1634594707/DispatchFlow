import axios from 'axios'
import type { AxiosInstance, InternalAxiosRequestConfig, AxiosResponse } from 'axios'
import { API_BASE, REQUEST_TIMEOUT, TOKEN_KEY } from '@/config'
import type { ApiResponse } from '@/types/api'

declare module 'axios' {
  interface AxiosRequestConfig {
    skipErrorToast?: boolean
  }
}

const instance: AxiosInstance = axios.create({
  baseURL: API_BASE,
  timeout: REQUEST_TIMEOUT,
  headers: {
    'Content-Type': 'application/json;charset=UTF-8',
    Accept: 'application/json;charset=UTF-8',
  },
})

/**
 * 读取指定名称的 cookie 值（用于 CSRF 双提交 cookie 模式）。
 */
function getCookie(name: string): string | null {
  const match = document.cookie.match(new RegExp('(^|;\\s*)' + name + '=([^;]+)'))
  return match ? decodeURIComponent(match[2]) : null
}

/** 只传递错误记录需要的请求信息，避免在业务异常中携带认证头。 */
export class ApiError extends Error {
  readonly code: string
  readonly rawMessage: string
  readonly url: string
  readonly method: string
  readonly status: number
  readonly skipErrorToast: boolean

  constructor({ data, config, status }: AxiosResponse<ApiResponse<unknown>>) {
    super(friendlyApiMessage(data.code, data.message))
    this.code = data.code
    this.rawMessage = data.message
    this.url = config.url || ''
    this.method = (config.method || 'GET').toUpperCase()
    this.status = status
    this.skipErrorToast = !!config.skipErrorToast
  }
}

instance.interceptors.request.use(
  (config: InternalAxiosRequestConfig) => {
    const token = sessionStorage.getItem(TOKEN_KEY)
    if (token) {
      config.headers['X-Admin-Token'] = token
    }
    // CSRF: 双提交 cookie 模式，从 cookie 读取 XSRF-TOKEN 并设置到请求头
    // 需后端在登录等响应中 Set-Cookie: XSRF-TOKEN=... 配合
    const xsrfToken = getCookie('XSRF-TOKEN')
    if (xsrfToken) {
      config.headers['X-XSRF-TOKEN'] = xsrfToken
    }
    return config
  },
  (error) => {
    return Promise.reject(error)
  }
)

instance.interceptors.response.use(
  (response: AxiosResponse<ApiResponse<any>>) => {
    if (response.config.responseType === 'blob' || response.data.success) {
      return response.data as any
    }
    throw new ApiError(response)
  },
  // 后端业务异常会以 HTTP 400/401/403 返回 {code, message}；仅对 4xx 转成 ApiError，
  // 否则调用方只能拿到 AxiosError 的 ERR_BAD_REQUEST，业务拒因（如地址超范围）会丢失。
  // 5xx 保留 AxiosError 原消息（含 HTTP 状态码），避免服务故障被误报成业务拒因。
  (error: unknown) => {
    if (axios.isAxiosError(error) && error.response) {
      const response = error.response as AxiosResponse<ApiResponse<unknown>>
      const data = response.data
      if (
        response.status >= 400 &&
        response.status < 500 &&
        data &&
        typeof data === 'object' &&
        (data.code || data.message)
      ) {
        throw new ApiError(response)
      }
    }
    return Promise.reject(error)
  },
)

function friendlyApiMessage(code?: string, raw?: string): string {
  if (!raw) return '请求失败'
  if (code === 'ADMIN_AUTH_REQUIRED') return '请先登录'
  if (code === 'ADMIN_AUTH_FAILED') return '登录已失效，请重新登录'
  if (code === 'ADMIN_FORBIDDEN') return '当前账号无写操作权限，请联系管理员'
  if (code === 'PARK_NOT_FOUND') return '所选园区无效或已停用，已重置为全部园区'
  if (code === 'PARK_STATION_NOT_FOUND') {
    return '站点已失效（可能为旧厂内示意站），请刷新页面后重试'
  }
  if (code === 'DISPATCH_TASK_STATUS_INVALID' || code === 'INVALID_STATUS') {
    return raw || '当前任务状态不允许自动派车，请先取消老任务或重启后端后再试'
  }
  if (code === 'DISPATCH_TASK_LOCKED') return '任务正在处理中，请几秒后重试'
  if (raw.includes('No static resource') || code === 'NOT_FOUND') {
    return '后端接口未找到，请在 back/fsd-bootstrap 目录执行 mvn spring-boot:run 并重启后端'
  }
  return raw
}

export function friendlyHttpErrorMessage(status: number, data?: { code?: string; message?: string }): string {
  switch (status) {
    case 401:
      return '未授权，请重新登录'
    case 403:
      return '无权限访问'
    case 404:
      return '数据不存在或已被删除'
    case 409:
      return '数据已被修改，请刷新后重试'
    case 422:
      return data?.message || '参数校验失败'
    case 500:
      return '服务器繁忙，请稍后重试'
    default:
      return friendlyApiMessage(data?.code, data?.message) || data?.message || `请求失败 (${status})`
  }
}

export default instance
