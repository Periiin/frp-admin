import { del, get, post, put } from '@/utils/request'
import type {
  ApplyResult,
  ConfigHistory,
  DeployScriptResponse,
  Node,
  NodeOption,
  NodeTestResult
} from '@/types'

export interface NodePayload {
  name: string
  serverAddr: string
  bindPort: number
  adminAddr: string
  adminPort: number
  vhostHttpPort: number
  subdomainHost: string
  applyEnabled: boolean
}

export const nodeApi = {
  list: () => get<Node[]>('/nodes'),
  options: () => get<NodeOption[]>('/node-options'),
  get: (id: number) => get<Node>(`/nodes/${id}`),
  create: (data: NodePayload) =>
    post<{ node: Node; token: string; adminPassword: string }>('/nodes', data),
  update: (id: number, data: NodePayload) => put<Node>(`/nodes/${id}`, data),
  remove: (id: number) => del<void>(`/nodes/${id}`),
  test: (id: number) => post<NodeTestResult>(`/nodes/${id}/test`),
  preview: (id: number) => get<{ content: string }>(`/nodes/${id}/config-preview`),
  deployScript: (id: number) => get<DeployScriptResponse>(`/nodes/${id}/deploy-script`),
  apply: (id: number, reason: string) => post<ApplyResult>(`/nodes/${id}/apply`, { reason }),
  history: (id: number) => get<ConfigHistory[]>(`/nodes/${id}/config-history`),
  rotateToken: (id: number) => post<{ token: string }>(`/nodes/${id}/rotate-token`)
}
