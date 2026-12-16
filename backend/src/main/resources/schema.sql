-- frp-admin schema (SQLite)
-- 时间统一存 epoch 毫秒，布尔存 0/1

CREATE TABLE IF NOT EXISTS sys_user (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  username        TEXT    NOT NULL UNIQUE,
  password_hash   TEXT    NOT NULL,
  display_name    TEXT,
  role            TEXT    NOT NULL DEFAULT 'USER',
  status          TEXT    NOT NULL DEFAULT 'ACTIVE',
  max_tunnels     INTEGER NOT NULL DEFAULT 20,
  max_ports       INTEGER NOT NULL DEFAULT 20,
  bandwidth_limit TEXT,
  monthly_traffic_mb INTEGER NOT NULL DEFAULT 0,
  last_login_at   INTEGER,
  created_at      INTEGER NOT NULL,
  updated_at      INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS frps_node (
  id                    INTEGER PRIMARY KEY AUTOINCREMENT,
  name                  TEXT    NOT NULL,
  server_addr           TEXT    NOT NULL,
  bind_port             INTEGER NOT NULL DEFAULT 7000,
  admin_addr            TEXT    NOT NULL DEFAULT '127.0.0.1',
  admin_port            INTEGER NOT NULL DEFAULT 7500,
  admin_user            TEXT,
  admin_password_cipher TEXT,
  token_cipher          TEXT    NOT NULL,
  vhost_http_port       INTEGER NOT NULL DEFAULT 8081,
  subdomain_host        TEXT    NOT NULL,
  apply_enabled         INTEGER NOT NULL DEFAULT 1,
  status                TEXT    NOT NULL DEFAULT 'UNKNOWN',
  version               TEXT,
  last_checked_at       INTEGER,
  created_at            INTEGER NOT NULL,
  updated_at            INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS port_pool (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  node_id    INTEGER NOT NULL REFERENCES frps_node(id) ON DELETE CASCADE,
  start_port INTEGER NOT NULL,
  end_port   INTEGER NOT NULL,
  enabled    INTEGER NOT NULL DEFAULT 1,
  remark     TEXT,
  created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS frp_client (
  id             INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id        INTEGER NOT NULL REFERENCES sys_user(id),
  node_id        INTEGER REFERENCES frps_node(id),
  name           TEXT    NOT NULL,
  agent_key_hash TEXT,
  agent_message  TEXT,
  agent_applied_at INTEGER,
  last_seen_at   INTEGER,
  last_seen_ip   TEXT,
  version        TEXT,
  status         TEXT    NOT NULL DEFAULT 'UNKNOWN',
  created_at     INTEGER NOT NULL,
  updated_at     INTEGER NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_client_user_name ON frp_client(user_id, name);
CREATE INDEX        IF NOT EXISTS idx_client_user      ON frp_client(user_id);
CREATE UNIQUE INDEX IF NOT EXISTS uk_client_agent_key  ON frp_client(agent_key_hash) WHERE agent_key_hash IS NOT NULL;

CREATE TABLE IF NOT EXISTS tunnel (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id         INTEGER NOT NULL REFERENCES sys_user(id),
  node_id         INTEGER NOT NULL REFERENCES frps_node(id),
  client_id       INTEGER REFERENCES frp_client(id),
  name            TEXT    NOT NULL,
  proxy_name      TEXT    NOT NULL,
  type            TEXT    NOT NULL,
  local_ip        TEXT    NOT NULL DEFAULT '127.0.0.1',
  local_port      INTEGER NOT NULL,
  remote_port     INTEGER,
  subdomain       TEXT,
  custom_domains  TEXT,
  encryption      INTEGER NOT NULL DEFAULT 0,
  compression     INTEGER NOT NULL DEFAULT 0,
  bandwidth_limit TEXT,
  auto_disabled   INTEGER NOT NULL DEFAULT 0,
  disabled_reason TEXT,
  auto_disabled_at INTEGER,
  status          TEXT    NOT NULL DEFAULT 'ENABLED',
  runtime_status  TEXT    NOT NULL DEFAULT 'UNKNOWN',
  last_online_at  INTEGER,
  remark          TEXT,
  created_at      INTEGER NOT NULL,
  updated_at      INTEGER NOT NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_tunnel_proxy_name  ON tunnel(node_id, proxy_name);
CREATE UNIQUE INDEX IF NOT EXISTS uk_tunnel_remote_port ON tunnel(node_id, remote_port) WHERE remote_port IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uk_tunnel_subdomain   ON tunnel(node_id, subdomain)   WHERE subdomain IS NOT NULL;
CREATE INDEX        IF NOT EXISTS idx_tunnel_user       ON tunnel(user_id);
CREATE INDEX        IF NOT EXISTS idx_tunnel_client     ON tunnel(client_id);

CREATE TABLE IF NOT EXISTS custom_domain (
  id              INTEGER PRIMARY KEY AUTOINCREMENT,
  tunnel_id       INTEGER NOT NULL REFERENCES tunnel(id) ON DELETE CASCADE,
  user_id         INTEGER NOT NULL REFERENCES sys_user(id),
  domain          TEXT    NOT NULL UNIQUE,
  verify_token    TEXT    NOT NULL,
  verified        INTEGER NOT NULL DEFAULT 0,
  verified_at     INTEGER,
  cert_status     TEXT    NOT NULL DEFAULT 'NONE',
  cert_expires_at INTEGER,
  cert_error      TEXT,
  created_at      INTEGER NOT NULL,
  updated_at      INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_custom_domain_tunnel ON custom_domain(tunnel_id);
CREATE INDEX IF NOT EXISTS idx_custom_domain_user   ON custom_domain(user_id);

CREATE TABLE IF NOT EXISTS traffic_sample (
  id             INTEGER PRIMARY KEY AUTOINCREMENT,
  tunnel_id      INTEGER NOT NULL REFERENCES tunnel(id) ON DELETE CASCADE,
  sampled_at     INTEGER NOT NULL,
  in_bytes       INTEGER NOT NULL DEFAULT 0,
  out_bytes      INTEGER NOT NULL DEFAULT 0,
  conn_count     INTEGER NOT NULL DEFAULT 0,
  cumulative_in  INTEGER NOT NULL DEFAULT 0,
  cumulative_out INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_traffic_sample ON traffic_sample(tunnel_id, sampled_at);

CREATE TABLE IF NOT EXISTS traffic_daily (
  tunnel_id INTEGER NOT NULL REFERENCES tunnel(id) ON DELETE CASCADE,
  day       TEXT    NOT NULL,
  in_bytes  INTEGER NOT NULL DEFAULT 0,
  out_bytes INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (tunnel_id, day)
);

CREATE TABLE IF NOT EXISTS audit_log (
  id          INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id     INTEGER,
  username    TEXT,
  action      TEXT    NOT NULL,
  target_type TEXT,
  target_id   INTEGER,
  detail      TEXT,
  ip          TEXT,
  user_agent  TEXT,
  created_at  INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_audit_time ON audit_log(created_at);
CREATE INDEX IF NOT EXISTS idx_audit_user ON audit_log(user_id, created_at);

CREATE TABLE IF NOT EXISTS sys_config (
  key        TEXT PRIMARY KEY,
  value      TEXT,
  updated_at INTEGER
);

CREATE TABLE IF NOT EXISTS frps_config_history (
  id         INTEGER PRIMARY KEY AUTOINCREMENT,
  node_id    INTEGER NOT NULL REFERENCES frps_node(id) ON DELETE CASCADE,
  content    TEXT    NOT NULL,
  reason     TEXT,
  created_by INTEGER,
  created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_frps_config_history ON frps_config_history(node_id, created_at);

CREATE TABLE IF NOT EXISTS alert_event (
  id            INTEGER PRIMARY KEY AUTOINCREMENT,
  type          TEXT    NOT NULL,
  level         TEXT    NOT NULL,
  target_type   TEXT,
  target_id     INTEGER,
  title         TEXT    NOT NULL,
  message       TEXT,
  status        TEXT    NOT NULL DEFAULT 'OPEN',
  dedup_key     TEXT,
  notify_status TEXT,
  notified_at   INTEGER,
  created_at    INTEGER NOT NULL,
  closed_at     INTEGER
);
CREATE INDEX IF NOT EXISTS idx_alert_status ON alert_event(status, created_at);
CREATE INDEX IF NOT EXISTS idx_alert_dedup  ON alert_event(dedup_key, status);
