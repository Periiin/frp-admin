package com.turtlewiki.frpadmin.client;

import com.turtlewiki.frpadmin.common.PublicUrlService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/install")
@RequiredArgsConstructor
public class AgentInstallController {

    private final AgentTokenService tokenService;
    private final PublicUrlService publicUrlService;

    @GetMapping(value = "/frp-agent.sh", produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> installScript(@RequestParam String token,
                                                HttpServletRequest request) {
        tokenService.resolve(token);
        String baseUrl = publicUrlService.baseUrl(request).replace("\"", "");
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"install-frp-agent.sh\"")
                .body(buildScript(baseUrl, token));
    }

    private String buildScript(String baseUrl, String token) {
        return """
                #!/usr/bin/env bash
                set -euo pipefail

                TOKEN="%s"
                BASE="%s"

                if [ "$(id -u)" -ne 0 ]; then
                  echo "请使用 sudo 运行" >&2
                  exit 1
                fi
                command -v curl >/dev/null 2>&1 || { echo "需要 curl" >&2; exit 1; }
                command -v systemctl >/dev/null 2>&1 || { echo "需要 systemd" >&2; exit 1; }

                ARCH="$(uname -m)"
                case "$ARCH" in
                  x86_64|amd64) ARCH=amd64 ;;
                  aarch64|arm64) ARCH=arm64 ;;
                  armv7l|armv7) ARCH=arm ;;
                  *) echo "不支持的架构: $ARCH" >&2; exit 1 ;;
                esac

                TMP="$(mktemp -d)"
                trap 'rm -rf "$TMP"' EXIT

                echo "==> 下载 frpc"
                if ! curl -fsSL -H "Authorization: Bearer $TOKEN" \
                  "$BASE/api/agent/frpc-bin?arch=$ARCH" -o "$TMP/frpc"; then
                  echo "下载 frpc 失败，请确认平台已缓存对应架构的 frpc 二进制" >&2
                  exit 1
                fi

                echo "==> 拉取初始配置"
                if ! curl -fsSL -D "$TMP/headers" -H "Authorization: Bearer $TOKEN" \
                  "$BASE/api/agent/config" -o "$TMP/frpc.toml"; then
                  echo "拉取配置失败，请确认 Agent Token 有效" >&2
                  exit 1
                fi

                install -m 0755 "$TMP/frpc" /usr/local/bin/frpc
                install -d -m 0755 /etc/frp
                install -m 0640 "$TMP/frpc.toml" /etc/frp/frpc.toml

                id -u frp >/dev/null 2>&1 || useradd -r -s /usr/sbin/nologin frp
                install -d -o frp -g frp -m 0755 /var/log/frp
                chown root:frp /etc/frp/frpc.toml

                echo "$TOKEN" > /etc/frp/agent.token
                chmod 600 /etc/frp/agent.token
                echo "$BASE" > /etc/frp/agent.base
                chmod 600 /etc/frp/agent.base

                ETAG="$(grep -i '^etag:' "$TMP/headers" | tr -d '\\r"' | awk '{print $2}')"
                mkdir -p /var/lib/frp-agent
                echo "$ETAG" > /var/lib/frp-agent/config.etag

                cat > /etc/systemd/system/frpc.service <<'UNIT'
                [Unit]
                Description=frp client
                After=network.target

                [Service]
                Type=simple
                User=frp
                Group=frp
                ExecStart=/usr/local/bin/frpc -c /etc/frp/frpc.toml
                Restart=always
                RestartSec=5
                LimitNOFILE=65535

                [Install]
                WantedBy=multi-user.target
                UNIT

                cat > /usr/local/bin/frp-agent.sh <<'AGENT'
                #!/usr/bin/env bash
                set -uo pipefail

                BASE="$(cat /etc/frp/agent.base 2>/dev/null || true)"
                TOKEN_FILE=/etc/frp/agent.token
                CONFIG=/etc/frp/frpc.toml
                ETAG_FILE=/var/lib/frp-agent/config.etag
                mkdir -p /var/lib/frp-agent

                report() {
                  TOKEN="$(cat "$TOKEN_FILE" 2>/dev/null || true)"
                  [ -z "$TOKEN" ] && return 0
                  curl -s -X POST \
                    --data-urlencode "status=$1" \
                    --data-urlencode "message=$2" \
                    --data-urlencode "version=$3" \
                    -H "Authorization: Bearer $TOKEN" \
                    "$BASE/api/agent/report" >/dev/null 2>&1 || true
                }

                while true; do
                  TOKEN="$(cat "$TOKEN_FILE" 2>/dev/null || true)"
                  if [ -z "$TOKEN" ] || [ -z "$BASE" ]; then
                    sleep 30
                    continue
                  fi

                  TMP="$(mktemp -d)"
                  CODE="$(curl -sS -o "$TMP/config" -D "$TMP/headers" -w '%%{http_code}' \
                    -H "Authorization: Bearer $TOKEN" "$BASE/api/agent/config" || echo 000)"

                  if [ "$CODE" = "200" ]; then
                    ETAG="$(grep -i '^etag:' "$TMP/headers" | tr -d '\\r"' | awk '{print $2}')"
                    OLD="$(cat "$ETAG_FILE" 2>/dev/null || true)"
                    if [ -n "$ETAG" ] && [ "$ETAG" != "$OLD" ]; then
                      if frpc verify -c "$TMP/config" >/dev/null 2>&1; then
                        cp "$CONFIG" "$CONFIG.bak" 2>/dev/null || true
                        install -m 0640 "$TMP/config" "$CONFIG"
                        chown root:frp "$CONFIG" 2>/dev/null || true
                        if systemctl restart frpc; then
                          echo "$ETAG" > "$ETAG_FILE"
                          report "APPLIED" "config_applied" "$(frpc -v 2>/dev/null | head -n1)"
                        else
                          cp "$CONFIG.bak" "$CONFIG" 2>/dev/null || true
                          systemctl restart frpc >/dev/null 2>&1 || true
                          report "FAILED" "restart_failed" "$(frpc -v 2>/dev/null | head -n1)"
                        fi
                      else
                        report "FAILED" "verify_failed" "$(frpc -v 2>/dev/null | head -n1)"
                      fi
                    fi
                  fi

                  rm -rf "$TMP"
                  sleep 30
                done
                AGENT

                chmod 0755 /usr/local/bin/frp-agent.sh

                cat > /etc/systemd/system/frp-agent.service <<'UNIT'
                [Unit]
                Description=frp admin agent
                After=network.target

                [Service]
                Type=simple
                User=root
                ExecStart=/usr/local/bin/frp-agent.sh
                Restart=always
                RestartSec=10

                [Install]
                WantedBy=multi-user.target
                UNIT

                systemctl daemon-reload
                systemctl enable --now frpc
                systemctl enable --now frp-agent
                systemctl --no-pager status frpc frp-agent
                """.formatted(token, baseUrl);
    }
}
