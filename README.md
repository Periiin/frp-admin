# frp-admin

自托管 FRP 管理平台：Spring Boot 3 + Vue 3 + SQLite，界面参考 Material 3。

管理端包含：登录与 RBAC、用户管理、frps 节点接入、端口池、`frps.toml` 预览 / 校验 / 应用 / 回滚、审计日志、仪表盘。

> 详细设计见 [docs/design.md](docs/design.md)。

## 当前进度

- **M1 已完成**：工程骨架、登录、用户管理、节点管理、端口池、frps 配置应用与回滚、审计日志、仪表盘
- **M2 已完成**：客户端 CRUD、TCP/HTTP 隧道、端口/子域名自动分配、frpc 配置生成、一键安装命令、客户端/隧道运行状态轮询
- **M3 已完成**：流量采样、日汇总、趋势图、告警（节点/隧道/流量 + Webhook/钉钉/企微/邮件）、流量配额超限自动停用、Agent 自动下发（Linux systemd / Windows 计划任务）、用户默认带宽继承、禁用/重置密码/删除用户强制下线、自定义域名（TXT 验证 + HTTPS 证书自动签发/续期）、多节点管理（每节点独立隧道/端口池/流量；仅一个本机节点自动下发 frps 配置，其余节点手动部署）
- **运维增强已完成**：系统证书状态/异步续期、SQLite 每日自动备份/保留/下载/恢复、Agent 离线与磁盘/证书/备份告警、frpc 二进制上传管理与 SHA-256 校验、本机端口占用检测、同机节点端口/端口池冲突校验、手动节点部署脚本生成、后端核心集成测试

## 目录结构

```
backend/          Spring Boot 3.4 + MyBatis-Plus + SQLite + Sa-Token
frontend/         Vue 3 + TypeScript + Vite + Element Plus（Material 3 主题）
deploy/           Nginx / systemd / sudoers / 环境变量示例
docs/design.md    详细设计
```

## 本地开发

依赖：JDK 17+、Maven 3.9+、Node.js 18+。

### 后端

```bash
cd backend
export APP_SECRET_KEY="$(openssl rand -base64 32)"
mvn spring-boot:run
```

- 首次启动自动创建管理员 `admin`，初始密码来自 `APP_ADMIN_PASSWORD`（默认 `admin123`）
- SQLite 默认写入 `./data/frp-admin.db`
- 默认只监听 `127.0.0.1:8080`
- 本机没有 frps 时保持 `FRP_APPLY_ENABLED=false`，配置预览可用，应用会拒绝

### 前端

```bash
cd frontend
npm install
npm run dev
```

访问 http://localhost:5173 ，`/api` 由 Vite 代理到 `127.0.0.1:8080`。若 5173 被占用，Vite 会自动使用下一个空闲端口，以终端输出为准。

### 构建

需要 JDK 17+（后端 `pom.xml` 的 `java.version` 为 17）。

```bash
cd backend && mvn -DskipTests package
cd frontend && npm run build
```

产物：

- `backend/target/frp-admin-0.1.0.jar`
- `frontend/dist/`

> 2C2G 服务器不要在机器上构建，本地或 CI 构建后上传。

上传到服务器：

```bash
scp backend/target/frp-admin-0.1.0.jar root@server:/opt/frp-admin/app.jar
scp -r frontend/dist root@server:/opt/frp-admin/dist
ssh root@server 'chmod -R a+rX /opt/frp-admin/dist'
```

Nginx 从 `/opt/frp-admin/dist` 托管前端，`/api/` 反代到 `127.0.0.1:8080`。

## 环境变量

| 变量 | 默认值 | 说明 |
|---|---|---|
| `APP_DB_PATH` | `./data/frp-admin.db` | SQLite 文件路径 |
| `SERVER_PORT` | `8080` | 平台监听端口（始终只绑定 `127.0.0.1`） |
| `APP_SECRET_KEY` | 开发用固定值 | **生产必须覆盖**，Base64 编码的 32 字节 |
| `APP_ADMIN_PASSWORD` | `admin123` | 首次启动创建 admin 的密码 |
| `APP_PUBLIC_BASE_URL` | 空 | 安装命令里的外部地址，生产建议设为 `https://admin.turtlewiki.com` |
| `FRPC_BIN_DIR` | `./data/bin` | 平台缓存的 frpc 二进制目录 |
| `FRP_APPLY_ENABLED` | `false` | 是否允许平台校验、写入并重启 frps |
| `FRP_TRAFFIC_INTERVAL_MS` | `300000` | 流量采样间隔，默认 5 分钟 |
| `FRPS_BIN` | `/usr/local/bin/frps` | frps 二进制路径，用于 `frps verify` |
| `FRPS_CONFIG` | `/etc/frp/frps.toml` | frps 配置文件路径 |
| `FRPS_BACKUP_DIR` | `/var/lib/frp-admin/backup` | 配置备份目录 |
| `FRPS_RESTART_CMD` | `sudo systemctl restart frps` | 重启命令 |
| `DOMAIN_CERT_ENABLED` | `false` | 是否启用自定义域名证书自动化（需要 root helper） |
| `DOMAIN_CERT_HELPER` | `sudo /usr/local/bin/frp-cert-helper` | 证书辅助脚本命令 |
| `DOMAIN_DNS_RESOLVER_URL` | `https://dns.alidns.com/resolve` | 自定义域名 TXT 验证使用的 DoH JSON 接口 |
| `BACKUP_ENABLED` | `true` | 是否启用每日 SQLite 自动备份 |
| `BACKUP_DIR` | 空 | 备份目录；留空使用数据库文件同级的 `backup` 子目录 |
| `BACKUP_RETENTION_DAYS` | `14` | 备份保留天数，`0` 表示不自动清理 |
| `BACKUP_CRON` | `0 0 3 * * *` | 自动备份 cron（Spring 6 段：秒 分 时 日 月 周） |
| `AGENT_OFFLINE_SECONDS` | `180` | Agent 超过该秒数未上报触发离线告警 |
| `DISK_WARN_PERCENT` | `85` | 磁盘使用率告警阈值 |
| `DISK_RESOLVE_PERCENT` | `80` | 磁盘使用率低于该值时自动关闭告警 |

生成密钥：

```bash
openssl rand -base64 32
```

## 生产部署（turtlewiki.com）

服务器要求：Linux + systemd、JDK 17+（systemd 单元默认使用 `/usr/bin/java`）、Nginx、frps 0.63.0（需自行安装）。

### 域名与证书

- 平台：`admin.turtlewiki.com`
- 隧道：`*.frp.turtlewiki.com`（frps `subDomainHost = "frp.turtlewiki.com"`）
- 证书：一张 SAN 证书，包含 `admin.turtlewiki.com` 和 `*.frp.turtlewiki.com`
- 华为云 DNS 使用 `acme.sh` 的 `dns_huaweicloud` 插件（DNS-01）。该插件用 IAM 用户名/密码认证，需要设置：

```bash
export HUAWEICLOUD_Username="IAM 用户名"
export HUAWEICLOUD_Password="IAM 密码"
export HUAWEICLOUD_DomainName="账号名/主账号"
export HUAWEICLOUD_Region="cn-north-4"   # 按 DNS 区域填写，默认 ap-southeast-1

acme.sh --issue --dns dns_huaweicloud \
  -d admin.turtlewiki.com -d '*.frp.turtlewiki.com'
```

签发后安装到 Nginx 配置引用的路径：

```bash
mkdir -p /etc/nginx/certs
acme.sh --install-cert -d admin.turtlewiki.com \
  --key-file       /etc/nginx/certs/turtlewiki.com.key \
  --fullchain-file /etc/nginx/certs/turtlewiki.com.pem \
  --reloadcmd      "systemctl reload nginx"
```

### 目录与权限

```bash
sudo useradd -r -s /usr/sbin/nologin frp || true
sudo useradd -r -m -s /usr/sbin/nologin frpadmin || true

sudo mkdir -p /opt/frp-admin/{data,backup,logs} /etc/frp /var/lib/frp-admin/backup /var/log/frp
sudo chown -R frpadmin:frpadmin /opt/frp-admin
sudo chown -R frpadmin:frpadmin /var/lib/frp-admin
sudo chown -R frpadmin:frp /etc/frp
# setgid：平台生成的 frps.toml 自动继承 frp 组，frps 才能读取
sudo chmod 2750 /etc/frp
sudo chown -R frp:frp /var/log/frp

# frpc 二进制缓存（可选，M2 使用）
sudo mkdir -p /opt/frp-admin/data/bin
sudo chown frpadmin:frpadmin /opt/frp-admin/data/bin
```

### systemd

```bash
sudo cp deploy/frps.service /etc/systemd/system/
sudo cp deploy/frp-admin.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now frps
```

`deploy/env.example` 复制到 `/opt/frp-admin/config/env`，填入真实密钥后启动平台：

```bash
sudo mkdir -p /opt/frp-admin/config
sudo cp deploy/env.example /opt/frp-admin/config/env
sudo chmod 600 /opt/frp-admin/config/env
sudo systemctl enable --now frp-admin
```

### Nginx

```bash
sudo cp deploy/nginx-frp-admin.conf /etc/nginx/conf.d/frp-admin.conf
sudo nginx -t && sudo systemctl reload nginx
```

> 宝塔面板环境：Nginx 配置目录是 `/www/server/panel/vhost/nginx/`，服务用 `/etc/init.d/nginx` 管理，`/etc/nginx` 可能不存在。

要点：

- `admin.turtlewiki.com` 反代到 `127.0.0.1:8080`（如改 `SERVER_PORT`，同步修改这里的 `proxy_pass`）
- `*.frp.turtlewiki.com` 终止 TLS 后反代到 `127.0.0.1:8081`，由 frps 按 Host 路由
- 保留 WebSocket Upgrade 头
- `/api/` 的 `client_max_body_size` 设为 `64m`，否则上传 frpc 二进制（约 15MB）会被 Nginx 拒绝
- `frps` 的 vhost 8081 不要加入安全组/放行规则；不要设置 `proxyBindAddr = "127.0.0.1"`，否则 TCP 远程端口也会只绑本机

### 允许平台重启 frps

```bash
sudo cp deploy/sudoers-frp-admin /etc/sudoers.d/frp-admin
sudo chmod 440 /etc/sudoers.d/frp-admin
sudo visudo -c
```

确认 `which systemctl` 与 sudoers 中的路径一致。然后在 `/opt/frp-admin/config/env` 中设置：

```
FRP_APPLY_ENABLED=true
FRPS_RESTART_CMD=sudo /usr/bin/systemctl restart frps
```

### frpc 二进制管理

推荐在「系统运维 → frpc 二进制」上传：选择系统（Linux / Windows）、架构（amd64 / arm64 / arm）与版本（留空使用「系统设置 → frpc 版本」），上传后平台会：

- 校验 Linux ELF / Windows PE（MZ）文件头，拒绝错误文件，单文件最大 64MB
- 保存到 `FRPC_BIN_DIR` 并按规范命名，自动计算 SHA-256
- 提供上传、列表、删除与校验值复制；Agent 下载接口返回 `X-Checksum-Sha256`，一键安装脚本会先拉取元数据并校验哈希

传统手工放置文件仍然兼容，命名规则：

```
/opt/frp-admin/data/bin/frpc-0.63.0-amd64
/opt/frp-admin/data/bin/frpc-0.63.0-arm64
/opt/frp-admin/data/bin/frpc-0.63.0-arm
/opt/frp-admin/data/bin/frpc-0.63.0-windows-amd64.exe
/opt/frp-admin/data/bin/frpc-0.63.0-windows-arm64.exe
```

例如：

```bash
tar -xzf frp_0.63.0_linux_amd64.tar.gz
sudo cp frpc /opt/frp-admin/data/bin/frpc-0.63.0-amd64
sudo chmod 755 /opt/frp-admin/data/bin/frpc-0.63.0-amd64
sudo chown frpadmin:frpadmin /opt/frp-admin/data/bin/frpc-0.63.0-amd64
```

安装 token 默认 10 分钟有效、最多使用 5 次；在客户端详情页生成命令即可。

### 系统运维

管理员菜单「系统运维」提供：

- **系统证书**：显示 `admin.turtlewiki.com` + `*.frp.turtlewiki.com` 证书状态、到期时间、剩余天数、Subject/Issuer/SAN；支持「立即续期」
  - 需要 `DOMAIN_CERT_ENABLED=true` 并已部署证书辅助脚本
  - 默认执行 `acme.sh --renew -d admin.turtlewiki.com --force`，随后执行 `acme.sh --install-cert` 复制到 `/etc/nginx/certs/turtlewiki.com.pem/.key` 并 reload Nginx
  - 如 DNS-01 续期需要华为云凭据，在仅 root 可读的 `/etc/default/frp-cert-helper` 中导出 `HUAWEICLOUD_Username`、`HUAWEICLOUD_Password`、`HUAWEICLOUD_DomainName`、`HUAWEICLOUD_Region`；或者设置 `SYSTEM_RENEW_CMD` 指向自定义续期脚本，并设置 `SYSTEM_INSTALL_CERT=0` 跳过再次安装
- **数据库备份**：SQLite 在线备份，可立即备份、下载、删除和输入 `RESTORE` 确认恢复
  - 默认每日 03:00 自动备份，目录为 `BACKUP_DIR`（留空为数据库文件同级 `backup` 子目录），保留 `BACKUP_RETENTION_DAYS` 天
  - 备份写入前会做 `PRAGMA integrity_check`，文件权限 0600
  - 恢复前同样校验备份完整性，恢复后校验运行库；恢复会覆盖当前数据库，建议先下载一份当前备份
- **磁盘空间**：展示数据库所在磁盘容量、已用/可用与百分比；超过阈值触发 `DISK_USAGE` 告警
- **本机端口**：列出平台所在服务器监听的 TCP 端口、监听地址、进程名与 PID
- **frpc 二进制**：上传、查看 SHA-256、删除各系统/架构二进制

## 端口冲突检测与手动节点部署

### 端口冲突检测

- 「系统运维 → 本机端口占用」展示本机监听的 TCP 端口（优先 `ss`，不可用时回退读取 `/proc/net/tcp*`）
- 创建/编辑本机节点（`adminAddr` 为 `127.0.0.1`、`localhost` 或 `::1`）时自动校验：
  - `bindPort`、`adminPort`、`vhostHTTPPort` 是否已被本机进程占用
  - 是否与同机其他节点的端口冲突
  - 是否被同机其他节点的端口池覆盖
- 创建/编辑端口池时校验：
  - 是否与同机其他节点的端口池重叠
  - 是否包含同机其他节点的 `bindPort` / `adminPort` / `vhostHTTPPort`
- 冲突时接口返回 `409` 并给出具体原因，例如：
  ```text
  端口冲突：端口 8081 已被本机进程占用（frps，PID 1234）；端口 8400 位于节点「本机 frps」的端口池 8000-9000 内
  ```
- 同机部署多个 frps 时，请为每个节点分配不同的 `bindPort`、`adminPort`、`vhostHTTPPort` 和不重叠的端口池

### 手动节点部署脚本

手动节点（`配置下发=手动`）在节点详情 →「配置预览与下发」点击「部署脚本」，会生成可直接执行的 root 脚本：

- 使用独立配置路径 `/etc/frp/frps-node-<id>.toml`、独立日志 `/var/log/frp/frps-node-<id>.log` 和独立服务 `frps-node-<id>.service`
- 不会覆盖 `/etc/frp/frps.toml` 或 `frps.service`，适合与已有节点共存
- 脚本会设置 `/etc/frp` 权限、校验配置、创建 systemd 服务并启动

> 如果只是单节点自动下发，不需要使用部署脚本。

### 移动端适配

平台根据 User-Agent 识别设备类型（与请求头 UA 一致），在根元素标记 `device-mobile` / `device-tablet` / `device-desktop`，并配合响应式断点适配：

- 手机端使用抽屉式导航、卡片式隧道/客户端/告警列表
- 表格精简次要列，弹窗/确认框自适应屏幕宽度，输入框 16px 避免 iOS 聚焦放大
- 表单网格、双栏布局自动折叠为单栏，适配底部安全区
- 平板和桌面端保持原有布局与响应式规则
- 调试时可在地址后追加 `?device=mobile`、`?device=tablet` 或 `?device=desktop` 强制切换首屏设备模式（刷新后恢复按 UA 判断）

设备识别逻辑在 `frontend/src/utils/device.ts`，全局移动端样式在 `frontend/src/styles/m3.css`。

### 自动化测试

```bash
cd backend
mvn test
```

集成测试覆盖登录与会话强制下线、隧道创建与带宽继承、frpc 配置生成、Agent 安装脚本、二进制上传/校验/下载、自定义域名 TXT 验证与异步证书签发、系统证书告警/续期、Agent 离线告警、SQLite 备份下载与恢复。

### 告警通知

在「系统设置 → 告警通知」中配置：

- 启用后，节点离线、隧道断开、单隧道今日流量超过阈值、Agent 离线、证书到期/签发或续期失败、磁盘空间不足、备份失败/过期会生成告警事件
- 同一目标同类告警在未处理前不会重复发送；流量超限每天每隧道一次
- 节点/隧道恢复在线、Agent 恢复上报、证书恢复或续期成功、磁盘回落到阈值以下、备份成功后自动关闭对应告警
- Webhook 支持通用 JSON、钉钉机器人、企业微信机器人；钉钉可填签名密钥
- 邮件支持 SMTP，密码/授权码使用 `APP_SECRET_KEY` 加密存储
- 保存后点「发送测试通知」即可验证渠道

告警事件、未处理数量和恢复状态在「管理 → 告警」页面查看和处理。

### Agent 自动下发

客户端详情页 →「Agent 自动下发」→ 启用 Agent，会生成只显示一次的安装命令（Linux / Windows 两种）：

```bash
# Linux（root / sudo）
curl -fsSL "https://admin.turtlewiki.com/api/install/frp-agent.sh?token=xxx" | sudo bash

# Windows（管理员 PowerShell）
powershell -NoProfile -ExecutionPolicy Bypass -Command "irm 'https://admin.turtlewiki.com/api/install/frp-agent.ps1?token=xxx' | iex"
```

脚本会：

- 下载/更新 frpc 二进制（需要平台已缓存对应系统/架构）
- 拉取初始 `frpc.toml` 并安装 frpc 服务
  - Linux：systemd 服务 `/etc/frp/frpc.toml`、`frpc.service`
  - Windows：`%ProgramData%\frp-admin\` 下的 `frpc.toml`、`frpc.exe`，计划任务开机启动
- 安装 Agent 常驻脚本（`/usr/local/bin/frp-agent.sh` / `%ProgramData%\frp-admin\frp-agent.ps1`）
- Agent 每 30 秒拉取配置，ETag 变化时 `frpc verify` → 备份 → 重启 → 失败回滚，并回报状态

说明：

- 需要 Linux + systemd + curl，或 Windows + 管理员 PowerShell + 计划任务；Linux 以 root 运行
- Windows 仅支持 `amd64` / `arm64`，脚本自动识别；`frpc.toml` 日志输出到控制台（`log.to = "console"`），兼容两个平台
- Agent Token 长期有效，只在生成时显示；重新生成会使旧 Agent 失效
- 停用 Agent 只停止自动下发，不会断开已运行的 frpc
- 启用 Agent 后，隧道启停/删除、配额停用等变更会在约 30 秒内自动应用，不再需要用户手动 reload

### 自定义域名与证书自动化

HTTP 隧道详情页 →「自定义域名」：

1. 输入域名（如 `blog.example.com`），平台生成 TXT 验证记录：
   - 主机记录：`_frp-verify.blog.example.com`
   - 记录值：`frp-admin-verify=<随机 token>`
2. 在 DNS 添加 TXT 后点「验证 TXT」；验证通过后域名会写入 `frpc.toml` 的 `customDomains`
3. 把域名 A 记录指向服务器公网 IP，并确保 80/443 可从公网访问
4. 点「申请证书」，平台通过辅助脚本调用 `acme.sh`（HTTP-01 webroot）签发证书、生成 Nginx HTTPS 配置并 reload
5. `acme.sh` 的 cron 负责到期前自动续期；平台每 6 小时刷新一次证书到期时间

首次启用需部署辅助脚本并放行 sudo：

```bash
sudo install -m 755 deploy/frp-cert-helper.sh /usr/local/bin/frp-cert-helper
sudo install -m 644 deploy/frp-cert-helper.env.example /etc/default/frp-cert-helper
# 按实际路径编辑 /etc/default/frp-cert-helper（宝塔默认为 /www/server/panel/vhost/nginx）
sudo cp deploy/sudoers-frp-admin /etc/sudoers.d/frp-admin
sudo chmod 440 /etc/sudoers.d/frp-admin
sudo visudo -c
```

然后在 `/opt/frp-admin/config/env` 设置 `DOMAIN_CERT_ENABLED=true` 并重启 `frp-admin`。

注意：

- 辅助脚本要求 root（sudoers 仅放行 `/usr/local/bin/frp-cert-helper`），并调用 `/root/.acme.sh/acme.sh`；需先按上方「域名与证书」初始化 acme.sh
- 脚本生成 `frp-domain-<域名>.conf` 到 `NGINX_VHOST_DIR`（宝塔 Nginx 默认 include `*.conf`），证书写入 `NGINX_CERT_DIR`
- 证书签发依赖 HTTP-01：域名 A 记录必须指向本服务器且 80 端口公网可达；acme.sh 需已有注册账号
- 平台只把已验证的自定义域名写入 frpc 配置；删除域名或隧道会清理对应 Nginx 配置与证书
- TXT 查询默认使用阿里云 DoH；如需更换可设置 `DOMAIN_DNS_RESOLVER_URL`

### 多节点

平台支持添加多个 frps 节点，客户端与隧道绑定节点后，端口池、隧道状态、流量采样与告警按节点隔离。

- 节点的「配置下发」开关：
  - **自动**：全平台只允许一个节点开启；平台把 `frps.toml` 写入本机 `FRPS_CONFIG`、执行 `frps verify`、备份并重启本机 frps
  - **手动**：平台只生成/预览 `frps.toml`，由管理员复制到该节点部署；`/api/nodes/{id}/apply` 会被拒绝，避免误写本机配置
- 新建节点默认「手动」；已有单节点升级后默认保持「自动」
- HTTP 隧道：每个节点使用自己的 `subdomainHost`；对应域名的 DNS 与 Nginx 泛域名入口需指向该节点
- 自定义域名证书：平台在本机 Nginx 生成配置并反代到节点 vhost：
  - 自动节点：`127.0.0.1:<vhostHttpPort>`
  - 手动节点：`<serverAddr>:<vhostHttpPort>`（需保证平台服务器能访问该地址）
- 节点状态、frps admin API、流量采样均直接使用各节点的 `adminAddr:adminPort`

### 流量配额

在「用户管理 → 编辑用户」中可设置「月流量配额（MB）」，`0` 表示不限：

- 用量按该用户所有隧道当月 `traffic_daily` 的上下行之和计算
- 达到配额后，平台自动停用该用户所有启用中的隧道，并生成 `QUOTA_EXCEEDED` 告警
- 超限期间禁止手动启用隧道、禁止创建新隧道
- 管理员提高配额，或进入下个月后，隧道自动恢复启用
- 手动模式下停用只影响后续生成的配置，客户端重新拉取配置后才会真正断开

### 默认带宽与登录会话

- 「用户管理」中的「默认带宽限制」会作为该用户所有未单独设置带宽的隧道的默认值；隧道自身的带宽限制优先
- 禁用用户、重置密码、删除用户会立即注销该用户所有已登录会话（Token 失效）
- 用户自行修改密码（个人中心）后应重新登录；如发现旧会话仍可用请反馈

### frps 0.63.0

平台是 `frps.toml` 的唯一来源。首次添加节点后：

1. 在平台创建节点，保存生成的 token 与 dashboard 密码
2. 配置端口池（如 `10000-19999`；敏感端口会自动从 `allowPorts` 剔除）
3. 打开「配置预览与下发」→ 刷新 → 应用配置

如果服务器上已有 `/etc/frp/frps.toml`，平台首次应用前会备份到 `FRPS_BACKUP_DIR`。

### 备份

平台默认每日 03:00 自动备份到 `BACKUP_DIR`（留空为数据库文件同级 `backup` 目录），保留 `BACKUP_RETENTION_DAYS` 天；也可在管理员「系统运维」页面手动备份、下载、删除或恢复。恢复会覆盖当前数据库，恢复后请刷新页面。

如需手工命令行备份：

```bash
sqlite3 /opt/frp-admin/data/frp-admin.db \
  ".backup '/opt/frp-admin/backup/db-$(date +%F).db'"
```

建议保留 14 天。

## 安全清单

- [ ] 登录后立即修改默认管理员密码
- [ ] 生产环境覆盖 `APP_SECRET_KEY`
- [ ] frps dashboard / admin API 只监听 `127.0.0.1`
- [ ] frps vhost 8081 不在安全组放行；不要用 `proxyBindAddr` 限制，否则 TCP 远程端口也会只绑本机
- [ ] UFW/安全组放行 `10000-19999`，否则 TCP 隧道外网不可达
- [ ] 敏感端口策略保持默认或按需收紧
- [ ] `/usr/local/bin/frp-cert-helper` 仅 root 可写，sudoers 仅放行该脚本
- [ ] `/etc/default/frp-cert-helper` 含 DNS API 凭据时权限 600
- [ ] 备份目录属主 `frpadmin`，备份文件权限 600；定期验证恢复流程
- [ ] Nginx 开启 HSTS、限制 TLS 版本
- [ ] 定期检查审计日志
- [ ] 数据库与备份文件权限 600

## 已知限制

- 未启用 Agent 时，禁用/删除隧道不会立即断开用户已运行的 frpc，需要重新下载配置并 reload；启用 Agent 后约 30 秒内自动应用
- frp token 全局共享，拿到配置的人可绕过平台自行加代理；P2 通过 server plugin 实现每用户 token
- 平台只支持一个节点开启自动配置下发（写入本机配置并重启本机 frps）；其他节点为手动配置模式，平台不负责写入/重启远端 frps
- 应用 frps 配置会重启对应节点 frps，该节点隧道短暂断开并自动重连
- 自定义域名仅支持 HTTP 隧道；证书签发依赖 HTTP-01（A 记录指向本服务器、80 端口公网可达）
- 系统证书续期依赖 `/root/.acme.sh` 已保存的 DNS-01 配置或自定义 `SYSTEM_RENEW_CMD`；续期失败会触发告警但不会自动回滚 Nginx 证书文件
- 数据库恢复为在线覆盖，恢复后以备份中的用户、密码和配置为准，当前页面需要刷新
