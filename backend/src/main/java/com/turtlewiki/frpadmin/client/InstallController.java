package com.turtlewiki.frpadmin.client;

import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.common.PublicUrlService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;

@RestController
@RequestMapping("/api/install")
@RequiredArgsConstructor
public class InstallController {

    private final InstallTokenService tokenService;
    private final ClientService clientService;
    private final FrpcConfigService configService;
    private final FrpcBinaryService binaryService;
    private final PublicUrlService publicUrlService;

    @GetMapping(value = "/frpc.sh", produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> script(@RequestParam String token,
                                         HttpServletRequest request) {
        InstallTokenService.TokenEntry entry = tokenService.resolve(token);
        FrpClient client = clientService.getEntity(entry.clientId());
        String baseUrl = publicUrlService.baseUrl(request).replace("\"", "");
        String script = buildScript(baseUrl, token);
        tokenService.markUsed(token);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"install-frpc.sh\"")
                .body(script);
    }

    @GetMapping(value = "/frpc.toml", produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> config(@RequestParam String token) {
        InstallTokenService.TokenEntry entry = tokenService.resolve(token);
        FrpClient client = clientService.getEntity(entry.clientId());
        String content = configService.render(client);
        tokenService.markUsed(token);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType("application/toml; charset=UTF-8"))
                .body(content);
    }

    @GetMapping("/frpc-bin")
    public ResponseEntity<Resource> binary(@RequestParam String token,
                                           @RequestParam String arch) {
        InstallTokenService.TokenEntry entry = tokenService.resolve(token);
        clientService.getEntity(entry.clientId());
        Path path = binaryService.resolve(arch);
        tokenService.markUsed(token);

        Resource resource = new FileSystemResource(path);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(path.toFile().length())
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"frpc\"")
                .body(resource);
    }

    private String buildScript(String baseUrl, String token) {
        String unit = """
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
                """;
        return """
                #!/usr/bin/env bash
                set -euo pipefail

                TOKEN="%s"
                BASE="%s"

                ARCH="$(uname -m)"
                case "$ARCH" in
                  x86_64|amd64) ARCH=amd64 ;;
                  aarch64|arm64) ARCH=arm64 ;;
                  armv7l|armv7) ARCH=arm ;;
                  *) echo "不支持的架构: $ARCH" >&2; exit 1 ;;
                esac

                TMP="$(mktemp -d)"
                trap 'rm -rf "$TMP"' EXIT

                if ! curl -fsSL "$BASE/api/install/frpc-bin?token=$TOKEN&arch=$ARCH" -o "$TMP/frpc"; then
                  echo "下载 frpc 失败，请确认管理员已上传对应架构的二进制" >&2
                  exit 1
                fi
                if ! curl -fsSL "$BASE/api/install/frpc.toml?token=$TOKEN" -o "$TMP/frpc.toml"; then
                  echo "下载 frpc 配置失败，请重新生成安装命令" >&2
                  exit 1
                fi

                install -m 0755 "$TMP/frpc" /usr/local/bin/frpc
                install -d -m 0755 /etc/frp
                install -m 0640 "$TMP/frpc.toml" /etc/frp/frpc.toml

                id -u frp >/dev/null 2>&1 || useradd -r -s /usr/sbin/nologin frp
                install -d -o frp -g frp -m 0755 /var/log/frp
                chown root:frp /etc/frp/frpc.toml

                cat > /etc/systemd/system/frpc.service <<'UNIT'
                %s
                UNIT

                systemctl daemon-reload
                systemctl enable --now frpc
                systemctl --no-pager status frpc
                """.formatted(token, baseUrl, unit);
    }
}
