package com.turtlewiki.frpadmin.node;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class PortPoolDtos {

    private PortPoolDtos() {
    }

    public record Request(
            @NotNull(message = "起始端口不能为空")
            @Min(value = 1, message = "起始端口必须大于 0")
            @Max(value = 65535, message = "起始端口不能超过 65535")
            Integer startPort,
            @NotNull(message = "结束端口不能为空")
            @Min(value = 1, message = "结束端口必须大于 0")
            @Max(value = 65535, message = "结束端口不能超过 65535")
            Integer endPort,
            Boolean enabled,
            @Size(max = 128, message = "备注最长 128 位")
            String remark) {
    }

    public record Response(
            Long id,
            Long nodeId,
            Integer startPort,
            Integer endPort,
            Integer enabled,
            String remark,
            Long createdAt) {

        public static Response from(PortPool pool) {
            return new Response(pool.getId(), pool.getNodeId(), pool.getStartPort(),
                    pool.getEndPort(), pool.getEnabled(), pool.getRemark(), pool.getCreatedAt());
        }
    }

    public record UsageResponse(List<Response> pools, List<Integer> usedPorts) {
    }
}
