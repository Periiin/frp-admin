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
  monthlyTrafficMb: number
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
  applyEnabled: boolean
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
  openAlerts: number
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

export type TunnelType = 'TCP' | 'HTTP'

export interface FrpClient {
  id: number
  userId: number
  username?: string
  nodeId?: number
  nodeName?: string
  name: string
  status: string
  agentEnabled: boolean
  agentMessage?: string
  agentAppliedAt?: number
  version?: string
  lastSeenIp?: string
  tunnelCount: number
  onlineTunnelCount: number
  lastSeenAt?: number
  createdAt: number
}

export interface Tunnel {
  id: number
  userId: number
  username?: string
  clientId: number
  clientName?: string
  nodeId: number
  nodeName?: string
  name: string
  proxyName: string
  type: TunnelType
  localIp: string
  localPort: number
  remotePort?: number
  subdomain?: string
  accessAddress?: string
  encryption: number
  compression: number
  bandwidthLimit?: string
  autoDisabled: number
  disabledReason?: string
  status: 'ENABLED' | 'DISABLED'
  runtimeStatus: string
  lastOnlineAt?: number
  remark?: string
  createdAt: number
}

export interface NodeOption {
  id: number
  name: string
  serverAddr: string
  subdomainHost: string
  status: string
}

export interface SubdomainCheck {
  available: boolean
  message: string
}

export interface InstallTokenResponse {
  token: string
  expiresAt: number
  command: string
}

export interface ChartPoint {
  label: string
  inBytes: number
  outBytes: number
}

export interface TunnelTrafficPoint {
  time: number
  inBytes: number
  outBytes: number
}

export type CertStatus = 'NONE' | 'PENDING' | 'ISSUED' | 'FAILED'

export interface CustomDomain {
  id: number
  tunnelId: number
  domain: string
  verifyName: string
  verifyValue: string
  verified: boolean
  certStatus: CertStatus
  certExpiresAt?: number
  certError?: string
  accessAddress: string
  createdAt: number
  updatedAt?: number
}

export interface SystemCertStatus {
  enabled: boolean
  exists: boolean
  status: string
  expiresAt?: number
  daysLeft?: number
  subject?: string
  issuer?: string
  domains: string[]
  file?: string
  renewing: boolean
  renewMessage?: string
  renewAt?: number
  checkedAt: number
  message?: string
}

export interface DiskStatus {
  path: string
  totalBytes: number
  usableBytes: number
  usedBytes: number
  usedPercent: number
  checkedAt: number
}

export interface SystemStatus {
  disk: DiskStatus
  cert: SystemCertStatus
}

export interface HostPortInfo {
  port: number
  address: string
  process?: string
  pid?: number
}

export interface DeployScriptResponse {
  serviceName: string
  configPath: string
  logPath: string
  content: string
}

export interface BackupFile {
  name: string
  size: number
  createdAt: number
}

export interface FrpcBinaryInfo {
  filename: string
  os: string
  arch: string
  version: string
  size: number
  updatedAt: number
  sha256: string
  current: boolean
}

export interface AlertEvent {
  id: number
  type: string
  level: string
  targetType?: string
  targetId?: number
  title: string
  message?: string
  status: 'OPEN' | 'CLOSED'
  notifyStatus?: string
  notifiedAt?: number
  createdAt: number
  closedAt?: number
}

export interface AlertSettings {
  enabled: boolean
  nodeOffline: boolean
  tunnelOffline: boolean
  trafficThresholdMb: number
  webhookUrl: string
  webhookType: string
  webhookSecret: string
  emailEnabled: boolean
  emailHost: string
  emailPort: number
  emailUsername: string
  emailPassword: string
  emailFrom: string
  emailTo: string
  emailSsl: boolean
}
