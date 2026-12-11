import { get } from '@/utils/request'
import type { DashboardOverview, TrafficPoint } from '@/types'

export const dashboardApi = {
  overview: () => get<DashboardOverview>('/dashboard/overview'),
  traffic: (days = 7) => get<TrafficPoint[]>('/dashboard/traffic', { days })
}
