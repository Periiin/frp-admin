# frp-admin 详细设计

> v0.1 · 2026-12-11
> 场景：个人 / 小团队自用 · 默认单节点，可管理多节点 · 配置支持自动下发（Agent）与手动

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
- 自定义域名（仅 HTTP 隧道）：添加域名后用 TXT 记录 `_frp-verify.<domain> = frp-admin-verify=<token>` 验证归属；平台通过 root 辅助脚本调用 `acme.sh`（HTTP-01 webroot）签发/续期证书，并生成独立 Nginx HTTPS server 配置反代到 frps vhost

---

## 3. 技术栈

| 层 | 选型 | 说明 |
|---|---|---|
| 后端 | Java 17 + Spring Boot 3.x | 单体应用，单 jar 部署 |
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
  bandwidth_limit TEXT,                             -- 如 "2MB"，空 = 不限；隧道未单独设置时作为默认带宽
  monthly_traffic_mb INTEGER NOT NULL DEFAULT 0,   -- 月流量配额 MB，0 = 不限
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
  apply_enabled         INTEGER NOT NULL DEFAULT 1, -- 1=平台自动写本机配置并重启；0=手动部署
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

-- 客户端（一台机器；绑定一个 frps 节点，手动模式用于聚合配置，Agent 模式复用）
CREATE TABLE frp_client (
  id             INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id        INTEGER NOT NULL REFERENCES sys_user(id),
  node_id        INTEGER REFERENCES frps_node(id),   -- 客户端绑定的节点
  name           TEXT    NOT NULL,
  agent_key_hash TEXT,                              -- Agent Token 的 SHA-256
  agent_message  TEXT,                              -- 最近一次应用结果
  agent_applied_at INTEGER,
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
  auto_disabled   INTEGER NOT NULL DEFAULT 0,       -- 是否因配额被自动停用
  disabled_reason TEXT,
  auto_disabled_at INTEGER,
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

-- 自定义域名（仅 HTTP 隧道）
CREATE TABLE custom_domain (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  tunnel_id       INTEGER NOT NULL REFERENCES tunnel(id) ON DELETE CASCADE,
  user_id         INTEGER NOT NULL REFERENCES sys_user(id),
  domain          TEXT    NOT NULL UNIQUE,              -- 小写 FQDN，全局唯一
  verify_token    TEXT    NOT NULL,
  verified        INTEGER NOT NULL DEFAULT 0,
  verified_at     INTEGER,
  cert_status     TEXT    NOT NULL DEFAULT 'NONE',      -- NONE / PENDING / ISSUED / FAILED
  cert_expires_at INTEGER,
  cert_error      TEXT,
  created_at      INTEGER NOT NULL,
  updated_at      INTEGER NOT NULL
);
CREATE INDEX idx_custom_domain_tunnel ON custom_domain(tunnel_id);
CREATE INDEX idx_custom_domain_user   ON custom_domain(user_id);

-- 流量采样（分钟级增量，保留 7 天）
CREATE TABLE traffic_sample (
  id             INTEGER PRIMARY KEY AUTOINCREMENT,
  tunnel_id      INTEGER NOT NULL REFERENCES tunnel(id) ON DELETE CASCADE,
  sampled_at     INTEGER NOT NULL,
  in_bytes       INTEGER NOT NULL DEFAULT 0,   -- 本次增量
  out_bytes      INTEGER NOT NULL DEFAULT 0,
  conn_count     INTEGER NOT NULL DEFAULT 0,
  cumulative_in  INTEGER NOT NULL DEFAULT 0,   -- frps 当日累计，用于重启后计算增量
  cumulative_out INTEGER NOT NULL DEFAULT 0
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

-- 告警事件
CREATE TABLE alert_event (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  type          TEXT    NOT NULL,                 -- NODE_OFFLINE / TUNNEL_OFFLINE / TRAFFIC_THRESHOLD
  level         TEXT    NOT NULL,                 -- INFO / WARNING / CRITICAL
  target_type   TEXT,
  target_id     INTEGER,
  title         TEXT    NOT NULL,
  message       TEXT,
  status        TEXT    NOT NULL DEFAULT 'OPEN',  -- OPEN / CLOSED
  dedup_key     TEXT,
  notify_status TEXT,                             -- SENT / PARTIAL / FAILED / SKIPPED
  notified_at   INTEGER,
  created_at    INTEGER NOT NULL,
  closed_at     INTEGER
);
CREATE INDEX idx_alert_status ON alert_event(status, created_at);
CREATE INDEX idx_alert_dedup  ON alert_event(dedup_key, status);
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
log.to = "console"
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
customDomains = ["blog.example.com"]
```

- Token 只在配置正文中出现，界面默认脱敏；下载/复制动作写审计。
- `customDomains` 只包含该隧道下已通过 TXT 验证的自定义域名。

- Token 只在配置正文中出现，界面默认脱敏；下载/复制动作写审计。
- `bandwidthLimitMode = "server"` 让服务端强制限速，客户端改配置也绕不过。
- 隧道未设置 `bandwidthLimit` 时继承所属用户的 `sys_user.bandwidth_limit`；两者都为空则不限。
- `log.to = "console"`：Linux 由 systemd 收集日志，Windows 由计划任务隐藏窗口运行，避免两台机器路径不一致。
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
enablePrometheus = true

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

> `proxyBindAddr` 保持默认（跟随 `bindAddr`）。**不要设为 `127.0.0.1`**：它同时作用于 vhost 和 TCP 远程端口，会让 10000-19999 也只绑定本机。`8081` 应由安全组/防火墙阻止公网访问。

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
- 采样行同时记录 frps 当日累计值（`cumulative_in/out`），平台重启后据此计算增量，避免重复计入
- 若当前值小于上次值，判定为跨天或 frps 重启，增量 = 当前值
- 采样时同步 UPSERT 到 `traffic_daily`；每日 03:30 清理 7 天前采样、365 天前日汇总

**查询粒度**

- 24h：5 分钟桶
- 7d / 30d：按天聚合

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

### 5.6 告警

触发来源：

- 节点连续 3 次健康检查失败 → `NODE_OFFLINE`（CRITICAL）
- 隧道从 ONLINE 变为 OFFLINE、曾被在线过且期望状态为 ENABLED → `TUNNEL_OFFLINE`（WARNING）
- 单隧道今日流量达到阈值 → `TRAFFIC_THRESHOLD`（WARNING，每天每隧道一次）
- 用户月流量配额超限 → `QUOTA_EXCEEDED`（WARNING，每月每用户一次，见 5.7）

规则：

- 同一 `dedup_key` 在未处理前不会重复生成和发送
- 节点/隧道恢复在线时自动关闭对应 OPEN 事件并发送恢复通知
- 流量超限事件不自动关闭，由管理员处理，或次日按新的日期 key 重新生成
- 告警总开关关闭时不生成新事件

通知渠道：

- Webhook：通用 JSON / 钉钉机器人 / 企业微信机器人；钉钉支持加签
- 邮件：SMTP + SSL / STARTTLS；密码或授权码使用 `APP_SECRET_KEY` 加密存储
- 通知异步发送，结果写入 `notify_status`（SENT / PARTIAL / FAILED / SKIPPED）
- 设置页支持发送测试通知，验证渠道配置

### 5.7 流量配额

- 用户字段 `monthly_traffic_mb`，`0` 表示不限
- 用量 = 该用户所有隧道当月 `traffic_daily` 的上下行之和
- 达到配额后，将该用户所有 ENABLED 隧道置为 DISABLED，并记录 `auto_disabled=1`、`disabled_reason`、`auto_disabled_at`
- 生成 `QUOTA_EXCEEDED` 告警（`dedup_key = quota-{userId}-{YYYY-MM}`），并写审计
- 超限期间禁止手动启用 quota 停用的隧道，禁止创建新隧道
- 管理员提高配额或进入下月后自动恢复：清空 auto_disabled、重新启用隧道、关闭告警并写审计
- 手动模式下停用只影响后续生成的配置，客户端重新拉取配置后才会真正断开

### 5.8 Agent 自动下发

- 客户端详情启用 Agent：生成长期 Token，存 SHA-256 哈希，安装命令只显示一次
- 安装脚本安装/更新 frpc、初始配置、Agent 常驻脚本和服务
  - Linux：`frp-agent.sh`、`frp-agent.service`、`/etc/frp/frpc.toml`
  - Windows：`frp-agent.ps1`、开机启动计划任务 `frp-admin-agent`、`%ProgramData%\frp-admin\frpc.toml`
- Agent 每 30 秒 `GET /api/agent/config`（Bearer Token），比较 ETag
- 配置变化时：`frpc verify` → 备份 → 原子写入 → 重启 frpc → 失败回滚 → `POST /api/agent/report`
- Linux 使用 `systemctl restart frpc`；Windows 使用 `Start-Process frpc.exe -c frpc.toml` 管理子进程
- 平台记录 `last_seen_at`、`version`、`agent_message`、`agent_applied_at`
- Token 轮换会使旧 Agent 失效；停用 Agent 只停止自动下发，不会断开已运行的 frpc
- Agent 端点公开但 Token 鉴权；Token 只显示一次
- 启用 Agent 后，隧道启停/删除、配额停用等变更约 30 秒内自动应用

### 5.9 自定义域名与证书自动化

- 仅 HTTP 隧道支持，每个隧道最多 10 个域名；域名全局唯一，禁止使用平台自身域名、节点地址及 `subDomainHost` 后缀
- 添加域名时生成随机 `verify_token`，返回 TXT 记录：`_frp-verify.<domain>` = `frp-admin-verify=<token>`
- 验证通过 DoH JSON 接口（默认 `https://dns.alidns.com/resolve`）查询 TXT；通过后置 `verified=1` 并写入 frpc 配置
- 证书签发：平台异步调用 sudo 辅助脚本 `frp-cert-helper issue <domain>`：
  1. 写入仅监听 80 的临时 Nginx server（`/.well-known/acme-challenge/` 指向 webroot）并 reload
  2. 执行 `acme.sh --issue -d <domain> --webroot <webroot>`（HTTP-01）
  3. 执行 `acme.sh --install-cert` 安装 fullchain/key 到证书目录，并记录 `--reloadcmd`
  4. 写入 80 + 443 完整 Nginx server（443 反代 `127.0.0.1:8081`，`.well-known` 放行）并 `nginx -t` + reload
  5. 输出 `CERT_EXISTS=1` / `CERT_EXPIRES_AT=<epoch>`，平台更新证书状态与到期时间
- 失败时清理临时 Nginx 配置并回滚到原有配置；错误信息写入 `cert_error`
- 平台每 6 小时调用辅助脚本 `status` 刷新到期时间；acme.sh 自带 cron 在到期前自动续期并执行 install-cert 的 reloadcmd
- 删除域名或删除隧道会调用辅助脚本 `remove` 清理 Nginx 配置、证书与 acme.sh 记录
- 证书自动化开关 `DOMAIN_CERT_ENABLED` 默认关闭；关闭时仅允许域名管理与 TXT 验证，不允许签发证书
- Nginx 反代目标按隧道所属节点确定：`apply_enabled=1`（本机节点）用 `127.0.0.1:<vhostHttpPort>`；手动节点用 `<serverAddr>:<vhostHttpPort>`

### 5.10 多节点

- `frps_node` 支持多条记录；端口池、客户端、隧道、流量采样、告警均按 `node_id` 隔离
- 节点状态轮询和流量采样遍历所有节点，直连各节点 `adminAddr:adminPort`
- **自动配置下发**（`apply_enabled=1`）：全平台最多一个节点；`apply` 写入本机 `FRPS_CONFIG` 并执行本机重启命令
- **手动配置下发**（`apply_enabled=0`）：仅生成/预览 `frps.toml`，`apply` 返回 400；管理员复制到该节点部署
- 新建节点 `applyEnabled` 默认 false；存量节点迁移默认 1，保持单机升级兼容
- HTTP 子域名入口：每个节点使用自己的 `subdomainHost`，DNS 与 Nginx 需按节点分别指向对应服务器
- 自定义域名：平台本机 Nginx 反代到隧道所属节点的 `vhostHttpPort`（本机 `127.0.0.1`，远端 `serverAddr`）

### 5.11 系统运维

- **系统证书**：辅助脚本新增 `system-status` / `system-renew` 子命令
  - `system-status` 输出证书文件是否存在、到期时间（epoch 毫秒）、Subject/Issuer、SAN
  - `system-renew` 执行 `SYSTEM_RENEW_CMD`（默认 `acme.sh --renew -d admin.turtlewiki.com --force`），再执行 `acme.sh --install-cert` 写到 `SYSTEM_CERT_FILE` / `SYSTEM_CERT_KEY_FILE` 并 reload Nginx；`SYSTEM_INSTALL_CERT=0` 可跳过再次安装
  - 平台异步执行续期并缓存状态；`DOMAIN_CERT_ENABLED=true` 时每小时检查一次，到期/缺失/状态检查失败触发 `CERT_EXPIRY` 告警
- **SQLite 备份**：使用 `sqlite-jdbc` 原生在线 backup/restore API
  - 每日 03:00（`BACKUP_CRON`）自动备份；文件名 `frp-admin-yyyyMMdd-HHmmss-SSS.db`，权限 0600
  - 写入后对备份执行 `PRAGMA integrity_check`；保留 `BACKUP_RETENTION_DAYS` 天
  - 恢复前校验备份完整性，使用在线 restore 覆盖运行库并复核 `integrity_check`
  - 失败触发 `BACKUP_FAILED` CRITICAL，成功自动关闭；超过 36 小时无备份触发 `BACKUP_STALE`
- **系统监控**：
  - 每 60 秒检查启用 Agent 的客户端，`last_seen_at`（未上报过用 `updated_at`）超过 `AGENT_OFFLINE_SECONDS` 触发 `AGENT_OFFLINE`
  - 每 5 分钟采样数据库所在磁盘，使用率达到 `DISK_WARN_PERCENT` 触发 `DISK_USAGE`，低于 `DISK_RESOLVE_PERCENT` 自动关闭
  - 自定义域名证书 30 天内到期/已过期/丢失触发 `CERT_EXPIRY`；签发失败触发 `CERT_ISSUE_FAILED`；清除域名时同步关闭
- **frpc 二进制管理**：
  - 上传接口校验 ELF/PE 魔数（≤64MB），按 `frpc-<version>-<arch>`（Windows 增加 `-windows-<arch>.exe`）保存到 `FRPC_BIN_DIR`
  - 列表扫描目录并计算/缓存 SHA-256；`/api/agent/frpc-bin/meta` 返回文件名、大小与 SHA-256
  - 二进制下载响应带 `X-Checksum-Sha256`；Linux/Windows 安装脚本先拉取元数据，下载后校验 SHA-256 再安装
- **自动化测试**：`backend/src/test` 下 Spring Boot + MockMvc 集成测试，内嵌 mock DoH 与 fake helper，覆盖核心管理链路

### 5.12 端口冲突检测与节点部署辅助

- **本机端口扫描**：`HostPortScanner` 优先执行 `ss -lntnp` 解析端口、监听地址、进程名和 PID；`ss` 不可用时回退读取 `/proc/net/tcp` 与 `/proc/net/tcp6`
- **节点端口冲突校验**：`NodePortConflictService` 仅对 `adminAddr` 为本机回环地址的节点生效
  - 检查 `bindPort`、`adminPort`、`vhostHTTPPort` 是否被本机其他进程监听，以及节点自身三个端口是否重复
  - 检查是否与同机其他节点的对应端口冲突
  - 检查是否落在同机其他节点的端口池范围内
  - 创建、编辑节点时返回 `409` 和中文冲突明细
- **端口池冲突校验**：
  - 同机节点的端口池区间不能重叠
  - 端口池不能包含同机其他节点的 `bindPort`、`adminPort`、`vhostHTTPPort`
- **手动节点部署脚本**：
  - `GET /api/nodes/{id}/deploy-script` 返回独立部署脚本
  - 配置路径 `/etc/frp/frps-node-<id>.toml`，日志 `/var/log/frp/frps-node-<id>.log`，服务 `frps-node-<id>.service`
  - 不改动 `/etc/frp/frps.toml` 与 `frps.service`，可与已有节点同机共存
  - 脚本包含权限设置、`frps verify`、systemd 服务创建、启动与状态检查
- **客户端空配置提示**：客户端没有启用中的隧道时，详情页会提示下载的 `frpc.toml` 不会转发任何服务；生成安装命令和下载配置时也会弹出警告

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
| GET | `/api/clients/{id}/config/download` | 下载 frpc.toml |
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
| GET | `/api/tunnels/{tunnelId}/domains` | 自定义域名列表（含 TXT 验证信息） |
| POST | `/api/tunnels/{tunnelId}/domains` | 添加自定义域名（仅 HTTP 隧道） |
| POST | `/api/domains/{id}/verify` | 校验 TXT 并标记已验证 |
| POST | `/api/domains/{id}/issue-cert` | 异步申请 HTTPS 证书 |
| DELETE | `/api/domains/{id}` | 删除域名并清理 Nginx/证书 |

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

**告警（ADMIN）**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/alerts` | 告警列表（状态 / 类型筛选） |
| GET | `/api/alerts/summary` | 未处理告警数量 |
| PUT | `/api/alerts/{id}/resolve` | 处理告警 |
| GET | `/api/alert-settings` | 通知渠道配置 |
| PUT | `/api/alert-settings` | 修改通知配置 |
| POST | `/api/alert-settings/test` | 发送测试通知 |

**系统运维（ADMIN）**

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/system/status` | 磁盘用量 + 系统证书状态 |
| POST | `/api/system/cert/renew` | 异步续期系统证书 |
| GET | `/api/backups` | 数据库备份列表 |
| POST | `/api/backups` | 立即备份 |
| GET | `/api/backups/{name}/download` | 下载备份 |
| POST | `/api/backups/{name}/restore` | 恢复备份（body `{confirm:"RESTORE"}`） |
| DELETE | `/api/backups/{name}` | 删除备份 |
| GET | `/api/frpc-binaries` | frpc 二进制列表（含 SHA-256） |
| POST | `/api/frpc-binaries` | multipart 上传 `file, os, arch, version?` |
| DELETE | `/api/frpc-binaries/{filename}` | 删除 frpc 二进制 |

**Agent（公开，Token 鉴权）**

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/clients/{id}/agent-token` | 生成/轮换 Agent Token（仅显示一次） |
| DELETE | `/api/clients/{id}/agent` | 停用 Agent |
| GET | `/api/install/frp-agent.sh` | Linux Agent 安装脚本（Agent Token 鉴权） |
| GET | `/api/install/frp-agent.ps1` | Windows Agent 安装脚本（Agent Token 鉴权） |
| GET | `/api/agent/config` | 拉取 frpc 配置，返回 ETag |
| GET | `/api/agent/frpc-bin?arch=amd64&os=linux` | 下载 frpc 二进制（`os=linux/windows`） |
| POST | `/api/agent/report` | 上报应用结果、版本 |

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

### 7.2.1 移动端适配

- 入口通过 `navigator.userAgent`（与请求 UA 一致）识别 `mobile / tablet / desktop`，在 `<html>` 写入 `device-*` class；支持 `?device=mobile|tablet|desktop` 调试覆盖
- 手机端：
  - 左侧导航改为抽屉，顶部栏紧凑
  - 隧道、客户端、告警列表改为卡片；运维备份/二进制表格隐藏次要列
  - 弹窗宽度限制为 `calc(100vw - 24px)` 并内部滚动；MessageBox/Message 自适应
  - 表单两列折叠为单列；输入框字号 16px 防止 iOS 缩放；底部保留 safe-area
- 平板/桌面端沿用原有响应式断点，不改变布局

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
- Token：默认 24 小时，活跃自动续期；禁用用户、重置密码、删除用户时调用 `StpUtil.logout(userId)` 强制下线（Sa-Token）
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
- 自定义域名必须 TXT 验证；证书辅助脚本只能通过受限 sudoers 调用，脚本内部再次校验域名格式，Nginx 配置只写 `frp-domain-<domain>.conf`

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
├── dist/                       # 前端静态文件，Nginx 直接托管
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
        client_max_body_size 64m;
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

- 平台默认每日 03:00 开始在线备份 SQLite 到 `BACKUP_DIR`（留空为数据库同级 `backup` 目录），保留 `BACKUP_RETENTION_DAYS` 天
- 支持「系统运维」页面立即备份、下载、删除与恢复；失败/过期会触发告警
- 手工兜底：`sqlite3 /opt/frp-admin/data/frp-admin.db ".backup '/opt/frp-admin/backup/db-$(date +%F).db'"`
- frps 配置由 `frps_config_history` + 文件备份双重保留

### 9.5 构建与发布

- 本地或 CI 构建 `backend/target/frp-admin-*.jar` 与 `frontend/dist/`
- 2C2G 服务器只运行、不构建
- 上传 jar 到 `/opt/frp-admin/app.jar`，dist 到 `/opt/frp-admin/dist/`
- Nginx 从 `/opt/frp-admin/dist` 托管前端，`/api/` 反代到 `127.0.0.1:8080`
- 静态文件权限：`chmod -R a+rX /opt/frp-admin/dist`
- 发布：替换 jar/dist → `systemctl restart frp-admin` → `/api/health` → 失败回滚上一版

---

## 10. 已知限制（首版必须接受）

1. **未启用 Agent 时无法即时断开客户端**：平台禁用/删除隧道只是不再生成到配置里，用户机器上已运行的 frpc 仍会继续转发，直到用户重新下载配置并 `frpc reload` 或重启服务。启用 Agent 后，变更约 30 秒内自动应用。
2. **frp token 全局共享**：拿到配置的人可以绕过平台自行添加代理。缓解：`allowPorts` 限制端口范围、`subDomainHost` 限制域名、审计与信任边界。根治：P2 的 frps server plugin 动态鉴权（每用户 token + `NewProxy` 实时校验）。
3. **多节点**：平台可管理多个节点；仅一个本机节点支持自动写入并重启 frps，其余节点需手动部署配置；重启 frps 会瞬断该节点下的隧道（客户端会自动重连）。
4. **SQLite 单写**：适合当前规模；用户量明显增长再迁 PostgreSQL。
5. **自定义域名**仅支持 HTTP 隧道；证书通过 HTTP-01（A 记录指向本服务器、80 端口公网可达）签发；泛域名证书仍依赖 DNS 服务商 API。
6. **流量统计精度**依赖 frps 的当日累计值，5 分钟采样，跨天重置有少量误差。
7. **SQLite 恢复为在线覆盖**：恢复后以备份中的用户、密码和配置为准，当前页面需刷新；恢复前建议先下载当前备份。
8. **系统证书续期**依赖 acme.sh 已保存的 DNS-01 配置或自定义 `SYSTEM_RENEW_CMD`，续期成功后的 `--install-cert` 会复制证书并 reload Nginx。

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
