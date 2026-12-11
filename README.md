# frp-admin

自托管 FRP 管理平台：Spring Boot 3 + Vue 3 + SQLite，界面参考 Material 3。

管理端包含：登录与 RBAC、用户管理、frps 节点接入、端口池、`frps.toml` 预览 / 校验 / 应用 / 回滚、审计日志、仪表盘。

> 详细设计见 [docs/design.md](docs/design.md)。

## 当前进度

- **M1 已完成**：工程骨架、登录、用户管理、节点管理、端口池、frps 配置应用与回滚、审计日志、仪表盘
- **M2 待开发**：客户端、隧道 CRUD、端口/子域名分配、frpc 配置生成、一键安装
- **后续**：Agent、告警、证书自动续期、配额、server plugin 动态鉴权

## 目录结构

```
backend/          Spring Boot 3.4 + MyBatis-Plus + SQLite + Sa-Token
frontend/         Vue 3 + TypeScript + Vite + Element Plus（Material 3 主题）
deploy/           Nginx / systemd / sudoers / 环境变量示例
docs/design.md    详细设计
```

## 本地开发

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

```bash
cd backend && mvn -DskipTests package
cd frontend && npm run build
```

> 2C2G 服务器不要在机器上构建，本地或 CI 构建后上传。

## 环境变量

| 变量 | 默认值 | 说明 |
|---|---|---|
| `APP_DB_PATH` | `./data/frp-admin.db` | SQLite 文件路径 |
| `APP_SECRET_KEY` | 开发用固定值 | **生产必须覆盖**，Base64 编码的 32 字节 |
| `APP_ADMIN_PASSWORD` | `admin123` | 首次启动创建 admin 的密码 |
| `FRP_APPLY_ENABLED` | `false` | 是否允许平台校验、写入并重启 frps |
| `FRPS_BIN` | `/usr/local/bin/frps` | frps 二进制路径，用于 `frps verify` |
| `FRPS_CONFIG` | `/etc/frp/frps.toml` | frps 配置文件路径 |
| `FRPS_BACKUP_DIR` | `/var/lib/frp-admin/backup` | 配置备份目录 |
| `FRPS_RESTART_CMD` | `sudo systemctl restart frps` | 重启命令 |

生成密钥：

```bash
openssl rand -base64 32
```

## 生产部署（turtlewiki.com）

### 域名与证书

- 平台：`admin.turtlewiki.com`
- 隧道：`*.frp.turtlewiki.com`（frps `subDomainHost = "frp.turtlewiki.com"`）
- 证书：一张 SAN 证书，包含 `admin.turtlewiki.com` 和 `*.frp.turtlewiki.com`
- 华为云 DNS 使用 `acme.sh` 的 `dns_huaweicloud` 插件（DNS-01）。设置华为云 DNS API 凭据（变量名以 acme.sh 文档为准）后：

```bash
acme.sh --issue --dns dns_huaweicloud \
  -d admin.turtlewiki.com -d '*.frp.turtlewiki.com'
```

### 目录与权限

```bash
sudo useradd -r -s /usr/sbin/nologin frp || true
sudo useradd -r -m -s /usr/sbin/nologin frpadmin || true

sudo mkdir -p /opt/frp-admin/{data,backup,logs} /etc/frp /var/lib/frp-admin/backup /var/log/frp
sudo chown -R frpadmin:frpadmin /opt/frp-admin
sudo chown -R frpadmin:frp /etc/frp
sudo chmod 750 /etc/frp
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

要点：

- `admin.turtlewiki.com` 反代到 `127.0.0.1:8080`
- `*.frp.turtlewiki.com` 终止 TLS 后反代到 `127.0.0.1:8081`，由 frps 按 Host 路由
- 保留 WebSocket Upgrade 头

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

### frps 0.63.0

平台是 `frps.toml` 的唯一来源。首次添加节点后：

1. 在平台创建节点，保存生成的 token 与 dashboard 密码
2. 配置端口池（如 `10000-19999`；敏感端口会自动从 `allowPorts` 剔除）
3. 打开「配置预览与下发」→ 刷新 → 应用配置

如果服务器上已有 `/etc/frp/frps.toml`，平台首次应用前会备份到 `FRPS_BACKUP_DIR`。

### 备份

```bash
sqlite3 /opt/frp-admin/data/frp-admin.db \
  ".backup '/opt/frp-admin/backup/db-$(date +%F).db'"
```

建议保留 7 天。

## 安全清单

- [ ] 登录后立即修改默认管理员密码
- [ ] 生产环境覆盖 `APP_SECRET_KEY`
- [ ] frps dashboard / admin API 只监听 `127.0.0.1`
- [ ] 敏感端口策略保持默认或按需收紧
- [ ] Nginx 开启 HSTS、限制 TLS 版本
- [ ] 定期检查审计日志
- [ ] 数据库与备份文件权限 600

## 已知限制

- 手动模式下禁用/删除隧道不会立即断开用户已运行的 frpc，需要用户重新下载配置并 reload（M2 会提供安装/重载流程，Agent 后续解决）
- frp token 全局共享，拿到配置的人可绕过平台自行加代理；P2 通过 server plugin 实现每用户 token
- 单节点：应用 frps 配置会重启 frps，所有隧道短暂断开并自动重连
