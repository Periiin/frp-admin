package com.turtlewiki.frpadmin;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.turtlewiki.frpadmin.client.FrpClient;
import com.turtlewiki.frpadmin.client.FrpClientMapper;
import com.turtlewiki.frpadmin.ops.SystemCertService;
import com.turtlewiki.frpadmin.ops.SystemMonitorService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class FrpAdminIntegrationTest {

    private static final Path TEMP_ROOT;
    private static final Path FAKE_HELPER;
    private static final HttpServer DNS_SERVER;
    private static final AtomicReference<String> DNS_TXT = new AtomicReference<>("");

    static {
        try {
            TEMP_ROOT = Files.createTempDirectory("frp-admin-it-");
            FAKE_HELPER = TEMP_ROOT.resolve("fake-helper.sh");
            String marker = TEMP_ROOT.resolve("system-renewed").toString();
            String calls = TEMP_ROOT.resolve("helper-calls.log").toString();
            String script = """
                    #!/usr/bin/env bash
                    set -euo pipefail
                    echo "$*" >> "%s"
                    action="${1:-}"
                    now="$(date +%%s)"
                    case "$action" in
                      system-status)
                        echo "SYSTEM_CERT_FILE=/etc/nginx/certs/turtlewiki.com.pem"
                        echo "SYSTEM_CERT_EXISTS=1"
                        if [ -f "%s" ]; then
                          echo "SYSTEM_CERT_EXPIRES_AT=$(( (now + 45 * 86400) * 1000 ))"
                        else
                          echo "SYSTEM_CERT_EXPIRES_AT=$(( (now + 10 * 86400) * 1000 ))"
                        fi
                        echo "SYSTEM_CERT_SUBJECT=CN=admin.example.com"
                        echo "SYSTEM_CERT_ISSUER=CN=Test CA"
                        echo "SYSTEM_CERT_DOMAINS=admin.example.com,*.frp.example.com"
                        ;;
                      system-renew)
                        sleep 1
                        touch "%s"
                        echo "SYSTEM_CERT_EXISTS=1"
                        echo "SYSTEM_CERT_EXPIRES_AT=$(( (now + 45 * 86400) * 1000 ))"
                        ;;
                      issue)
                        echo "CERT_EXISTS=1"
                        echo "CERT_EXPIRES_AT=$(( (now + 60 * 86400) * 1000 ))"
                        ;;
                      remove|status)
                        echo "CERT_EXISTS=0"
                        ;;
                      *)
                        echo "unknown action $action" >&2
                        exit 2
                        ;;
                    esac
                    """.formatted(calls, marker, marker);
            Files.writeString(FAKE_HELPER, script, StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(FAKE_HELPER, PosixFilePermissions.fromString("rwxr-xr-x"));

            DNS_SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            DNS_SERVER.createContext("/resolve", exchange -> {
                String txt = DNS_TXT.get();
                String body;
                if (txt != null && !txt.isEmpty()) {
                    String data = "\"" + txt + "\"";
                    String escaped = data.replace("\\", "\\\\").replace("\"", "\\\"");
                    body = "{\"Status\":0,\"Answer\":[{\"type\":16,\"TTL\":60,\"data\":\"" + escaped + "\"}]}";
                } else {
                    body = "{\"Status\":0}";
                }
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/dns-json");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(bytes);
                }
            });
            DNS_SERVER.start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:sqlite:" + TEMP_ROOT.resolve("it.db")
                + "?journal_mode=WAL&busy_timeout=5000&foreign_keys=on&synchronous=NORMAL");
        registry.add("app.secret-key", () -> "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");
        registry.add("app.admin-init-password", () -> "admin12345");
        registry.add("app.frpc-bin-dir", () -> TEMP_ROOT.resolve("bin").toString());
        registry.add("app.backup.enabled", () -> "false");
        registry.add("app.backup.dir", () -> TEMP_ROOT.resolve("backup").toString());
        registry.add("app.domain.cert-enabled", () -> "true");
        registry.add("app.domain.cert-helper", () -> FAKE_HELPER.toString());
        registry.add("app.domain.dns-resolver-url",
                () -> "http://127.0.0.1:" + DNS_SERVER.getAddress().getPort() + "/resolve");
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private FrpClientMapper clientMapper;
    @Autowired
    private SystemCertService systemCertService;
    @Autowired
    private SystemMonitorService systemMonitorService;

    @AfterAll
    static void stopDns() {
        if (DNS_SERVER != null) {
            DNS_SERVER.stop(0);
        }
    }

    @Test
    void coreManagementFlowShouldWorkEndToEnd() throws Exception {
        String admin = login("admin", "admin12345");
        String auth = "Bearer " + admin;
        mockMvc.perform(get("/api/nodes")).andExpect(status().isUnauthorized());

        // 会话强制下线
        String bobId = postJson("/api/users", auth, Map.of(
                "username", "bobby", "password", "bobbypass123", "role", "USER"))
                .path("id").asText();
        String bob = login("bobby", "bobbypass123");
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + bob))
                .andExpect(status().isOk());
        mockMvc.perform(jsonPut("/api/users/" + bobId + "/status", auth, Map.of("status", "DISABLED")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + bob))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/users/" + bobId).header("Authorization", auth))
                .andExpect(status().isOk());

        // 节点、端口池、客户端、隧道
        JsonNode nodeData = postJson("/api/nodes", auth, Map.of(
                "name", "it-node", "serverAddr", "frp.example.com", "bindPort", 7000,
                "adminAddr", "127.0.0.1", "adminPort", 7500, "vhostHttpPort", 8081,
                "subdomainHost", "frp.example.com", "applyEnabled", true));
        long nodeId = nodeData.path("node").path("id").asLong();
        mockMvc.perform(jsonPost("/api/nodes/" + nodeId + "/port-pools", auth, Map.of(
                        "startPort", 10000, "endPort", 19999, "enabled", true)))
                .andExpect(status().isOk());
        long clientId = postJson("/api/clients", auth, Map.of(
                "name", "it-client", "nodeId", nodeId)).path("id").asLong();
        long httpTunnelId = postJson("/api/tunnels", auth, Map.of(
                "clientId", clientId, "name", "it-web", "type", "HTTP",
                "localIp", "127.0.0.1", "localPort", 8080)).path("id").asLong();
        mockMvc.perform(jsonPost("/api/tunnels", auth, Map.of(
                        "clientId", clientId, "name", "it-ssh", "type", "TCP",
                        "localIp", "127.0.0.1", "localPort", 22, "bandwidthLimit", "2MB")))
                .andExpect(status().isOk());

        // 带宽继承与配置生成
        mockMvc.perform(jsonPut("/api/users/1", auth, Map.of("bandwidthLimit", "1MB")))
                .andExpect(status().isOk());
        String config = readData(mockMvc.perform(get("/api/clients/" + clientId + "/config")
                        .header("Authorization", auth)).andExpect(status().isOk()).andReturn())
                .path("content").asText();
        assertThat(config).contains("log.to = \"console\"");
        assertThat(config).contains("transport.bandwidthLimit = \"1MB\"");
        assertThat(config).contains("transport.bandwidthLimit = \"2MB\"");
        assertThat(config).doesNotContain("customDomains");

        // Agent Token + 安装脚本
        String agentToken = postJson("/api/clients/" + clientId + "/agent-token", auth, Map.of())
                .path("token").asText();
        String linuxScript = mockMvc.perform(get("/api/install/frp-agent.sh?token=" + agentToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(linuxScript).contains("frpc-bin/meta").contains("sha256sum").contains("EXPECTED_SHA");
        String windowsScript = mockMvc.perform(get("/api/install/frp-agent.ps1?token=" + agentToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(windowsScript).contains("frpc-bin/meta").contains("Get-FileHash").contains("binMeta.sha256");

        // frpc 二进制上传、SHA-256、Agent 元数据与下载
        byte[] linuxBinary = new byte[]{0x7f, 'E', 'L', 'F', 2, 1, 1, 0, 'd', 'a', 't', 'a'};
        byte[] windowsBinary = new byte[]{'M', 'Z', (byte) 0x90, 0, 'd', 'a', 't', 'a'};
        JsonNode linuxBin = readData(mockMvc.perform(multipart("/api/frpc-binaries")
                        .file(new MockMultipartFile("file", "frpc", "application/octet-stream", linuxBinary))
                        .param("os", "linux").param("arch", "amd64")
                        .header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.filename").value("frpc-0.63.0-amd64"))
                .andExpect(jsonPath("$.data.current").value(true))
                .andReturn());
        mockMvc.perform(multipart("/api/frpc-binaries")
                        .file(new MockMultipartFile("file", "frpc.exe", "application/octet-stream", windowsBinary))
                        .param("os", "windows").param("arch", "amd64")
                        .header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.filename").value("frpc-0.63.0-windows-amd64.exe"));
        mockMvc.perform(multipart("/api/frpc-binaries")
                        .file(new MockMultipartFile("file", "wrong", "application/octet-stream", windowsBinary))
                        .param("os", "linux").param("arch", "amd64")
                        .header("Authorization", auth))
                .andExpect(status().isBadRequest());
        String agentHeader = "Bearer " + agentToken;
        JsonNode meta = readData(mockMvc.perform(get("/api/agent/frpc-bin/meta?arch=amd64&os=linux")
                        .header("Authorization", agentHeader))
                .andExpect(status().isOk()).andReturn());
        assertThat(meta.path("sha256").asText()).isEqualTo(linuxBin.path("sha256").asText());
        MvcResult binResult = mockMvc.perform(get("/api/agent/frpc-bin?arch=amd64&os=linux")
                        .header("Authorization", agentHeader))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Checksum-Sha256", linuxBin.path("sha256").asText()))
                .andReturn();
        assertThat(binResult.getResponse().getContentAsByteArray()).isEqualTo(linuxBinary);
        mockMvc.perform(delete("/api/frpc-binaries/frpc-0.63.0-windows-amd64.exe")
                        .header("Authorization", auth))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/frpc-binaries").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        // 自定义域名：保留域名校验、TXT 验证、frpc customDomains、异步证书签发
        mockMvc.perform(jsonPost("/api/tunnels/" + httpTunnelId + "/domains", auth,
                        Map.of("domain", "bad.frp.example.com")))
                .andExpect(status().isBadRequest());
        JsonNode domain = postJson("/api/tunnels/" + httpTunnelId + "/domains", auth,
                Map.of("domain", "Blog.Example.com."));
        long domainId = domain.path("id").asLong();
        String verifyValue = domain.path("verifyValue").asText();
        assertThat(domain.path("verifyName").asText()).isEqualTo("_frp-verify.blog.example.com");
        mockMvc.perform(post("/api/domains/" + domainId + "/verify").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.verified").value(false));
        DNS_TXT.set(verifyValue);
        mockMvc.perform(post("/api/domains/" + domainId + "/verify").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.verified").value(true));
        String configWithDomain = readData(mockMvc.perform(get("/api/clients/" + clientId + "/config")
                        .header("Authorization", auth)).andExpect(status().isOk()).andReturn())
                .path("content").asText();
        assertThat(configWithDomain).contains("customDomains = [\"blog.example.com\"]");
        mockMvc.perform(post("/api/domains/" + domainId + "/issue-cert").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.certStatus").value("PENDING"));
        awaitDomainCertIssued(httpTunnelId, auth);
        mockMvc.perform(delete("/api/domains/" + domainId).header("Authorization", auth))
                .andExpect(status().isOk());

        // 系统证书状态、告警与异步续期
        enableAlerts(auth);
        mockMvc.perform(get("/api/system/status").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cert.status").value("EXPIRING"))
                .andExpect(jsonPath("$.data.cert.daysLeft").value(10))
                .andExpect(jsonPath("$.data.disk.totalBytes").isNumber());
        systemCertService.scheduledCertCheck();
        mockMvc.perform(get("/api/alerts?status=OPEN&type=CERT_EXPIRY").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
        mockMvc.perform(jsonPost("/api/system/cert/renew", auth, Map.of()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.renewing").value(true));
        awaitCertRenewed(auth);
        mockMvc.perform(get("/api/alerts?status=OPEN&type=CERT_EXPIRY").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        // Agent 离线告警
        long stale = System.currentTimeMillis() - 3600_000L;
        clientMapper.update(null, new LambdaUpdateWrapper<FrpClient>()
                .eq(FrpClient::getId, clientId)
                .set(FrpClient::getLastSeenAt, stale));
        systemMonitorService.checkAgents();
        mockMvc.perform(get("/api/alerts?status=OPEN&type=AGENT_OFFLINE").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
        clientMapper.update(null, new LambdaUpdateWrapper<FrpClient>()
                .eq(FrpClient::getId, clientId)
                .set(FrpClient::getLastSeenAt, System.currentTimeMillis()));
        systemMonitorService.checkAgents();
        mockMvc.perform(get("/api/alerts?status=OPEN&type=AGENT_OFFLINE").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        // SQLite 备份、下载与恢复
        JsonNode backup = postJson("/api/backups", auth, null);
        String backupName = backup.path("name").asText();
        assertThat(backup.path("size").asLong()).isPositive();
        mockMvc.perform(get("/api/backups").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value(backupName));
        mockMvc.perform(get("/api/backups/" + backupName + "/download").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"" + backupName + "\""));
        mockMvc.perform(jsonPost("/api/users", auth, Map.of(
                        "username", "marker", "password", "markerpass123", "role", "USER")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/users?keyword=marker").header("Authorization", auth))
                .andExpect(jsonPath("$.data.total").value(1));
        mockMvc.perform(jsonPost("/api/backups/" + backupName + "/restore", auth, Map.of("confirm", "WRONG")))
                .andExpect(status().isBadRequest());
        mockMvc.perform(jsonPost("/api/backups/" + backupName + "/restore", auth,
                        Map.of("confirm", "RESTORE")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/users?keyword=marker").header("Authorization", auth))
                .andExpect(jsonPath("$.data.total").value(0));
        mockMvc.perform(get("/api/health").header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("UP"));
        mockMvc.perform(jsonPost("/api/backups", auth, null)).andExpect(status().isOk());
    }

    @Test
    void nodePortConflictAndDeployScriptShouldWork() throws Exception {
        String auth = "Bearer " + login("admin", "admin12345");

        JsonNode node = postJson("/api/nodes", auth, Map.of(
                "name", "conflict-node", "serverAddr", "frp-conflict.example.com",
                "bindPort", 65001, "adminAddr", "127.0.0.1", "adminPort", 65002,
                "vhostHttpPort", 65003, "subdomainHost", "frp-conflict.example.com",
                "applyEnabled", false));
        long nodeId = node.path("node").path("id").asLong();
        mockMvc.perform(jsonPost("/api/nodes/" + nodeId + "/port-pools", auth, Map.of(
                        "startPort", 30000, "endPort", 30999, "enabled", true)))
                .andExpect(status().isOk());

        mockMvc.perform(jsonPost("/api/nodes", auth, Map.of(
                        "name", "conflict-node-2", "serverAddr", "frp-conflict2.example.com",
                        "bindPort", 65001, "adminAddr", "127.0.0.1", "adminPort", 65002,
                        "vhostHttpPort", 65003, "subdomainHost", "frp-conflict2.example.com",
                        "applyEnabled", false)))
                .andExpect(status().isConflict());

        JsonNode second = postJson("/api/nodes", auth, Map.of(
                "name", "conflict-node-3", "serverAddr", "frp-conflict3.example.com",
                "bindPort", 65011, "adminAddr", "127.0.0.1", "adminPort", 65012,
                "vhostHttpPort", 65013, "subdomainHost", "frp-conflict3.example.com",
                "applyEnabled", false));
        mockMvc.perform(jsonPost("/api/nodes/" + second.path("node").path("id").asLong() + "/port-pools", auth,
                        Map.of("startPort", 30500, "endPort", 30600, "enabled", true)))
                .andExpect(status().isConflict());

        JsonNode script = readData(mockMvc.perform(get("/api/nodes/" + nodeId + "/deploy-script")
                        .header("Authorization", auth))
                .andExpect(status().isOk()).andReturn());
        assertThat(script.path("serviceName").asText()).isEqualTo("frps-node-" + nodeId);
        assertThat(script.path("content").asText())
                .contains("FRPS_TOML_EOF")
                .contains("systemctl enable --now")
                .doesNotContain("{{");
    }

    private String login(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", username, "password", password))))
                .andExpect(status().isOk())
                .andReturn();
        return readData(result).path("token").asText();
    }

    private JsonNode postJson(String url, String auth, Object body) throws Exception {
        return readData(mockMvc.perform(jsonPost(url, auth, body))
                .andExpect(status().isOk()).andReturn());
    }

    private MockHttpServletRequestBuilder jsonPost(String url, String auth, Object body) throws Exception {
        return post(url).header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body == null ? "{}" : objectMapper.writeValueAsString(body));
    }

    private MockHttpServletRequestBuilder jsonPut(String url, String auth, Object body) throws Exception {
        return put(url).header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
    }

    private JsonNode readData(MvcResult result) throws Exception {
        JsonNode root = objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(root.path("code").asInt(-1)).isZero();
        return root.path("data");
    }

    private void enableAlerts(String auth) throws Exception {
        mockMvc.perform(jsonPut("/api/alert-settings", auth, Map.ofEntries(
                        Map.entry("enabled", true),
                        Map.entry("nodeOffline", true),
                        Map.entry("tunnelOffline", true),
                        Map.entry("trafficThresholdMb", 0),
                        Map.entry("webhookUrl", ""),
                        Map.entry("webhookType", "generic"),
                        Map.entry("webhookSecret", ""),
                        Map.entry("emailEnabled", false),
                        Map.entry("emailHost", ""),
                        Map.entry("emailPort", 465),
                        Map.entry("emailUsername", ""),
                        Map.entry("emailPassword", ""),
                        Map.entry("emailFrom", ""),
                        Map.entry("emailTo", ""),
                        Map.entry("emailSsl", true))))
                .andExpect(status().isOk());
    }

    private void awaitDomainCertIssued(long tunnelId, String auth) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(5));
        while (Instant.now().isBefore(deadline)) {
            JsonNode list = readData(mockMvc.perform(get("/api/tunnels/" + tunnelId + "/domains")
                            .header("Authorization", auth))
                    .andExpect(status().isOk()).andReturn());
            JsonNode first = list.path(0);
            if ("ISSUED".equals(first.path("certStatus").asText())) {
                long expiresAt = first.path("certExpiresAt").asLong();
                assertThat(expiresAt).isGreaterThan(System.currentTimeMillis());
                return;
            }
            assertThat(first.path("certStatus").asText()).isNotEqualTo("FAILED");
            Thread.sleep(100);
        }
        throw new AssertionError("custom domain certificate was not issued in time");
    }

    private void awaitCertRenewed(String auth) throws Exception {
        Instant deadline = Instant.now().plus(Duration.ofSeconds(5));
        while (Instant.now().isBefore(deadline)) {
            JsonNode cert = readData(mockMvc.perform(get("/api/system/status")
                            .header("Authorization", auth))
                    .andExpect(status().isOk()).andReturn()).path("cert");
            if (!cert.path("renewing").asBoolean() && "OK".equals(cert.path("status").asText())) {
                assertThat(cert.path("renewMessage").asText()).isEqualTo("续期完成");
                return;
            }
            Thread.sleep(150);
        }
        throw new AssertionError("system certificate was not renewed in time");
    }
}
