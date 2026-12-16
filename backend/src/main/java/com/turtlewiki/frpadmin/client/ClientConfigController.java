package com.turtlewiki.frpadmin.client;

import com.turtlewiki.frpadmin.audit.AuditService;
import com.turtlewiki.frpadmin.common.ApiResult;
import com.turtlewiki.frpadmin.common.PublicUrlService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/clients")
@RequiredArgsConstructor
public class ClientConfigController {

    private final ClientService clientService;
    private final FrpcConfigService configService;
    private final InstallTokenService tokenService;
    private final AgentTokenService agentTokenService;
    private final PublicUrlService publicUrlService;
    private final AuditService auditService;

    @GetMapping("/{id}/config")
    public ApiResult<Map<String, String>> preview(@PathVariable Long id) {
        FrpClient client = clientService.requireOwned(id);
        return ApiResult.ok(Map.of(
                "content", configService.render(client),
                "filename", configService.filename(client)));
    }

    @GetMapping("/{id}/config/download")
    public ResponseEntity<String> download(@PathVariable Long id) {
        FrpClient client = clientService.requireOwned(id);
        String content = configService.render(client);
        auditService.log("CONFIG_DOWNLOAD", "CLIENT", id, Map.of("name", client.getName()));
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + configService.filename(client) + "\"")
                .contentType(MediaType.parseMediaType("application/toml; charset=UTF-8"))
                .body(content);
    }

    @PostMapping("/{id}/install-token")
    public ApiResult<InstallTokenResponse> createInstallToken(@PathVariable Long id,
                                                              HttpServletRequest request) {
        FrpClient client = clientService.requireOwned(id);
        InstallTokenService.TokenInfo info = tokenService.create(client.getId(), client.getUserId());
        String baseUrl = publicUrlService.baseUrl(request).replace("\"", "");
        String command = "curl -fsSL \"" + baseUrl + "/api/install/frpc.sh?token="
                + info.token() + "\" | sudo bash";
        auditService.log("INSTALL_TOKEN_CREATE", "CLIENT", id, Map.of("name", client.getName()));
        return ApiResult.ok(new InstallTokenResponse(info.token(), info.expiresAt(), command));
    }

    public record InstallTokenResponse(String token, long expiresAt, String command) {
    }

    @PostMapping("/{id}/agent-token")
    public ApiResult<AgentTokenResponse> createAgentToken(@PathVariable Long id,
                                                          HttpServletRequest request) {
        FrpClient client = clientService.requireOwned(id);
        boolean wasEnabled = StringUtils.hasText(client.getAgentKeyHash());
        String token = agentTokenService.generate(id);
        String baseUrl = publicUrlService.baseUrl(request).replace("\"", "");
        String command = "curl -fsSL \"" + baseUrl + "/api/install/frp-agent.sh?token="
                + token + "\" | sudo bash";
        String windowsCommand = "powershell -NoProfile -ExecutionPolicy Bypass -Command \"irm '"
                + baseUrl + "/api/install/frp-agent.ps1?token=" + token + "' | iex\"";
        auditService.log(wasEnabled ? "AGENT_ROTATE" : "AGENT_ENABLE", "CLIENT", id,
                Map.of("name", client.getName()));
        return ApiResult.ok(new AgentTokenResponse(token, command, windowsCommand));
    }

    @DeleteMapping("/{id}/agent")
    public ApiResult<Void> disableAgent(@PathVariable Long id) {
        FrpClient client = clientService.requireOwned(id);
        agentTokenService.clear(id);
        auditService.log("AGENT_DISABLE", "CLIENT", id, Map.of("name", client.getName()));
        return ApiResult.ok();
    }

    public record AgentTokenResponse(String token, String command, String windowsCommand) {
    }
}
