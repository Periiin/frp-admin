import { get, put } from '@/utils/request'

export const settingsApi = {
  get: () => get<Record<string, string>>('/settings'),
  update: (data: Record<string, string>) => put<void>('/settings', data),
  sensitivePorts: () => get<{ ports: number[] }>('/settings/sensitive-ports'),
  updateSensitivePorts: (ports: number[]) => put<void>('/settings/sensitive-ports', { ports })
}
