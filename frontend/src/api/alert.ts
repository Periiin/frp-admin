import { get, post, put } from '@/utils/request'
import type { AlertEvent, AlertSettings, PageResult } from '@/types'

export interface AlertListParams {
  page?: number
  size?: number
  status?: string
  type?: string
}

export const alertApi = {
  page: (params: AlertListParams = {}) =>
    get<PageResult<AlertEvent>>('/alerts', params as Record<string, unknown>),
  summary: () => get<{ openCount: number }>('/alerts/summary'),
  resolve: (id: number) => put<void>(`/alerts/${id}/resolve`),
  getSettings: () => get<AlertSettings>('/alert-settings'),
  updateSettings: (data: AlertSettings) => put<void>('/alert-settings', data),
  test: () => post<{ results: string[] }>('/alert-settings/test')
}
