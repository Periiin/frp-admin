const actionLabels: Record<string, string> = {
  LOGIN: '登录',
  LOGOUT: '退出登录',
  LOGIN_FAILED: '登录失败',
  PASSWORD_CHANGE: '修改密码',
  USER_CREATE: '创建用户',
  USER_UPDATE: '修改用户',
  USER_STATUS: '修改用户状态',
  USER_RESET_PASSWORD: '重置密码',
  USER_DELETE: '删除用户',
  NODE_CREATE: '创建节点',
  NODE_UPDATE: '修改节点',
  NODE_DELETE: '删除节点',
  NODE_APPLY: '应用 frps 配置',
  NODE_APPLY_FAILED: '应用 frps 配置失败',
  NODE_ROTATE_TOKEN: '轮换节点 Token',
  NODE_DEPLOY_SCRIPT: '获取节点部署脚本',
  PORT_POOL_CREATE: '创建端口池',
  PORT_POOL_UPDATE: '修改端口池',
  PORT_POOL_DELETE: '删除端口池',
  CLIENT_CREATE: '创建客户端',
  CLIENT_UPDATE: '修改客户端',
  CLIENT_DELETE: '删除客户端',
  TUNNEL_CREATE: '创建隧道',
  TUNNEL_UPDATE: '修改隧道',
  TUNNEL_STATUS: '修改隧道状态',
  TUNNEL_DELETE: '删除隧道',
  CONFIG_DOWNLOAD: '下载配置',
  INSTALL_TOKEN_CREATE: '生成安装命令',
  ALERT_RESOLVE: '处理告警',
  ALERT_SETTINGS_UPDATE: '修改告警设置',
  ALERT_TEST: '测试告警通知',
  QUOTA_DISABLE: '流量配额停用',
  QUOTA_RECOVER: '流量配额恢复',
  AGENT_ENABLE: '启用 Agent',
  AGENT_ROTATE: '重新生成 Agent Token',
  AGENT_DISABLE: '停用 Agent',
  DOMAIN_ADD: '添加自定义域名',
  DOMAIN_VERIFY: '验证自定义域名',
  DOMAIN_CERT_ISSUE: '申请域名证书',
  DOMAIN_DELETE: '删除自定义域名',
  SYSTEM_CERT_RENEW: '续期系统证书',
  BACKUP_CREATE: '创建数据库备份',
  BACKUP_CREATE_FAILED: '数据库备份失败',
  BACKUP_DOWNLOAD: '下载数据库备份',
  BACKUP_RESTORE: '恢复数据库备份',
  BACKUP_DELETE: '删除数据库备份',
  FRPC_BINARY_UPLOAD: '上传 frpc 二进制',
  FRPC_BINARY_DELETE: '删除 frpc 二进制'
}

const alertTypeLabels: Record<string, string> = {
  NODE_OFFLINE: '节点离线',
  TUNNEL_OFFLINE: '隧道离线',
  TRAFFIC_THRESHOLD: '流量超限',
  QUOTA_EXCEEDED: '流量配额',
  AGENT_OFFLINE: 'Agent 离线',
  CERT_EXPIRY: '证书提醒',
  CERT_ISSUE_FAILED: '证书签发失败',
  CERT_RENEW_FAILED: '证书续期失败',
  DISK_USAGE: '磁盘空间',
  BACKUP_FAILED: '备份失败',
  BACKUP_STALE: '备份过期',
  TEST: '测试通知'
}

const alertLevelLabels: Record<string, string> = {
  INFO: '提示',
  WARNING: '警告',
  CRITICAL: '严重'
}

const notifyStatusLabels: Record<string, string> = {
  SENT: '已发送',
  PARTIAL: '部分成功',
  FAILED: '发送失败',
  SKIPPED: '未发送'
}

const targetLabels: Record<string, string> = {
  USER: '用户',
  NODE: '节点',
  PORT_POOL: '端口池',
  TUNNEL: '隧道',
  CLIENT: '客户端',
  SYSTEM: '系统',
  CUSTOM_DOMAIN: '自定义域名',
  FRPC_BINARY: 'frpc 二进制',
  SETTINGS: '设置',
  ALERT: '告警'
}

export function actionLabel(action: string): string {
  return actionLabels[action] ?? action
}

export function targetLabel(type?: string): string {
  if (!type) return '-'
  return targetLabels[type] ?? type
}

export function alertTypeLabel(type: string): string {
  return alertTypeLabels[type] ?? type
}

export function alertLevelLabel(level: string): string {
  return alertLevelLabels[level] ?? level
}

export function notifyStatusLabel(status?: string): string {
  if (!status) return '-'
  return notifyStatusLabels[status] ?? status
}
