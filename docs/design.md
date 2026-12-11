# frp-admin 详细设计

> v0.1 · 2026-12-11
> 场景：个人 / 小团队自用 · 单 frps 节点 · 配置先手动下发，数据模型预留 Agent

---

## 1. 范围与假设

- 用户规模：< 20 人，隧道数 < 200
- 部署形态：单台 2C2G 服务器，Nginx + Spring Boot + frps + SQLite 同机
- 角色：`ADMIN`（平台管理员，1–2 人）、`USER`（普通用户，自管隧道）
- 首版隧道类型：`TCP`、`HTTP`；`UDP` / `HTTPS` / `STCP` / `XTCP` 预留枚举
- 域名：`turtlewiki.com`（DNS 托管在华为云）
  - 平台：`admin.turtlewiki.com`
  - 隧道：`*.frp.turtlewiki.com`
- frps：已安装 **0.63.0**，使用 TOML 配置
- 证书：已有 HTTPS 能力，Nginx 持有 `admin.turtlewiki.com` + `*.frp.turtlewiki.com` 的 SAN 证书
- 配置下发：用户在平台生成 frpc 配置 / 一键安装脚本，自己在目标机器执行
- Agent：首版不做，但 `frp_client` 表、`client_id` 关联和 `/api/agent/*` 路由预留

**非目标（首版）**：计费、套餐、多节点、自定义域名、团队空间、客户端自动升级。

---

## 2. 总体架构

```
                         ┌────────────────────────────────┐
   浏览器 ──HTTPS:443──▶ │ Nginx                          │
                         │  admin.turtlewiki.com → :8080     │──▶ Spring Boot ──▶ SQLite
                         │  *.frp.turtlewiki.com   → :8081     │         │
                         └────────────────────────────────┘         │ HTTP Basic
                                                                    ▼
   用户机器 frpc ──7000/TLS──▶ frps ◀──────────────────── 127.0.0.1:7500 (admin API)
                                 │
                                 ├─ vhost :8081（仅本机）──▶ 按 Host 转发给 frpc
                                 └─ 10000-19999 ──────────▶ 按端口转发给 frpc
```

设计原则：

1. **平台是控制面**，不进入隧道数据链路。平台故障不影响已建立的隧道。
2. **平台是 frps 配置的唯一来源**。管理员不手改 `/etc/frp/frps.toml`，所有变更走平台的「预览 → 校验 → 应用 → 回滚」流程。
3. **HTTPS 统一在 Nginx 终止**。frps 只开 vhost HTTP 端口并绑定 `127.0.0.1`，泛域名证书由 Nginx 持有，避免给每个客户端分发证书。
4. **配置聚合单位是「客户端」**（一台机器），不是单条隧道。一个客户端 = 一份 frpc.toml = 多个 `[[proxies]]`。

### 2.1 端口规划

| 端口 | 监听方 | 用途 | 是否公网 |
|---|---|---|---|
| 80 | Nginx | ACME 验证 + 301 跳转 | 是 |
| 443 | Nginx | 平台后台 + 隧道 HTTPS | 是 |
| 7000 | frps | frpc 接入（强制 TLS） | 是 |
| 7500 | frps | dashboard / admin API | 仅 127.0.0.1 |
| 8080 | Spring Boot | 平台 API | 仅 127.0.0.1 |
| 8081 | frps | vhost HTTP | 仅 127.0.0.1 |
| 10000–19999 | frps | TCP 隧道端口池 | 是 |

### 2.2 域名与证书

- `admin.turtlewiki.com`：平台入口
- `*.frp.turtlewiki.com`：隧道子域名，frps `subDomainHost = "frp.turtlewiki.com"`
- 证书：一张 SAN 证书，包含 `admin.turtlewiki.com` 和 `*.frp.turtlewiki.com`，用 ACME **DNS-01** 签发（`acme.sh` + DNS 服务商 API），续期后 reload Nginx
- 自定义域名（P1）：用户域名需先做 TXT 归属验证，证书单独处理

---

## 3. 技术栈

| 层 | 选型 | 说明 |
|---|---|---|
| 后端 | Java 21 + Spring Boot 3.x | 单体应用，单 jar 部署 |
| ORM | MyBatis-Plus | SQLite 下比 JPA 省心 |
| 数据库 | SQLite（WAL 模式） | 单文件、零运维、进程内 |
| 迁移 | Flyway（优先）；不兼容则启动时执行版本化 `schema.sql` | 落地时验证 |
| 认证 | Sa-Token | 比 Spring Security 少样板；Token 走 `Authorization: Bearer` |
| 参数校验 | spring-boot-starter-validation | |
| 限流 | Bucket4j | 登录、通用 API |
| API 文档 | springdoc-openapi | `/swagger-ui` 仅内网/管理员 |
| 定时任务 | Spring `@Scheduled` | 不用 Quartz |
| 前端 | Vue 3 + TypeScript + Vite + Element Plus + Pinia + Vue Router + ECharts + Axios | 基于 Element Plus 定制 Material 3 风格主题 |
| 部署 | systemd + Nginx | 不用 Docker（frps 端口多，宿主网络更简单） |

**JVM 参数（2G 机器）**

```
-Xms128m -Xmx320m -XX:MaxMetaspaceSize=160m -XX:+UseSerialGC
-XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8 -Duser.timezone=Asia/Shanghai
```

**SQLite JDBC URL**

```
jdbc:sqlite:/opt/frp-admin/data/frp-admin.db?journal_mode=WAL&busy_timeout=5000&foreign_keys=on&synchronous=NORMAL
```

约定：单实例部署，不要多个进程同时打开同一个库文件。

---

## 4. 数据模型

### 4.1 关系概览

```
sys_user 1──N frp_client 1──N tunnel N──1 frps_node 1──N port_pool
sys_user 1──N tunnel
tunnel   1──N traffic_sample / traffic_daily
frps_node 1──N frps_config_history
```

### 4.2 DDL

> 时间统一存 epoch 毫秒（INTEGER），布尔存 0/1，枚举存 TEXT。前端负责格式化。

```sql
-- 用户
CREATE TABLE sys_user (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  username        TEXT    NOT NULL UNIQUE,
  password_hash   TEXT    NOT NULL,                 -- BCrypt
  display_name    TEXT,
  role            TEXT    NOT NULL DEFAULT 'USER',  -- ADMIN / USER
  status          TEXT    NOT NULL DEFAULT 'ACTIVE',-- ACTIVE / DISABLED
  max_tunnels     INTEGER NOT NULL DEFAULT 20,
  max_ports       INTEGER NOT NULL DEFAULT 20,
  bandwidth_limit TEXT,                             -- 如 "2MB"，空 = 不限
  last_login_at   INTEGER,
  created_at      INTEGER NOT NULL,
  updated_at      INTEGER NOT NULL
);

-- frps 节点
CREATE TABLE frps_node (
  id                    INTEGER PRIMARY KEY AUTOINCREMENT,
  name                  TEXT    NOT NULL,
  server_addr           TEXT    NOT NULL,           -- 客户端连接的地址，如 frp.turtlewiki.com
  bind_port             INTEGER NOT NULL DEFAULT 7000,
  admin_addr            TEXT    NOT NULL DEFAULT '127.0.0.1',
  admin_port            INTEGER NOT NULL DEFAULT 7500,
  admin_user            TEXT,
  admin_password_cipher TEXT,                       -- AES-GCM
  token_cipher          TEXT    NOT NULL,           -- AES-GCM
  vhost_http_port       INTEGER NOT NULL DEFAULT 8081,
  subdomain_host        TEXT    NOT NULL,           -- frp.turtlewiki.com
  status                TEXT    NOT NULL DEFAULT 'UNKNOWN', -- ONLINE/OFFLINE/UNKNOWN
  version               TEXT,
  last_checked_at       INTEGER,
  created_at            INTEGER NOT NULL,
  updated_at            INTEGER NOT NULL
);

-- 端口池（allowPorts 由此派生）
CREATE TABLE port_pool (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  node_id    INTEGER NOT NULL REFERENCES frps_node(id),
  start_port INTEGER NOT NULL,
  end_port   INTEGER NOT NULL,
  enabled    INTEGER NOT NULL DEFAULT 1,
  remark     TEXT,
  created_at INTEGER NOT NULL
);

-- 客户端（一台机器；手动模式用于聚合配置，Agent 模式复用）
CREATE TABLE frp_client (
  id             INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id        INTEGER NOT NULL REFERENCES sys_user(id),
  name           TEXT    NOT NULL,
  agent_key_hash TEXT,                              -- 预留，Agent 鉴权
  last_seen_at   INTEGER,
  last_seen_ip   TEXT,
  version        TEXT,
  status         TEXT    NOT NULL DEFAULT 'UNKNOWN',-- ONLINE/OFFLINE/UNKNOWN
  created_at     INTEGER NOT NULL,
  updated_at     INTEGER NOT NULL
);

-- 隧道
CREATE TABLE tunnel (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id         INTEGER NOT NULL REFERENCES sys_user(id),
  node_id         INTEGER NOT NULL REFERENCES frps_node(id),
  client_id       INTEGER REFERENCES frp_client(id),
  name            TEXT    NOT NULL,                 -- 展示名
  proxy_name      TEXT    NOT NULL,                 -- frp 全局唯一名 u{uid}-{slug}
  type            TEXT    NOT NULL,                 -- TCP / HTTP / UDP / HTTPS / STCP / XTCP
  local_ip        TEXT    NOT NULL DEFAULT '127.0.0.1',
  local_port      INTEGER NOT NULL,
  remote_port     INTEGER,                          -- TCP/UDP
  subdomain       TEXT,                             -- HTTP
  custom_domains  TEXT,                             -- JSON 数组，P1
  encryption      INTEGER NOT NULL DEFAULT 0,
  compression     INTEGER NOT NULL DEFAULT 0,
  bandwidth_limit TEXT,
  status          TEXT    NOT NULL DEFAULT 'ENABLED', -- 期望状态 ENABLED/DISABLED
  runtime_status  TEXT    NOT NULL DEFAULT 'UNKNOWN', -- 观测状态 ONLINE/OFFLINE/UNKNOWN
  last_online_at  INTEGER,
  remark          TEXT,
  created_at      INTEGER NOT NULL,
  updated_at      INTEGER NOT NULL
);

CREATE UNIQUE INDEX uk_tunnel_proxy_name   ON tunnel(node_id, proxy_name);
CREATE UNIQUE INDEX uk_tunnel_remote_port  ON tunnel(node_id, remote_port)  WHERE remote_port IS NOT NULL;
CREATE UNIQUE INDEX uk_tunnel_subdomain    ON tunnel(node_id, subdomain)    WHERE subdomain IS NOT NULL;
CREATE INDEX        idx_tunnel_user        ON tunnel(user_id);
CREATE INDEX        idx_tunnel_client      ON tunnel(client_id);

-- 流量采样（分钟级增量，保留 7 天）
CREATE TABLE traffic_sample (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  tunnel_id  INTEGER NOT NULL REFERENCES tunnel(id) ON DELETE CASCADE,
  sampled_at INTEGER NOT NULL,
  in_bytes   INTEGER NOT NULL DEFAULT 0,
  out_bytes  INTEGER NOT NULL DEFAULT 0,
  conn_count INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX idx_traffic_sample ON traffic_sample(tunnel_id, sampled_at);

-- 日汇总（保留 365 天）
CREATE TABLE traffic_daily (
  tunnel_id INTEGER NOT NULL REFERENCES tunnel(id) ON DELETE CASCADE,
  day       TEXT    NOT NULL,                       -- yyyy-MM-dd
  in_bytes  INTEGER NOT NULL DEFAULT 0,
  out_bytes INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (tunnel_id, day)
);

-- 审计日志
CREATE TABLE audit_log (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id     INTEGER,
  username    TEXT,
  action      TEXT    NOT NULL,                     -- LOGIN / TUNNEL_CREATE / ...
  target_type TEXT,
  target_id   INTEGER,
  detail      TEXT,                                 -- JSON
  ip          TEXT,
  user_agent  TEXT,
  created_at  INTEGER NOT NULL
);
CREATE INDEX idx_audit_time ON audit_log(created_at);
CREATE INDEX idx_audit_user ON audit_log(user_id, created_at);

-- 平台配置（KV）
CREATE TABLE sys_config (
  key        TEXT PRIMARY KEY,
  value      TEXT,
  updated_at INTEGER
);

-- frps 配置变更历史
CREATE TABLE frps_config_history (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  node_id    INTEGER NOT NULL REFERENCES frps_node(id),
  content    TEXT    NOT NULL,
  reason     TEXT,
  created_by INTEGER,
  created_at INTEGER NOT NULL
);
CREATE INDEX idx_frps_config_history ON frps_config_history(node_id, created_at);
```

### 4.3 关键约定

- **删除策略**：用户有隧道时不允许删除，只能禁用；隧道硬删除，审计日志保留快照。
- **端口/子域名在隧道禁用时仍占用**，删除后释放，保证重新启用时入口不变。
- **`allowPorts` 不能为空**：frp 中空 `allowPorts` 等于放行所有端口。应用配置前必须校验至少有一个启用的端口池，否则拒绝。
- **端口池可以覆盖敏感端口，但平台生成 `allowPorts` 时会自动剔除**，隧道分配时也会跳过；敏感端口永远不会被暴露。敏感端口默认清单可配置。

---

## 5. 核心流程

### 5.1 隧道创建与资源分配

```
创建请求
  ├─ 校验 client 归属、类型、本地端口 1-65535、名称合法
  ├─ TCP/UDP：remotePort 为空则从启用的端口池自动分配
  │    ├─ 指定端口：必须落在端口池内、非敏感端口、未被占用
  │    └─ 自动分配：按端口升序找第一个空闲端口
  ├─ HTTP：subdomain 为空则按 u{userId}-{slug} 生成
  │    ├─ 校验正则 ^[a-z0-9]([a-z0-9-]{0,30}[a-z0-9])?$
  │    ├─ 校验保留词（www/api/admin/mail/frp/ns1…）
  │    └─ 冲突时自动追加 -2、-3
  └─ 插入，依赖唯一索引兜底；自动分配冲突时重试 3 次
```

- 配额：创建前校验用户 `max_tunnels` / `max_ports`。
- 代理名 `proxy_name` 全局唯一（按节点），格式 `u{userId}-{slug}`。
- 访问地址：
  - TCP：`{server_addr}:{remote_port}`
  - HTTP：`https://{subdomain}.{subdomain_host}`

### 5.2 frpc 配置生成

按客户端聚合，只包含 `status = ENABLED` 的隧道，按 id 排序保证输出稳定。

```toml
serverAddr = "frp.turtlewiki.com"
serverPort = 7000
auth.token = "<节点 token>"
transport.tls.enable = true
log.to = "/var/log/frp/frpc.log"
log.level = "info"
log.maxDays = 7

[[proxies]]
name = "u2-nas-ssh"
type = "tcp"
localIP = "127.0.0.1"
localPort = 22
remotePort = 10022
transport.useEncryption = true
transport.useCompression = true
transport.bandwidthLimit = "2MB"
transport.bandwidthLimitMode = "server"

[[proxies]]
name = "u2-web"
type = "http"
localIP = "127.0.0.1"
localPort = 8080
subdomain = "u2-web"
```

- Token 只在配置正文中出现，界面默认脱敏；下载/复制动作写审计。
- `bandwidthLimitMode = "server"` 让服务端强制限速，客户端改配置也绕不过。
- 生成前可选执行 `frpc verify -c <临时文件>`（需要 frpc 二进制），失败则返回错误。

### 5.3 frps 配置生成与应用（含回滚）

平台根据 DB 状态渲染 `frps.toml`：

```toml
bindAddr = "0.0.0.0"
bindPort = 7000

auth.method = "token"
auth.token = "<node token>"

webServer.addr = "127.0.0.1"
webServer.port = 7500
webServer.user = "<admin user>"
webServer.password = "<admin password>"
webServer.enablePrometheus = true

transport.tls.force = true
transport.maxPoolCount = 10
transport.tcpMux = true

# 由启用的端口池合并生成，禁止为空
allowPorts = [
  { start = 10000, end = 19999 }
]

vhostHTTPPort = 8081
subDomainHost = "frp.turtlewiki.com"

log.to = "/var/log/frp/frps.log"
log.level = "info"
log.maxDays = 7
```

应用流程（管理员触发，带每节点互斥锁）：

```
1. 渲染配置 → 写临时文件 /etc/frp/frps.toml.tmp
2. 执行 frps verify -c /etc/frp/frps.toml.tmp（超时 5s）
3. 备份当前配置到 /var/lib/frp-admin/backup/frps-{timestamp}.toml
4. 原子替换 /etc/frp/frps.toml
5. systemctl restart frps
6. 轮询 http://127.0.0.1:7500/api/serverinfo，最多 15s
7. 失败：恢复备份 → 重启 → 返回错误并告警
8. 成功：写入 frps_config_history + 审计日志
```

权限方案：

- 平台以 `frpadmin` 用户运行，`/etc/frp` 属 `frpadmin:frp`，权限 `750`
- sudoers 仅放行固定命令：
  ```
  frpadmin ALL=(root) NOPASSWD: /bin/systemctl restart frps, /bin/systemctl is-active frps
  ```

### 5.4 状态与流量采集

**在线状态（每 30s）**

1. `GET http://127.0.0.1:7500/api/serverinfo` → 节点 `ONLINE/OFFLINE`、版本号
2. 对每种类型 `GET /api/proxy/{type}` → 得到活跃代理列表
3. 按 `proxy_name` 匹配隧道，更新 `runtime_status`、`last_online_at`
4. 节点连续 3 次失败标记 `OFFLINE`，其下隧道置 `UNKNOWN`

**流量（每 5 分钟）**

- frps 代理对象包含 `todayTrafficIn` / `todayTrafficOut` / `curConns`（当日累计值）
- 平台在内存中保存上一次采样值，计算增量后写入 `traffic_sample`
- 若当前值小于上次值，判定为跨天重置，增量 = 当前值
- 重启后首次采样增量记 0，避免虚增
- 每日 00:10 汇总前一天数据到 `traffic_daily`，清理 7 天前采样、365 天前日汇总

**查询粒度**

- 24h：5 分钟点
- 7d：按小时聚合
- 30d：按天聚合

### 5.5 一键安装流程

```
POST /api/clients/{id}/install-token
  → { token, expiresAt, command }
  command: curl -fsSL "https://admin.turtlewiki.com/api/install/frpc.sh?token=xxx" | sudo bash
```

安装脚本（平台动态渲染，token 内嵌）：

1. 识别 `x86_64 / aarch64 / armv7l`
2. 从平台下载 frpc 二进制（平台本地缓存，带 SHA-256 校验）
3. 从平台拉取该客户端的 `frpc.toml`
4. 安装到 `/usr/local/bin/frpc`、`/etc/frp/frpc.toml`
5. 创建 `frp` 系统用户、写入 systemd unit、`enable --now`
6. 输出 `systemctl status frpc` 结果

Token 规则：绑定单个客户端、TTL 10 分钟、最多使用 5 次、仅 HTTPS、使用记录入审计。

---

## 6. API 设计

### 6.1 约定

- Base：`/api`
- 认证：`Authorization: Bearer <token>`（Sa-Token）
- 请求/响应：`application/json; charset=utf-8`
- 统一响应：
  ```json
  { "code": 0, "message": "ok", "data": {} }
  ```
  `code = 0` 成功；失败时 `code` 与 HTTP 状态码一致（400/401/403/404/409/429/500）。
- 分页：`page` 从 1 开始，`size` 默认 20、最大 100；响应 `{ list, total, page, size }`
- 时间：epoch 毫秒
- 权限：`ADMIN` 可访问全部；`USER` 仅能操作 `user_id = 自己` 的资源，越权统一返回 404

### 6.2 接口清单

**认证**

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/auth/login` | 登录，返回 token + 用户信息 |
| POST | `/api/auth/logout` | 退出 |
| GET | `/api/auth/me` | 当前用户 |
| PUT | `/api/auth/password` | 修改密码 |

**用户（ADMIN）**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/users` | 列表（分页、关键词） |
| POST | `/api/users` | 创建 |
| GET | `/api/users/{id}` | 详情 |
| PUT | `/api/users/{id}` | 修改资料/配额 |
| PUT | `/api/users/{id}/status` | 启用/禁用 |
| POST | `/api/users/{id}/reset-password` | 重置密码 |
| DELETE | `/api/users/{id}` | 删除（有隧道时拒绝） |

**节点（ADMIN）**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/nodes` | 列表 |
| POST | `/api/nodes` | 创建（自动生成 token/admin 密码） |
| GET | `/api/nodes/{id}` | 详情 |
| PUT | `/api/nodes/{id}` | 修改 |
| DELETE | `/api/nodes/{id}` | 删除（需无隧道） |
| POST | `/api/nodes/{id}/test` | 连通性测试 |
| GET | `/api/nodes/{id}/config-preview` | 渲染 frps.toml 预览 |
| POST | `/api/nodes/{id}/apply` | 校验 + 写入 + 重启 + 回滚 |
| GET | `/api/nodes/{id}/config-history` | 配置历史 |
| POST | `/api/nodes/{id}/rotate-token` | 轮换 token（高风险，二次确认） |

**端口池（ADMIN）**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/nodes/{id}/port-pools` | 列表 |
| POST | `/api/nodes/{id}/port-pools` | 新增（区间不重叠） |
| PUT | `/api/port-pools/{id}` | 修改 |
| DELETE | `/api/port-pools/{id}` | 删除（有隧道占用时拒绝） |
| GET | `/api/nodes/{id}/ports/usage` | 端口占用视图 |

**客户端**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/clients` | 我的/全部客户端 |
| POST | `/api/clients` | 创建 |
| GET | `/api/clients/{id}` | 详情 |
| PUT | `/api/clients/{id}` | 改名 |
| DELETE | `/api/clients/{id}` | 删除（有隧道时拒绝） |
| GET | `/api/clients/{id}/config` | 配置预览/下载（`download=true`） |
| POST | `/api/clients/{id}/install-token` | 生成安装命令 |
| GET | `/api/install/frpc.sh` | 安装脚本（token 鉴权，公开） |
| GET | `/api/install/frpc.toml` | 配置下载（token 鉴权，公开） |
| GET | `/api/install/frpc-bin` | 二进制下载（token 鉴权，公开） |

**隧道**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/tunnels` | 列表（类型/状态/关键词/客户端） |
| POST | `/api/tunnels` | 创建，支持自动分配端口/子域名 |
| GET | `/api/tunnels/{id}` | 详情（含访问地址、运行状态） |
| PUT | `/api/tunnels/{id}` | 修改 |
| DELETE | `/api/tunnels/{id}` | 删除 |
| PUT | `/api/tunnels/{id}/status` | 启用/禁用 |
| GET | `/api/tunnels/{id}/traffic` | 流量（24h/7d/30d） |
| GET | `/api/tunnels/check-subdomain` | 子域名可用性检查 |

**仪表盘**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/dashboard/overview` | 隧道数/在线数/用户数/今日流量/节点状态 |
| GET | `/api/dashboard/traffic` | 全局流量趋势 |
| GET | `/api/dashboard/top-tunnels` | 流量 Top N |

**审计（ADMIN）**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/audit-logs` | 分页 + 用户/动作/时间过滤 |

**设置（ADMIN）**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/settings` | 平台配置 |
| PUT | `/api/settings` | 修改 |
| GET | `/api/settings/sensitive-ports` | 敏感端口 |
| PUT | `/api/settings/sensitive-ports` | 修改 |

**预留（Agent，P1）**

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/agent/register` | Agent 注册，换取凭证 |
| POST | `/api/agent/heartbeat` | 心跳 + 版本/状态 |
| GET | `/api/agent/config` | 拉取 frpc 配置 |
| POST | `/api/agent/report` | 上报运行结果 |

**健康检查**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/health` | 存活探针（公开、无敏感信息） |

### 6.3 关键接口示例

**登录**

```json
POST /api/auth/login
{ "username": "admin", "password": "******" }

→ 200
{
  "code": 0,
  "data": {
    "token": "xxxxx",
    "user": { "id": 1, "username": "admin", "displayName": "管理员", "role": "ADMIN" }
  }
}
```

**创建 TCP 隧道**

```json
POST /api/tunnels
{
  "clientId": 3,
  "name": "nas-ssh",
  "type": "TCP",
  "localIp": "127.0.0.1",
  "localPort": 22,
  "remotePort": null,
  "encryption": true,
  "compression": false,
  "bandwidthLimit": "2MB",
  "remark": "群晖 SSH"
}

→ 200
{
  "code": 0,
  "data": {
    "id": 12,
    "proxyName": "u2-nas-ssh",
    "type": "TCP",
    "remotePort": 10022,
    "accessAddress": "frp.turtlewiki.com:10022",
    "status": "ENABLED",
    "runtimeStatus": "UNKNOWN"
  }
}
```

**创建 HTTP 隧道**

```json
POST /api/tunnels
{
  "clientId": 3,
  "name": "blog",
  "type": "HTTP",
  "localIp": "127.0.0.1",
  "localPort": 8080,
  "subdomain": null
}

→ 200
{
  "code": 0,
  "data": {
    "id": 13,
    "proxyName": "u2-blog",
    "subdomain": "u2-blog",
    "accessAddress": "https://u2-blog.frp.turtlewiki.com"
  }
}
```

**冲突错误**

```json
→ 409
{ "code": 409, "message": "端口 10022 已被占用" }
```

**应用 frps 配置**

```json
POST /api/nodes/1/apply
{ "reason": "新增端口池 10000-19999" }

→ 200
{ "code": 0, "data": { "success": true, "durationMs": 3200, "version": 7 } }

→ 500
{ "code": 500, "message": "frps 健康检查失败，已回滚到上一版本", "data": { "verifyOutput": "..." } }
```

---

## 7. 前端设计

### 7.1 路由与页面

| 路由 | 页面 | 说明 |
|---|---|---|
| `/login` | 登录 | 用户名 + 密码 |
| `/` | 仪表盘 | 统计卡片、流量趋势、Top 隧道、节点状态、最近审计 |
| `/tunnels` | 隧道列表 | 筛选、状态徽标、快速复制访问地址 |
| `/tunnels/new` | 新建隧道向导 | 5 步：类型 → 本地服务 → 远程入口 → 高级 → 完成 |
| `/tunnels/:id` | 隧道详情 | 状态、访问信息、配置预览、流量图、操作 |
| `/clients` | 客户端列表 | 在线状态、隧道数 |
| `/clients/:id` | 客户端详情 | 安装命令、配置预览/下载、该客户端下隧道 |
| `/admin/nodes` | 节点列表（ADMIN） | 状态、版本 |
| `/admin/nodes/:id` | 节点详情（ADMIN） | Tab：基本设置 / 端口池 / 配置预览与历史 / 状态 |
| `/admin/users` | 用户管理（ADMIN） | 配额、启用/禁用、重置密码 |
| `/admin/audit` | 审计日志（ADMIN） | 时间、用户、动作、IP |
| `/admin/settings` | 系统设置（ADMIN） | 敏感端口、保留子域名、Token TTL、frpc 版本 |
| `/profile` | 个人中心 | 改密码、查看自己的配额 |

布局：左侧菜单 + 顶栏（用户、退出）；`ADMIN` 才显示管理菜单。

### 7.2 新建隧道向导

1. **类型**：TCP / HTTP 卡片选择（其余置灰「即将支持」）
2. **本地服务**：客户端选择（可内联新建「这台机器叫什么」）、`localIp`、`localPort`
3. **远程入口**：
   - TCP：端口自动分配（展示池内可用数量），可手动指定
   - HTTP：子域名自动生成，实时预览 `https://xxx.frp.turtlewiki.com`，带可用性校验
4. **高级**：加密、压缩、带宽限制、备注
5. **完成**：配置预览 + 一键安装命令 + 下载按钮

### 7.3 工程结构

```
frontend/src/
├── api/            # axios 封装 + 各模块 API
├── components/     # StatCard、StatusBadge、ConfigViewer、TrafficChart…
├── layouts/        # AdminLayout
├── router/
├── stores/         # auth、app
├── utils/          # request、format、validate
└── views/
    ├── login/
    ├── dashboard/
    ├── tunnel/
    ├── client/
    ├── admin/
    │   ├── nodes/
    │   ├── users/
    │   ├── audit/
    │   └── settings/
    └── profile/
```

后端包结构：

```
com.example.frpadmin
├── config/         # SaToken、MyBatis、Web、Scheduling、Crypto
├── common/         # Result、PageResult、异常、枚举、工具
├── auth/
├── user/
├── node/           # 节点、端口池、frps 配置渲染/执行
├── client/
├── tunnel/         # 隧道、分配、frpc 配置生成
├── monitor/        # 轮询、流量、仪表盘
├── audit/
├── settings/
└── agent/          # P1 预留
```

---

## 8. 安全设计

**认证与会话**

- BCrypt（cost 10）存储密码，最少 8 位
- 登录失败：同用户名/IP 5 次锁 15 分钟；登录接口限流 10 次/分钟/IP
- Token：默认 24 小时，活跃自动续期；支持管理员强制下线（Sa-Token）
- 前端 Token 存 `localStorage`，配合严格 CSP；所有写操作走 `Authorization` 头，无 CSRF 面

**授权**

- 两级角色；服务层统一做资源归属校验，禁止仅靠前端隐藏
- 所有按 id 查询的 SQL 带 `user_id` 条件（ADMIN 除外）
- 越权返回 404，不泄露资源是否存在

**秘密管理**

- frps token、dashboard 密码用 AES-GCM 加密存库，密钥来自环境变量 `APP_SECRET_KEY`（32 字节 Base64）
- API 返回一律脱敏（`abcd****wxyz`），明文只出现在生成的配置中
- 日志过滤器屏蔽 `token`、`password`、`Authorization`

**入口控制**

- 敏感端口默认拒绝；ADMIN 可带 `confirmSensitive=true` 强制创建，必须写审计
- 子域名白名单正则 + 保留词；`subDomainHost` 之外的域名无法通过 frps 路由
- 端口池与 `allowPorts` 对齐；禁止空 `allowPorts`
- 自定义域名（P1）必须 TXT 验证归属

**平台自身**

- frps dashboard/admin API 仅监听 `127.0.0.1`
- Nginx：TLS 1.2+、HSTS、`X-Content-Type-Options`、`X-Frame-Options: DENY`、基础 CSP
- CORS 仅允许平台域名（开发环境单独放行 `localhost:5173`）
- 通用 API 限流 300 次/分钟/用户
- 安装 token：10 分钟、5 次、绑定客户端、仅 HTTPS
- SQLite 文件与备份权限 `600`
- 审计日志覆盖：登录、登出、用户增删改、隧道增删改/启停、配置下载、节点配置应用、token 轮换、设置修改

**已知信任边界**

- 手动模式下 frpc 在用户机器上，平台无法强制终止已运行的进程；token 全局共享。详见「已知限制」。

---

## 9. 部署方案

### 9.1 目录结构

```
/opt/frp-admin/
├── app.jar
├── config/application.yml
├── data/
│   ├── frp-admin.db
│   └── bin/                    # 缓存的 frpc 二进制
├── backup/
└── logs/

/etc/frp/frps.toml             # 平台生成，frpadmin:frp 640
/usr/local/bin/frps
/var/lib/frp-admin/backup/     # frps 配置历史备份
/var/log/frp/frps.log
/etc/nginx/conf.d/frp-admin.conf
/etc/systemd/system/frp-admin.service
/etc/systemd/system/frps.service
```

### 9.2 systemd

`frps.service`：

```ini
[Unit]
Description=frp server
After=network.target

[Service]
Type=simple
User=frp
Group=frp
ExecStart=/usr/local/bin/frps -c /etc/frp/frps.toml
Restart=always
RestartSec=5
LimitNOFILE=65535
NoNewPrivileges=true
PrivateTmp=true

[Install]
WantedBy=multi-user.target
```

`frp-admin.service`：

```ini
[Unit]
Description=frp admin platform
After=network.target

[Service]
Type=simple
User=frpadmin
Group=frpadmin
Environment="JAVA_OPTS=-Xms128m -Xmx320m -XX:MaxMetaspaceSize=160m -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError -Dfile.encoding=UTF-8 -Duser.timezone=Asia/Shanghai"
EnvironmentFile=/opt/frp-admin/config/env
ExecStart=/usr/bin/java $JAVA_OPTS -jar /opt/frp-admin/app.jar
Restart=always
RestartSec=5
NoNewPrivileges=true
PrivateTmp=true

[Install]
WantedBy=multi-user.target
```

### 9.3 Nginx 要点

```nginx
# 平台
server {
    listen 443 ssl http2;
    server_name admin.turtlewiki.com;
    ssl_certificate     /etc/nginx/certs/turtlewiki.com.pem;   # SAN: admin + *.frp
    ssl_certificate_key /etc/nginx/certs/turtlewiki.com.key;

    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        client_max_body_size 10m;
    }
}

# 隧道 vhost（默认 server）
server {
    listen 443 ssl http2 default_server;
    server_name *.frp.turtlewiki.com;
    ssl_certificate     /etc/nginx/certs/turtlewiki.com.pem;
    ssl_certificate_key /etc/nginx/certs/turtlewiki.com.key;

    location / {
        proxy_pass http://127.0.0.1:8081;
        proxy_set_header Host $host;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_read_timeout 3600s;
    }
}
```

### 9.4 备份

- 每日 03:00：`sqlite3 /opt/frp-admin/data/frp-admin.db ".backup '/opt/frp-admin/backup/db-$(date +%F).db'"`
- 保留 7 天
- frps 配置由 `frps_config_history` + 文件备份双重保留

### 9.5 构建与发布

- 本地或 CI 构建 `app.jar` 与前端 `dist/`
- 2G 服务器只运行、不构建
- 发布脚本：上传 jar → `systemctl restart frp-admin` → 健康检查 `/api/health` → 失败回滚上一版 jar

---

## 10. 已知限制（首版必须接受）

1. **手动模式无法即时断开客户端**：平台禁用/删除隧道只是不再生成到配置里，用户机器上已运行的 frpc 仍会继续转发，直到用户重新下载配置并 `frpc reload` 或重启服务。UI 需明确提示「等待客户端重载」。
2. **frp token 全局共享**：拿到配置的人可以绕过平台自行添加代理。缓解：`allowPorts` 限制端口范围、`subDomainHost` 限制域名、审计与信任边界。根治：P2 的 frps server plugin 动态鉴权（每用户 token + `NewProxy` 实时校验）。
3. **单节点**：frps 重启会瞬断所有隧道（客户端会自动重连）。配置变更尽量批量、择时。
4. **SQLite 单写**：适合当前规模；用户量明显增长再迁 PostgreSQL。
5. **自定义域名**未支持；泛域名证书依赖 DNS 服务商 API。
6. **流量统计精度**依赖 frps 的当日累计值，5 分钟采样，跨天重置有少量误差。

---

## 11. 里程碑与验收

### M1 基础骨架（3–5 天）

- Spring Boot + Vue 工程、SQLite、迁移脚本
- 登录/登出、用户管理、RBAC
- 节点创建、token 生成、frps 配置预览/应用/回滚
- 端口池管理

**验收**：管理员能创建节点并把生成的 frps.toml 应用成功；错误配置能自动回滚。

### M2 隧道主流程（5–7 天）

- 客户端 CRUD
- 隧道 CRUD、端口/子域名自动分配、冲突处理
- frpc 配置生成、一键安装脚本、二进制缓存
- 配额校验

**验收**：从平台创建 TCP/HTTP 隧道 → 在测试机执行一键安装 → 公网可访问；端口/子域名冲突返回 409。

### M3 观测与安全（3–5 天）

- 节点/隧道状态轮询、流量采样与图表
- 仪表盘、审计日志
- 敏感端口、保留子域名、限流、登录锁定
- 部署脚本、备份、验收测试

**验收**：禁用隧道后重新下载的配置不含该代理；普通用户无法访问他人资源；审计覆盖所有写操作；整机常驻内存 < 800MB。

### P1（后续）

- Agent 自动下发/热重载
- 告警（邮件/Webhook/钉钉/企微）
- 泛域名证书自动续期
- 流量配额与超限停用
- 自定义域名 + TXT 验证
- UDP/HTTPS/STCP

### P2

- frps server plugin 动态鉴权
- 多节点
- 开放 API / Webhook
- 团队与项目

---

## 12. 已确认事项

1. **域名与 DNS**：主域名 `turtlewiki.com`，DNS 托管在**华为云**。证书使用 `acme.sh` 的 `dns_huaweicloud` 插件（DNS-01）签发，SAN 包含 `admin.turtlewiki.com` 和 `*.frp.turtlewiki.com`。
2. **frps 现状**：已安装 **0.63.0**，使用 TOML 配置。
3. **自动重启权限**：允许平台通过受限 sudoers 执行 `systemctl restart frps`。
4. **frpc 二进制来源**：由平台本地缓存并分发，不从 GitHub 实时下载。管理员将 `frpc` 二进制放入 `/opt/frp-admin/data/bin/`，平台按版本/架构提供下载并校验 SHA-256。
5. **HTTP 隧道**：域名和证书已具备，架构上支持；首版先以 TCP 打通链路，HTTP 随 M2 一起上线。
6. **用户量级**：按 < 20 人 / < 200 隧道设计；SQLite 与 5 分钟采样足够。

### 遗留决策（不阻塞开发）

- 隧道禁用后客户端不会立即断开（手动模式固有限制），UI 需明确提示。
- 自定义域名、告警、Agent 放 P1；server plugin 放 P2。

