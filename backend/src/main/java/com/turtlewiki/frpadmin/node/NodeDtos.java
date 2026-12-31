package com.turtlewiki.frpadmin.node;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class NodeDtos {

    private NodeDtos() {
    }

    public record CreateRequest(
            @NotBlank(message = "节点名称不能为空")
            @Size(max = 64, message = "节点名称最长 64 位")
            String name,
            @NotBlank(message = "服务器地址不能为空")
            @Size(max = 128, message = "服务器地址最长 128 位")
            String serverAddr,
            @NotNull(message = "bindPort 不能为空")
            @Min(value = 1, message = "bindPort 必须大于 0")
            @Max(value = 65535, message = "bindPort 不能超过 65535")
            Integer bindPort,
            @NotBlank(message = "admin 地址不能为空")
            @Size(max = 64, message = "admin 地址最长 64 位")
            String adminAddr,
            @NotNull(message = "adminPort 不能为空")
            @Min(value = 1, message = "adminPort 必须大于 0")
            @Max(value = 65535, message = "adminPort 不能超过 65535")
            Integer adminPort,
            @NotNull(message = "vhostHTTPPort 不能为空")
            @Min(value = 1, message = "vhostHTTPPort 必须大于 0")
            @Max(value = 65535, message = "vhostHTTPPort 不能超过 65535")
            Integer vhostHttpPort,
            @NotBlank(message = "子域名后缀不能为空")
            @Size(max = 128, message = "子域名后缀最长 128 位")
            String subdomainHost,
            Boolean applyEnabled) {
    }

    public record UpdateRequest(
            @NotBlank(message = "节点名称不能为空")
            @Size(max = 64, message = "节点名称最长 64 位")
            String name,
            @NotBlank(message = "服务器地址不能为空")
            @Size(max = 128, message = "服务器地址最长 128 位")
            String serverAddr,
            @NotNull(message = "bindPort 不能为空")
            @Min(value = 1, message = "bindPort 必须大于 0")
            @Max(value = 65535, message = "bindPort 不能超过 65535")
            Integer bindPort,
            @NotBlank(message = "admin 地址不能为空")
            @Size(max = 64, message = "admin 地址最长 64 位")
            String adminAddr,
            @NotNull(message = "adminPort 不能为空")
            @Min(value = 1, message = "adminPort 必须大于 0")
            @Max(value = 65535, message = "adminPort 不能超过 65535")
            Integer adminPort,
            @NotNull(message = "vhostHTTPPort 不能为空")
            @Min(value = 1, message = "vhostHTTPPort 必须大于 0")
            @Max(value = 65535, message = "vhostHTTPPort 不能超过 65535")
            Integer vhostHttpPort,
            @NotBlank(message = "子域名后缀不能为空")
            @Size(max = 128, message = "子域名后缀最长 128 位")
            String subdomainHost,
            Boolean applyEnabled) {
    }

    public record Response(
            Long id,
            String name,
            String serverAddr,
            Integer bindPort,
            String adminAddr,
            Integer adminPort,
            String adminUser,
            String tokenMasked,
            Integer vhostHttpPort,
            String subdomainHost,
            String status,
            String version,
            Long lastCheckedAt,
            Long createdAt,
            boolean applyEnabled) {
    }

    public record CreatedResponse(Response node, String token, String adminPassword) {
    }

    public record TestResponse(boolean ok, String version, long latencyMs, String message) {
    }

    public record ApplyRequest(
            @Size(max = 200, message = "变更说明最长 200 位")
            String reason) {
    }

    public record ApplyResponse(boolean success, long durationMs, long historyId) {
    }

    public record HistoryResponse(
            Long id,
            String reason,
            String content,
            Long createdBy,
            Long createdAt) {
    }

    public record TokenResponse(String token) {
    }

    public record DeployScriptResponse(
            String serviceName,
            String configPath,
            String logPath,
            String content) {
    }

    public record Option(
            Long id,
            String name,
            String serverAddr,
            String subdomainHost,
            String status) {
    }
}
