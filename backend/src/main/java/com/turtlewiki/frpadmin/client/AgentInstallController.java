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

    @GetMapping(value = "/frp-agent.ps1", produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> windowsInstallScript(@RequestParam String token,
                                                       HttpServletRequest request) {
        tokenService.resolve(token);
        String baseUrl = publicUrlService.baseUrl(request).replace("\"", "");
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"install-frp-agent.ps1\"")
                .body(buildWindowsScript(baseUrl, token));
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
                  "$BASE/api/agent/frpc-bin/meta?arch=$ARCH&os=linux" -o "$TMP/frpc.meta"; then
                  echo "获取 frpc 校验信息失败，请确认平台已缓存对应架构的 frpc 二进制" >&2
                  exit 1
                fi
                EXPECTED_SHA="$(sed -n 's/.*"sha256"[[:space:]]*:[[:space:]]*"\\([0-9a-fA-F]*\\)".*/\\1/p' "$TMP/frpc.meta" | head -n1)"
                if [ -z "$EXPECTED_SHA" ]; then
                  echo "平台未返回 frpc SHA-256 校验值" >&2
                  exit 1
                fi
                if ! curl -fsSL -H "Authorization: Bearer $TOKEN" \
                  "$BASE/api/agent/frpc-bin?arch=$ARCH&os=linux" -o "$TMP/frpc"; then
                  echo "下载 frpc 失败，请确认平台已缓存对应架构的 frpc 二进制" >&2
                  exit 1
                fi
                ACTUAL_SHA="$(sha256sum "$TMP/frpc" | awk '{print $1}')"
                if [ "$ACTUAL_SHA" != "$EXPECTED_SHA" ]; then
                  echo "frpc 二进制校验失败：SHA-256 不匹配" >&2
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

    private String buildWindowsScript(String baseUrl, String token) {
        return """
                $ErrorActionPreference = "Stop"

                if (-not ([Security.Principal.WindowsPrincipal] [Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
                    throw "请以管理员身份运行 PowerShell"
                }

                $Token = "%s"
                $Base = "%s"
                $Dir = Join-Path $env:ProgramData "frp-admin"
                $TaskName = "frp-admin-agent"
                [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
                New-Item -ItemType Directory -Force -Path $Dir | Out-Null

                $rawArch = if ($env:PROCESSOR_ARCHITEW6432) { $env:PROCESSOR_ARCHITEW6432 } else { $env:PROCESSOR_ARCHITECTURE }
                $arch = switch ($rawArch.ToUpper()) {
                    "AMD64" { "amd64" }
                    "ARM64" { "arm64" }
                    default { throw "不支持的架构: $rawArch" }
                }

                Write-Host "==> 停止旧 Agent / frpc"
                Stop-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue
                Get-CimInstance Win32_Process -Filter "Name='powershell.exe'" -ErrorAction SilentlyContinue |
                    Where-Object { $_.CommandLine -and $_.CommandLine.Contains("frp-agent.ps1") -and $_.ProcessId -ne $PID } |
                    ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
                $frpcPath = Join-Path $Dir "frpc.exe"
                $configPath = Join-Path $Dir "frpc.toml"
                Get-CimInstance Win32_Process -Filter "Name='frpc.exe'" -ErrorAction SilentlyContinue |
                    Where-Object { $_.CommandLine -and $_.CommandLine.Contains($Dir) } |
                    ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }

                Write-Host "==> 下载 frpc (windows/$arch)"
                $headers = @{ Authorization = "Bearer $Token" }
                try {
                    $binMeta = Invoke-RestMethod -Uri "$Base/api/agent/frpc-bin/meta?arch=$arch&os=windows" -Headers $headers -TimeoutSec 30
                } catch {
                    throw "获取 frpc 校验信息失败，请确认平台已缓存 windows/$arch 版 frpc: $($_.Exception.Message)"
                }
                if (-not $binMeta.sha256) { throw "平台未返回 frpc SHA-256 校验值" }
                try {
                    Invoke-WebRequest -UseBasicParsing -Uri "$Base/api/agent/frpc-bin?arch=$arch&os=windows" -Headers $headers -OutFile $frpcPath -TimeoutSec 60
                } catch {
                    throw "下载 frpc 失败，请确认平台已缓存对应架构的 windows frpc 二进制: $($_.Exception.Message)"
                }
                $actualHash = (Get-FileHash -Path $frpcPath -Algorithm SHA256).Hash.ToLowerInvariant()
                if ($actualHash -ne ([string]$binMeta.sha256).ToLowerInvariant()) {
                    Remove-Item -Path $frpcPath -Force -ErrorAction SilentlyContinue
                    throw "frpc 二进制校验失败：SHA-256 不匹配"
                }

                Write-Host "==> 拉取初始配置"
                try {
                    $resp = Invoke-WebRequest -UseBasicParsing -Uri "$Base/api/agent/config" -Headers $headers -TimeoutSec 30
                } catch {
                    throw "拉取配置失败，请确认 Agent Token 有效: $($_.Exception.Message)"
                }
                $etagHeader = $resp.Headers["ETag"]
                if ($etagHeader -isnot [string] -and $etagHeader -is [System.Collections.IEnumerable]) { $etagHeader = @($etagHeader)[0] }
                $etag = ([string]$etagHeader) -replace '"', ''
                $content = $resp.Content
                if ($content -is [byte[]]) { $content = [Text.Encoding]::UTF8.GetString($content) }
                $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
                [IO.File]::WriteAllText($configPath, $content, $utf8NoBom)
                Set-Content -Path (Join-Path $Dir "agent.token") -Value $Token -NoNewline -Encoding ASCII
                Set-Content -Path (Join-Path $Dir "agent.base") -Value $Base -NoNewline -Encoding ASCII
                Set-Content -Path (Join-Path $Dir "config.etag") -Value $etag -NoNewline -Encoding ASCII

                $agentPath = Join-Path $Dir "frp-agent.ps1"
                $agentScript = @'
                [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
                $Dir = $PSScriptRoot
                $Base = (Get-Content (Join-Path $Dir "agent.base") -Raw).Trim()
                $Token = (Get-Content (Join-Path $Dir "agent.token") -Raw).Trim()
                $Config = Join-Path $Dir "frpc.toml"
                $Frpc = Join-Path $Dir "frpc.exe"
                $EtagFile = Join-Path $Dir "config.etag"
                $Utf8NoBom = New-Object System.Text.UTF8Encoding($false)
                $script:proc = $null

                function Start-Frpc {
                    if ($script:proc -and -not $script:proc.HasExited) { return }
                    $script:proc = Start-Process -FilePath $Frpc -ArgumentList "-c `"$Config`"" -WorkingDirectory $Dir -WindowStyle Hidden -PassThru
                }

                function Stop-Frpc {
                    if ($script:proc -and -not $script:proc.HasExited) {
                        try { $script:proc.Kill() } catch {}
                        try { $script:proc.WaitForExit(5000) | Out-Null } catch {}
                    }
                    $script:proc = $null
                }

                function Report([string]$status, [string]$message, [string]$version) {
                    try {
                        if (-not $version) { $version = "" }
                        $body = "status=$([uri]::EscapeDataString($status))&message=$([uri]::EscapeDataString($message))&version=$([uri]::EscapeDataString($version))"
                        Invoke-WebRequest -UseBasicParsing -Method Post -Uri "$Base/api/agent/report" -Headers @{ Authorization = "Bearer $Token" } -ContentType "application/x-www-form-urlencoded" -Body $body -TimeoutSec 10 | Out-Null
                    } catch {}
                }

                Get-CimInstance Win32_Process -Filter "Name='frpc.exe'" -ErrorAction SilentlyContinue |
                    Where-Object { $_.CommandLine -and $_.CommandLine.Contains($Config) } |
                    ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }

                Start-Frpc

                while ($true) {
                    try {
                        if (-not $script:proc -or $script:proc.HasExited) {
                            $script:proc = $null
                            Start-Frpc
                        }
                        $resp = Invoke-WebRequest -UseBasicParsing -Uri "$Base/api/agent/config" -Headers @{ Authorization = "Bearer $Token" } -TimeoutSec 10
                        $etagHeader = $resp.Headers["ETag"]
                        if ($etagHeader -isnot [string] -and $etagHeader -is [System.Collections.IEnumerable]) { $etagHeader = @($etagHeader)[0] }
                        $etag = ([string]$etagHeader) -replace '"', ''
                        $old = if (Test-Path $EtagFile) { (Get-Content $EtagFile -Raw).Trim() } else { "" }
                        if ($etag -and $etag -ne $old) {
                            $tmp = Join-Path $Dir "frpc.toml.tmp"
                            $content = $resp.Content
                            if ($content -is [byte[]]) { $content = [Text.Encoding]::UTF8.GetString($content) }
                            [IO.File]::WriteAllText($tmp, $content, $Utf8NoBom)
                            & $Frpc verify -c $tmp 2>&1 | Out-Null
                            if ($LASTEXITCODE -eq 0) {
                                $bak = Join-Path $Dir "frpc.toml.bak"
                                if (Test-Path $Config) { Copy-Item $Config $bak -Force }
                                Move-Item $tmp $Config -Force
                                Stop-Frpc
                                Start-Sleep -Milliseconds 500
                                Start-Frpc
                                Start-Sleep -Seconds 2
                                if ($script:proc -and -not $script:proc.HasExited) {
                                    Set-Content -Path $EtagFile -Value $etag -NoNewline -Encoding ASCII
                                    $version = ""
                                    try { $version = (& $Frpc -v 2>$null | Select-Object -First 1) } catch {}
                                    Report "APPLIED" "config_applied" "$version"
                                } else {
                                    if (Test-Path $bak) { Copy-Item $bak $Config -Force }
                                    Start-Frpc
                                    Report "FAILED" "restart_failed" ""
                                }
                            } else {
                                Remove-Item $tmp -Force -ErrorAction SilentlyContinue
                                Report "FAILED" "verify_failed" ""
                            }
                        }
                    } catch {}
                    Start-Sleep -Seconds 30
                }
                '@
                [IO.File]::WriteAllText($agentPath, $agentScript, $utf8NoBom)

                $action = New-ScheduledTaskAction -Execute "powershell.exe" -Argument "-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File `"$agentPath`""
                $trigger = New-ScheduledTaskTrigger -AtStartup
                $principal = New-ScheduledTaskPrincipal -UserId "SYSTEM" -LogonType ServiceAccount -RunLevel Highest
                $settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable -RestartCount 999 -RestartInterval (New-TimeSpan -Minutes 1)
                Register-ScheduledTask -TaskName $TaskName -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Force | Out-Null
                Start-ScheduledTask -TaskName $TaskName
                Start-Sleep -Seconds 3
                Get-ScheduledTask -TaskName $TaskName | Format-List TaskName, State
                Write-Host "Agent 已安装。目录: $Dir"
                """.formatted(token, baseUrl);
    }
}
