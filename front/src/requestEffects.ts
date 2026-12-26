import axios from 'axios'
import message from 'ant-design-vue/es/message'
import type { Pinia } from 'pinia'
import type { Router } from 'vue-router'
import { useApiErrorsStore } from '@/stores/apiErrors'
import { useAuthStore } from '@/stores/auth'
import { useParkScopeStore } from '@/stores/parkScope'
import request, { ApiError, friendlyHttpErrorMessage } from '@/utils/request'

const AUTH_FAILURE_CODES = new Set(['ADMIN_AUTH_REQUIRED', 'ADMIN_AUTH_FAILED'])

/** 在路由首次导航之前接入应用状态，移动端访客可匿名下单。 */
export function installRequestEffects(pinia: Pinia, router: Router) {
  const interceptor = request.interceptors.response.use(undefined, (error: unknown) => {
    const path = router.currentRoute.value.path
    const customer = path.startsWith('/mobile/')
    if (error instanceof ApiError) {
      useApiErrorsStore(pinia).push({
        code: error.code || 'UNKNOWN',
        message: error.message,
        rawMessage: error.rawMessage || '',
        url: error.url,
        method: error.method,
        status: error.status,
      })
      if (error.code === 'PARK_NOT_FOUND') {
        useParkScopeStore(pinia).setParkId(undefined)
        // 数字孪生页面以此消息识别园区重置，随后重新加载。
        throw new Error('PARK_NOT_FOUND')
      }
      const authFailure = AUTH_FAILURE_CODES.has(error.code)
      if (authFailure) {
        useAuthStore(pinia).clearSession()
        if (!customer && !path.startsWith('/login')) {
          void router.replace('/login')
        }
      }
      if (!error.skipErrorToast && !(customer && authFailure)) {
        message.error(error.message)
      }
    } else if (axios.isAxiosError(error) && !error.config?.skipErrorToast) {
      if (error.response) {
        const { status, data } = error.response
        const text = friendlyHttpErrorMessage(status, data)
        if (!customer || (status !== 401 && status !== 403)) {
          message.error(text)
        }
        useApiErrorsStore(pinia).push({
          code: data?.code || 'HTTP_' + status,
          message: text,
          rawMessage: data?.message || error.message || '',
          url: error.config?.url || '',
          method: (error.config?.method || 'GET').toUpperCase(),
          status,
        })
      } else {
        message.error(error.code === 'ECONNABORTED' ? '网络超时，请检查网络后重试' : '网络异常，请检查网络后重试')
      }
    }
    throw error
  })
  return () => request.interceptors.response.eject(interceptor)
}
