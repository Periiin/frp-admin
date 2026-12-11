import { del, get, post, put } from '@/utils/request'
import type { PortPool } from '@/types'

export interface PortPoolPayload {
  startPort: number
  endPort: number
  enabled?: boolean
  remark?: string
}

export const portPoolApi = {
  list: (nodeId: number) => get<PortPool[]>(`/nodes/${nodeId}/port-pools`),
  create: (nodeId: number, data: PortPoolPayload) =>
    post<PortPool>(`/nodes/${nodeId}/port-pools`, data),
  update: (id: number, data: PortPoolPayload) => put<PortPool>(`/port-pools/${id}`, data),
  remove: (id: number) => del<void>(`/port-pools/${id}`),
  usage: (nodeId: number) =>
    get<{ pools: PortPool[]; usedPorts: number[] }>(`/nodes/${nodeId}/ports/usage`)
}
