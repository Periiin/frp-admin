export interface ApiResult<T> {
  code: number
  message: string
  data: T
}

export interface PageResult<T> {
  list: T[]
  total: number
  page: number
  size: number
}

export type Role = 'ADMIN' | 'USER'
export type UserStatus = 'ACTIVE' | 'DISABLED'
export type NodeStatus = 'ONLINE' | 'OFFLINE' | 'UNKNOWN'

export interface User {
  id: number
  username: string
  displayName?: string
  role: Role
  status: UserStatus
  maxTunnels: number
  maxPorts: number
  bandwidthLimit?: string
  lastLoginAt?: number
  createdAt: number
}

export interface Node {
  id: number
  name: string
  serverAddr: string
  bindPort: number
  adminAddr: string
  adminPort: number
  adminUser?: string
  tokenMasked: string
  vhostHttpPort: number
  subdomainHost: string
  status: NodeStatus
  version?: string
  lastCheckedAt?: number
  createdAt: number
}

export interface PortPool {
  id: number
  nodeId: number
  startPort: number
  endPort: number
  enabled: number
  remark?: string
  createdAt: number
}

export interface AuditLog {
  id: number
  userId?: number
  username?: string
  action: string
  targetType?: string
  targetId?: number
  detail?: string
  ip?: string
  userAgent?: string
  createdAt: number
}

export interface DashboardNodeSummary {
  id: number
  name: string
  status: NodeStatus
  version?: string
  lastCheckedAt?: number
}

export interface DashboardAuditItem {
  id: number
  username?: string
  action: string
  targetType?: string
  targetId?: number
  ip?: string
  createdAt: number
}

export interface DashboardOverview {
  users: number
  tunnels: number
  onlineTunnels: number
  nodes: number
  onlineNodes: number
  todayInBytes: number
  todayOutBytes: number
  nodeList: DashboardNodeSummary[]
  recentAudits: DashboardAuditItem[]
}

export interface TrafficPoint {
  day: string
  inBytes: number
  outBytes: number
}

export interface NodeTestResult {
  ok: boolean
  version?: string
  latencyMs: number
  message: string
}

export interface ApplyResult {
  success: boolean
  durationMs: number
  historyId: number
}

export interface ConfigHistory {
  id: number
  reason?: string
  content: string
  createdBy?: number
  createdAt: number
}
