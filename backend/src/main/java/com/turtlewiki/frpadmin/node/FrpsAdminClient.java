package com.turtlewiki.frpadmin.node;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.crypto.CryptoService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.ConnectException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

@Component
@RequiredArgsConstructor
public class FrpsAdminClient {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();
    private final CryptoService cryptoService;
    private final ObjectMapper objectMapper;

    public ServerInfo serverInfo(FrpsNode node) {
        long start = System.currentTimeMillis();
        JsonNode root = get(node, "/api/serverinfo");
        return new ServerInfo(
                root.path("version").asText(null),
                root.path("bindPort").asInt(0),
                System.currentTimeMillis() - start);
    }

    public JsonNode proxies(FrpsNode node, String type) {
        return get(node, "/api/proxy/" + type);
    }

    private JsonNode get(FrpsNode node, String path) {
        String base = node.getAdminAddr().startsWith("http")
                ? node.getAdminAddr()
                : "http://" + node.getAdminAddr() + ":" + node.getAdminPort();
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path))
                .timeout(Duration.ofSeconds(5))
                .GET();

        if (StringUtils.hasText(node.getAdminUser()) && StringUtils.hasText(node.getAdminPasswordCipher())) {
            String password = cryptoService.decrypt(node.getAdminPasswordCipher());
            String credentials = node.getAdminUser() + ":" + password;
            builder.header("Authorization", "Basic " + Base64.getEncoder()
                    .encodeToString(credentials.getBytes(StandardCharsets.UTF_8)));
        }

        try {
            HttpResponse<String> response = httpClient.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new BizException(502, "frps admin API 返回 " + response.statusCode());
            }
            return objectMapper.readTree(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(502, "连接 frps admin API 被中断");
        } catch (ConnectException e) {
            throw new BizException(502, "连接 frps admin API 被拒绝，请确认 frps 正在运行且 admin 地址/端口正确");
        } catch (HttpTimeoutException e) {
            throw new BizException(502, "连接 frps admin API 超时，请检查网络与 adminPort");
        } catch (UnknownHostException e) {
            throw new BizException(502, "无法解析 frps admin 地址：" + node.getAdminAddr());
        } catch (Exception e) {
            String message = e.getMessage();
            throw new BizException(502, "无法连接 frps admin API"
                    + (message == null ? "" : "：" + message));
        }
    }

    public record ServerInfo(String version, Integer bindPort, long latencyMs) {
    }
}
