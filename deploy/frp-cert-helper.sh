#!/usr/bin/env bash
# frp-admin 自定义域名证书辅助脚本（需要 root）
#
# 安装：
#   sudo install -m 755 deploy/frp-cert-helper.sh /usr/local/bin/frp-cert-helper
# 可选：复制 deploy/frp-cert-helper.env.example 到 /etc/default/frp-cert-helper 并按环境修改
# sudoers 需放行：frpadmin ALL=(root) NOPASSWD: /usr/local/bin/frp-cert-helper
#
# 子命令：
#   issue  <domain> [upstream] 用 HTTP-01 (webroot) 向 acme.sh 申请证书并写入 Nginx HTTPS 配置
#   remove <domain>            删除 Nginx 配置、证书文件与 acme.sh 记录
#   status <domain>            输出 CERT_EXISTS / CERT_EXPIRES_AT / CONF_EXISTS
#   system-status              输出系统证书（admin + 泛域名）是否存在/到期时间/SAN
#   system-renew               执行系统证书续期并安装到 SYSTEM_CERT_FILE

set -euo pipefail

[ -f /etc/default/frp-cert-helper ] && . /etc/default/frp-cert-helper

ACME_SH="${ACME_SH:-/root/.acme.sh/acme.sh}"
NGINX_VHOST_DIR="${NGINX_VHOST_DIR:-/www/server/panel/vhost/nginx}"
NGINX_CERT_DIR="${NGINX_CERT_DIR:-/etc/nginx/certs/custom}"
ACME_WEBROOT="${ACME_WEBROOT:-/var/www/frp-admin-acme}"
NGINX_BIN="${NGINX_BIN:-}"
if [ -z "$NGINX_BIN" ]; then
  NGINX_BIN="$(command -v nginx || true)"
fi
if [ -z "$NGINX_BIN" ] && [ -x /www/server/nginx/sbin/nginx ]; then
  NGINX_BIN="/www/server/nginx/sbin/nginx"
fi
NGINX_BIN="${NGINX_BIN:-nginx}"
NGINX_TEST_CMD="${NGINX_TEST_CMD:-$NGINX_BIN -t}"
NGINX_RELOAD_CMD="${NGINX_RELOAD_CMD:-$NGINX_BIN -s reload}"
FRPS_VHOST="${FRPS_VHOST:-127.0.0.1:8081}"
PROXY_UPSTREAM="$FRPS_VHOST"
CONF_PREFIX="${CONF_PREFIX:-frp-domain-}"
SYSTEM_CERT_NAME="${SYSTEM_CERT_NAME:-admin.turtlewiki.com}"
SYSTEM_CERT_FILE="${SYSTEM_CERT_FILE:-/etc/nginx/certs/turtlewiki.com.pem}"
SYSTEM_CERT_KEY_FILE="${SYSTEM_CERT_KEY_FILE:-/etc/nginx/certs/turtlewiki.com.key}"
SYSTEM_RENEW_CMD="${SYSTEM_RENEW_CMD:-$ACME_SH --renew -d $SYSTEM_CERT_NAME --force}"
SYSTEM_INSTALL_CERT="${SYSTEM_INSTALL_CERT:-1}"

die() { echo "ERROR: $*" >&2; exit 1; }
log() { echo "==> $*"; }

[ "$(id -u)" -eq 0 ] || die "请以 root 运行"

ACTION="${1:-}"
DOMAIN="${2:-}"
UPSTREAM_ARG="${3:-}"
case "$ACTION" in
  issue|remove|status)
    DOMAIN="$(printf '%s' "$DOMAIN" | tr '[:upper:]' '[:lower:]')"
    [ -n "$DOMAIN" ] && [ "${#DOMAIN}" -le 253 ] || die "域名不合法"
    [[ "$DOMAIN" =~ ^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$ ]] || die "域名不合法"
    [[ "$DOMAIN" == *".."* ]] && die "域名不合法"
    CONF="$NGINX_VHOST_DIR/${CONF_PREFIX}${DOMAIN}.conf"
    CERT="$NGINX_CERT_DIR/${DOMAIN}.pem"
    KEY="$NGINX_CERT_DIR/${DOMAIN}.key"
    ;;
  system-status|system-renew) ;;
  *) die "用法: $0 {issue|remove|status|system-status|system-renew} <domain>" ;;
esac

write_http_conf() {
  cat > "$CONF" <<EOF
# managed by frp-admin; do not edit
server {
    listen 80;
    server_name $DOMAIN;

    location ^~ /.well-known/acme-challenge/ {
        root $ACME_WEBROOT;
    }

    location / {
        return 301 https://\$host\$request_uri;
    }
}
EOF
}

write_full_conf() {
  cat > "$CONF" <<EOF
# managed by frp-admin; do not edit
server {
    listen 80;
    server_name $DOMAIN;

    location ^~ /.well-known/acme-challenge/ {
        root $ACME_WEBROOT;
    }

    location / {
        return 301 https://\$host\$request_uri;
    }
}

server {
    listen 443 ssl http2;
    server_name $DOMAIN;

    ssl_certificate     $CERT;
    ssl_certificate_key $KEY;
    ssl_protocols       TLSv1.2 TLSv1.3;

    location ^~ /.well-known/acme-challenge/ {
        root $ACME_WEBROOT;
    }

    location / {
        proxy_pass http://$PROXY_UPSTREAM;
        proxy_set_header Host \$host;
        proxy_set_header X-Real-IP \$remote_addr;
        proxy_set_header X-Forwarded-For \$proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto \$scheme;
        proxy_http_version 1.1;
        proxy_set_header Upgrade \$http_upgrade;
        proxy_set_header Connection \$http_connection;
        proxy_read_timeout 3600s;
    }
}
EOF
}

nginx_test() {
  log "校验 Nginx 配置"
  bash -c "$NGINX_TEST_CMD"
}

nginx_reload() {
  log "重载 Nginx"
  bash -c "$NGINX_RELOAD_CMD"
}

print_status() {
  if [ -f "$CERT" ]; then
    echo "CERT_EXISTS=1"
    local end_date end_epoch
    end_date="$(openssl x509 -in "$CERT" -noout -enddate 2>/dev/null | cut -d= -f2- || true)"
    if [ -n "$end_date" ]; then
      end_epoch="$(date -d "$end_date" +%s 2>/dev/null || true)"
      [ -n "$end_epoch" ] && echo "CERT_EXPIRES_AT=$((end_epoch * 1000))"
    fi
  else
    echo "CERT_EXISTS=0"
  fi
  if [ -f "$CONF" ]; then
    echo "CONF_EXISTS=1"
  else
    echo "CONF_EXISTS=0"
  fi
}

restore_or_remove_conf() {
  local backup="$1"
  local had_conf="$2"
  if [ "$had_conf" -eq 1 ] && [ -f "$backup" ]; then
    cp -p "$backup" "$CONF"
  else
    rm -f "$CONF"
  fi
  nginx_test >/dev/null 2>&1 && nginx_reload >/dev/null 2>&1 || true
  rm -f "$backup"
}

cmd_issue() {
  PROXY_UPSTREAM="${UPSTREAM_ARG:-$FRPS_VHOST}"
  [[ "$PROXY_UPSTREAM" =~ ^[A-Za-z0-9._-]+:[0-9]{1,5}$ ]] || die "反代地址不合法: $PROXY_UPSTREAM"
  mkdir -p "$ACME_WEBROOT" "$NGINX_CERT_DIR" "$NGINX_VHOST_DIR"
  chmod 755 "$ACME_WEBROOT"
  [ -x "$ACME_SH" ] || die "acme.sh 不存在或不可执行: $ACME_SH"

  local had_conf=0
  local backup="${CONF}.bak.$$"
  if [ -f "$CONF" ]; then
    cp -p "$CONF" "$backup"
    had_conf=1
  fi

  if [ -f "$CERT" ] && [ -f "$KEY" ] && [ -f "$CONF" ] && grep -q "ssl_certificate" "$CONF"; then
    log "证书已存在，跳过 HTTP 临时配置"
  else
    write_http_conf
    if ! nginx_test; then
      restore_or_remove_conf "$backup" "$had_conf"
      die "Nginx 配置校验失败（HTTP 临时配置）"
    fi
    if ! nginx_reload; then
      restore_or_remove_conf "$backup" "$had_conf"
      die "Nginx 重载失败（HTTP 临时配置）"
    fi
  fi

  log "申请证书: $DOMAIN"
  set +e
  "$ACME_SH" --issue -d "$DOMAIN" --webroot "$ACME_WEBROOT"
  local rc=$?
  set -e
  if [ "$rc" -ne 0 ] && [ "$rc" -ne 2 ]; then
    restore_or_remove_conf "$backup" "$had_conf"
    die "acme.sh 申请证书失败（exit $rc）"
  fi

  log "安装证书到 $NGINX_CERT_DIR"
  if ! "$ACME_SH" --install-cert -d "$DOMAIN" \
    --key-file "$KEY" \
    --fullchain-file "$CERT" \
    --reloadcmd "$NGINX_RELOAD_CMD"; then
    restore_or_remove_conf "$backup" "$had_conf"
    die "acme.sh 安装证书失败"
  fi

  if [ ! -f "$CERT" ] || [ ! -f "$KEY" ]; then
    restore_or_remove_conf "$backup" "$had_conf"
    die "证书文件未生成"
  fi
  chmod 600 "$KEY" 2>/dev/null || true
  chmod 644 "$CERT" 2>/dev/null || true

  write_full_conf
  if ! nginx_test; then
    restore_or_remove_conf "$backup" "$had_conf"
    die "Nginx 配置校验失败（HTTPS 配置）"
  fi
  if ! nginx_reload; then
    restore_or_remove_conf "$backup" "$had_conf"
    die "Nginx 重载失败（HTTPS 配置）"
  fi
  rm -f "$backup"
  log "证书签发完成: $DOMAIN"
  print_status
}

cmd_remove() {
  local had_conf=0
  local backup="${CONF}.bak.$$"
  if [ -f "$CONF" ]; then
    cp -p "$CONF" "$backup"
    had_conf=1
  fi
  rm -f "$CONF"
  if [ "$had_conf" -eq 1 ]; then
    if ! nginx_test; then
      cp -p "$backup" "$CONF"
      rm -f "$backup"
      die "Nginx 配置校验失败，已恢复"
    fi
    if ! nginx_reload; then
      cp -p "$backup" "$CONF"
      rm -f "$backup"
      nginx_reload >/dev/null 2>&1 || true
      die "Nginx 重载失败，已恢复"
    fi
  fi
  rm -f "$backup"
  if [ -x "$ACME_SH" ]; then
    "$ACME_SH" --remove -d "$DOMAIN" >/dev/null 2>&1 || true
  fi
  rm -f "$CERT" "$KEY"
  log "已移除自定义域名配置: $DOMAIN"
  print_status
}

print_system_status() {
  echo "SYSTEM_CERT_FILE=$SYSTEM_CERT_FILE"
  if [ -f "$SYSTEM_CERT_FILE" ]; then
    echo "SYSTEM_CERT_EXISTS=1"
    local end_date end_epoch subject issuer domains
    end_date="$(openssl x509 -in "$SYSTEM_CERT_FILE" -noout -enddate 2>/dev/null | cut -d= -f2- || true)"
    if [ -n "$end_date" ]; then
      end_epoch="$(date -d "$end_date" +%s 2>/dev/null || true)"
      [ -n "$end_epoch" ] && echo "SYSTEM_CERT_EXPIRES_AT=$((end_epoch * 1000))"
    fi
    subject="$(openssl x509 -in "$SYSTEM_CERT_FILE" -noout -subject -nameopt RFC2253 2>/dev/null | sed 's/^subject=//' || true)"
    issuer="$(openssl x509 -in "$SYSTEM_CERT_FILE" -noout -issuer -nameopt RFC2253 2>/dev/null | sed 's/^issuer=//' || true)"
    domains="$(openssl x509 -in "$SYSTEM_CERT_FILE" -noout -ext subjectAltName 2>/dev/null | tail -n +2 | tr ',' '\n' | sed 's/^[[:space:]]*//; s/^DNS://' | paste -sd, - || true)"
    [ -n "$subject" ] && echo "SYSTEM_CERT_SUBJECT=$subject"
    [ -n "$issuer" ] && echo "SYSTEM_CERT_ISSUER=$issuer"
    [ -n "$domains" ] && echo "SYSTEM_CERT_DOMAINS=$domains"
  else
    echo "SYSTEM_CERT_EXISTS=0"
  fi
}

cmd_system_renew() {
  [ -n "$SYSTEM_CERT_NAME" ] || die "未配置 SYSTEM_CERT_NAME"
  [ -n "$SYSTEM_CERT_FILE" ] || die "未配置 SYSTEM_CERT_FILE"
  log "续期系统证书: $SYSTEM_CERT_NAME"
  if ! bash -c "$SYSTEM_RENEW_CMD"; then
    die "系统证书续期命令失败: $SYSTEM_RENEW_CMD"
  fi
  if [ "$SYSTEM_INSTALL_CERT" = "1" ]; then
    [ -x "$ACME_SH" ] || die "acme.sh 不存在或不可执行: $ACME_SH"
    if ! "$ACME_SH" --install-cert -d "$SYSTEM_CERT_NAME" \
      --key-file "$SYSTEM_CERT_KEY_FILE" \
      --fullchain-file "$SYSTEM_CERT_FILE" \
      --reloadcmd "$NGINX_RELOAD_CMD"; then
      die "acme.sh 安装系统证书失败"
    fi
  fi
  if [ ! -f "$SYSTEM_CERT_FILE" ]; then
    die "系统证书文件不存在: $SYSTEM_CERT_FILE"
  fi
  log "系统证书续期完成"
  print_system_status
}

case "$ACTION" in
  issue) cmd_issue ;;
  remove) cmd_remove ;;
  status) print_status ;;
  system-status) print_system_status ;;
  system-renew) cmd_system_renew ;;
esac
