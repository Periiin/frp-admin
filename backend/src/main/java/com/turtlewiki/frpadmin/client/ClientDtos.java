package com.turtlewiki.frpadmin.client;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class ClientDtos {

    private ClientDtos() {
    }

    public record CreateRequest(
            @NotBlank(message = "客户端名称不能为空")
            @Size(max = 64, message = "客户端名称最长 64 位")
            String name,
            @NotNull(message = "请选择节点")
            Long nodeId) {
    }

    public record UpdateRequest(
            @NotBlank(message = "客户端名称不能为空")
            @Size(max = 64, message = "客户端名称最长 64 位")
            String name) {
    }

    public record Response(
            Long id,
            Long userId,
            String username,
            Long nodeId,
            String nodeName,
            String name,
            String status,
            boolean agentEnabled,
            String agentMessage,
            Long agentAppliedAt,
            String version,
            String lastSeenIp,
            long tunnelCount,
            long onlineTunnelCount,
            Long lastSeenAt,
            Long createdAt) {
    }
}
