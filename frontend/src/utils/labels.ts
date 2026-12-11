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
  PORT_POOL_CREATE: '创建端口池',
  PORT_POOL_UPDATE: '修改端口池',
  PORT_POOL_DELETE: '删除端口池'
}

const targetLabels: Record<string, string> = {
  USER: '用户',
  NODE: '节点',
  PORT_POOL: '端口池',
  TUNNEL: '隧道',
  CLIENT: '客户端',
  SETTINGS: '设置'
}

export function actionLabel(action: string): string {
  return actionLabels[action] ?? action
}

export function targetLabel(type?: string): string {
  if (!type) return '-'
  return targetLabels[type] ?? type
}
