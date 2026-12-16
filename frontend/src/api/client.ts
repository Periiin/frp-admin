import { del, download, get, post, put } from '@/utils/request'
import type { FrpClient, InstallTokenResponse } from '@/types'

export interface ClientCreatePayload {
  name: string
  nodeId: number
}

export const clientApi = {
  list: (keyword?: string) =>
    get<FrpClient[]>('/clients', keyword ? { keyword } : undefined),
  get: (id: number) => get<FrpClient>(`/clients/${id}`),
  create: (data: ClientCreatePayload) => post<FrpClient>('/clients', data),
  update: (id: number, name: string) => put<FrpClient>(`/clients/${id}`, { name }),
  remove: (id: number) => del<void>(`/clients/${id}`),
  config: (id: number) => get<{ content: string; filename: string }>(`/clients/${id}/config`),
  downloadConfig: (id: number, filename = 'frpc.toml') =>
    download(`/clients/${id}/config/download`, filename),
  createInstallToken: (id: number) =>
    post<InstallTokenResponse>(`/clients/${id}/install-token`),
  createAgentToken: (id: number) =>
    post<{ token: string; command: string; windowsCommand: string }>(`/clients/${id}/agent-token`),
  disableAgent: (id: number) => del<void>(`/clients/${id}/agent`)
}
