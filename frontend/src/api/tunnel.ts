import { del, get, post, put } from '@/utils/request'
import type { SubdomainCheck, Tunnel, TunnelTrafficPoint, TunnelType } from '@/types'

export interface TunnelCreatePayload {
  clientId: number
  name: string
  type: TunnelType
  localIp: string
  localPort: number
  remotePort?: number | null
  subdomain?: string | null
  encryption?: boolean
  compression?: boolean
  bandwidthLimit?: string | null
  remark?: string | null
}

export interface TunnelUpdatePayload {
  name: string
  localIp: string
  localPort: number
  remotePort?: number | null
  subdomain?: string | null
  encryption?: boolean
  compression?: boolean
  bandwidthLimit?: string | null
  remark?: string | null
}

export interface TunnelListParams {
  type?: string
  status?: string
  clientId?: number
  keyword?: string
}

export const tunnelApi = {
  list: (params: TunnelListParams = {}) =>
    get<Tunnel[]>('/tunnels', params as Record<string, unknown>),
  get: (id: number) => get<Tunnel>(`/tunnels/${id}`),
  create: (data: TunnelCreatePayload) => post<Tunnel>('/tunnels', data),
  update: (id: number, data: TunnelUpdatePayload) => put<Tunnel>(`/tunnels/${id}`, data),
  setStatus: (id: number, status: 'ENABLED' | 'DISABLED') =>
    put<void>(`/tunnels/${id}/status`, { status }),
  remove: (id: number) => del<void>(`/tunnels/${id}`),
  checkSubdomain: (nodeId: number, subdomain: string) =>
    get<SubdomainCheck>('/tunnels/check-subdomain', { nodeId, subdomain }),
  nextPort: (nodeId: number) => get<{ port: number | null }>('/tunnels/next-port', { nodeId }),
  traffic: (id: number, range: '24h' | '7d' | '30d' = '24h') =>
    get<TunnelTrafficPoint[]>(`/tunnels/${id}/traffic`, { range })
}
