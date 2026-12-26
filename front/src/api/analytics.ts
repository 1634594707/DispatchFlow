import request from '@/utils/request'
import type { ApiResponse } from '@/types/api'
import type {
  AnalyticsChargingOverview,
  AnalyticsDailySummary,
  AnalyticsEfficiency,
  AnalyticsEnergyForecast,
  AnalyticsExceptionAnalysis,
  AnalyticsStationHourResponse,
  AnalyticsParkCompareItem,
} from '@/types/analytics'

function parkParams(parkId?: number | null) {
  return parkId != null && Number.isFinite(parkId) && parkId > 0 ? { parkId } : undefined
}

export function getAnalyticsEfficiency(period: 'day' | 'week' | 'month' = 'week', parkId?: number | null) {
  return request.get<any, ApiResponse<AnalyticsEfficiency>>('/admin/analytics/efficiency', {
    params: { period, ...parkParams(parkId) },
  })
}

export function getAnalyticsStationHourly(period: 'day' | 'week' | 'month' = 'week', parkId?: number | null) {
  return request.get<any, ApiResponse<AnalyticsStationHourResponse>>('/admin/analytics/station-hourly', {
    params: { period, ...parkParams(parkId) },
  })
}

export function getAnalyticsExceptions(period: 'day' | 'week' | 'month' = 'week', parkId?: number | null) {
  return request.get<any, ApiResponse<AnalyticsExceptionAnalysis>>('/admin/analytics/exceptions', {
    params: { period, ...parkParams(parkId) },
  })
}

export function getAnalyticsDailySummary(date?: string, parkId?: number | null) {
  return request.get<any, ApiResponse<AnalyticsDailySummary>>('/admin/analytics/daily-summary', {
    params: date ? { date, ...parkParams(parkId) } : parkParams(parkId),
  })
}

export function getAnalyticsChargingOverview(parkId?: number | null) {
  return request.get<any, ApiResponse<AnalyticsChargingOverview>>('/admin/analytics/charging', {
    params: parkParams(parkId),
  })
}

export function getAnalyticsParkComparison(period: 'day' | 'week' | 'month' = 'week') {
  return request.get<any, ApiResponse<AnalyticsParkCompareItem[]>>('/admin/analytics/park-comparison', {
    params: { period },
  })
}

/**
 * ALG-FC 补能需求预测剖面（只读）。
 * 返回各站 24 小时 P50/P90/pressureP95，并带 stale 标记——超期时派单侧不使用该预测。
 */
export function getAnalyticsEnergyForecast(date?: string, parkId?: number | null) {
  return request.get<any, ApiResponse<AnalyticsEnergyForecast>>('/admin/analytics/energy-forecast', {
    params: date ? { date, ...parkParams(parkId) } : parkParams(parkId),
  })
}

export interface AnalyticsChainKpi {
  period: string
  parkId?: number
  avgCompletionMinutes: number
  waitP50Minutes: number
  waitP90Minutes: number
  tasksPerVehiclePerDay: number
}

export function getAnalyticsChainKpi(period: 'day' | 'week' | 'month' = 'week', parkId?: number | null) {
  return request.get<any, ApiResponse<AnalyticsChainKpi>>('/admin/analytics/chain-kpi', {
    params: { period, ...parkParams(parkId) },
  })
}

export interface AnalyticsPeakCompare {
  normalMode: AnalyticsChainKpi
  peakMode: AnalyticsChainKpi
}

export function getAnalyticsPeakCompare(period: 'day' | 'week' | 'month' = 'week', parkId?: number | null) {
  return request.get<any, ApiResponse<AnalyticsPeakCompare>>('/admin/analytics/peak-compare', {
    params: { period, ...parkParams(parkId) },
  })
}

export function getAnalyticsPdfUrl(date?: string, parkId?: number | null) {
  const params = new URLSearchParams()
  if (date) params.set('date', date)
  if (parkId != null && Number.isFinite(parkId) && parkId > 0) params.set('parkId', String(parkId))
  const qs = params.toString()
  return `/admin/analytics/export/pdf${qs ? `?${qs}` : ''}`
}

export interface AnalyticsExportFilters {
  status?: string
  orderNo?: string
  date?: string
}

export function getAnalyticsExportUrl(
  dataset: string,
  period = 'week',
  parkId?: number | null,
  filters?: AnalyticsExportFilters,
) {
  const params = new URLSearchParams({ dataset, period })
  if (parkId != null && Number.isFinite(parkId) && parkId > 0) params.set('parkId', String(parkId))
  if (filters?.status) params.set('status', filters.status)
  if (filters?.orderNo) params.set('orderNo', filters.orderNo)
  if (filters?.date) params.set('date', filters.date)
  return `/admin/analytics/export/csv?${params.toString()}`
}

/** 导出当前页：直接把页面已加载的行写成 CSV，不与后端筛选结果混淆。 */
export function buildCsv(headers: string[], rows: Array<Array<unknown>>): string {
  const escape = (value: unknown) => {
    const text = value == null ? '' : String(value)
    return `"${text.replace(/"/g, '""')}"`
  }
  return [headers.map(escape).join(','), ...rows.map((row) => row.map(escape).join(','))].join('\n')
}

export function downloadCsvText(csv: string, filename: string) {
  const blob = new Blob(['\uFEFF' + csv], { type: 'text/csv;charset=utf-8;' })
  const blobUrl = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = blobUrl
  link.download = filename
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(blobUrl)
}

export async function downloadAnalyticsFile(url: string, filename?: string) {
  const response = await request.get<any, Blob>(url, { responseType: 'blob' })
  // 后端业务错误（如导出超限 EXPORT_ROW_LIMIT_EXCEEDED）以 JSON 返回：解析并抛出业务提示
  if (response.type && response.type.includes('application/json')) {
    const text = await response.text()
    let message = '导出失败，请稍后重试'
    try {
      const parsed = JSON.parse(text)
      message = parsed?.message || parsed?.error || message
    } catch {
      /* 保持默认提示 */
    }
    throw new Error(message)
  }
  const blobUrl = URL.createObjectURL(response)
  const link = document.createElement('a')
  link.href = blobUrl
  link.download = filename || 'dispatchflow-export'
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(blobUrl)
}

export interface CustomReportRequest {
  metrics: string[]
  dateRange?: string[]
  dimension?: string | null
}

export interface CustomReportResponse {
  metrics: string[]
  dateRange?: string[]
  dimension?: string | null
  summary: Record<string, number>
  details?: Array<Record<string, any>>
}

export function generateCustomReport(data: CustomReportRequest, parkId?: number | null) {
  return request.post<any, ApiResponse<CustomReportResponse>>('/admin/analytics/custom-report', data, {
    params: parkId != null && Number.isFinite(parkId) && parkId > 0 ? { parkId } : undefined,
  })
}

export interface TimelineEvent {
  stage: string
  label: string
  time: string
  status: 'completed' | 'active' | 'pending' | 'error'
  remark: string
  refId?: number
}

export interface OrderTimeline {
  orderId: number
  orderNo: string
  status: string
  events: TimelineEvent[]
}

export function getOrderTimeline(orderId: number) {
  return request.get<any, ApiResponse<OrderTimeline>>('/admin/analytics/order-timeline', {
    params: { orderId },
  })
}

export interface ReportHistoryItem {
  id: number
  reportType: string
  reportName: string
  dataset: string | null
  period: string | null
  date: string | null
  parkId: number | null
  fileSizeBytes: number | null
  generatedBy: string | null
  generatedAt: string
}

export function getReportHistory(reportType?: string, limit = 50, offset = 0) {
  const params: Record<string, any> = { limit, offset }
  if (reportType) params.reportType = reportType
  return request.get<any, ApiResponse<ReportHistoryItem[]>>('/admin/analytics/report-history', { params })
}
