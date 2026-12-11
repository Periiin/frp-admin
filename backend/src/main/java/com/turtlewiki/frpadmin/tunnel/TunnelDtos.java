package com.turtlewiki.frpadmin.tunnel;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class TunnelDtos {

    private TunnelDtos() {
    }

    public record CreateRequest(
            @NotNull(message = "请选择客户端")
            Long clientId,
            @NotBlank(message = "隧道名称不能为空")
            @Size(max = 64, message = "隧道名称最长 64 位")
            String name,
            @NotBlank(message = "请选择隧道类型")
            @Pattern(regexp = "TCP|HTTP", message = "首版只支持 TCP 和 HTTP")
            String type,
            @NotBlank(message = "本地地址不能为空")
            @Size(max = 64, message = "本地地址最长 64 位")
            String localIp,
            @NotNull(message = "本地端口不能为空")
            @Min(value = 1, message = "本地端口必须大于 0")
            @Max(value = 65535, message = "本地端口不能超过 65535")
            Integer localPort,
            @Min(value = 1, message = "远程端口必须大于 0")
            @Max(value = 65535, message = "远程端口不能超过 65535")
            Integer remotePort,
            @Size(max = 32, message = "子域名最长 32 位")
            String subdomain,
            Boolean encryption,
            Boolean compression,
            @Size(max = 32, message = "带宽限制格式不正确")
            String bandwidthLimit,
            @Size(max = 128, message = "备注最长 128 位")
            String remark) {
    }

    public record UpdateRequest(
            @NotBlank(message = "隧道名称不能为空")
            @Size(max = 64, message = "隧道名称最长 64 位")
            String name,
            @NotBlank(message = "本地地址不能为空")
            @Size(max = 64, message = "本地地址最长 64 位")
            String localIp,
            @NotNull(message = "本地端口不能为空")
            @Min(value = 1, message = "本地端口必须大于 0")
            @Max(value = 65535, message = "本地端口不能超过 65535")
            Integer localPort,
            @Min(value = 1, message = "远程端口必须大于 0")
            @Max(value = 65535, message = "远程端口不能超过 65535")
            Integer remotePort,
            @Size(max = 32, message = "子域名最长 32 位")
            String subdomain,
            Boolean encryption,
            Boolean compression,
            @Size(max = 32, message = "带宽限制格式不正确")
            String bandwidthLimit,
            @Size(max = 128, message = "备注最长 128 位")
            String remark) {
    }

    public record StatusRequest(
            @NotBlank(message = "状态不能为空")
            @Pattern(regexp = "ENABLED|DISABLED", message = "状态只能是 ENABLED 或 DISABLED")
            String status) {
    }

    public record Response(
            Long id,
            Long userId,
            String username,
            Long clientId,
            String clientName,
            Long nodeId,
            String nodeName,
            String name,
            String proxyName,
            String type,
            String localIp,
            Integer localPort,
            Integer remotePort,
            String subdomain,
            String accessAddress,
            Integer encryption,
            Integer compression,
            String bandwidthLimit,
            Integer autoDisabled,
            String disabledReason,
            String status,
            String runtimeStatus,
            Long lastOnlineAt,
            String remark,
            Long createdAt) {
    }

    public record CheckSubdomainResponse(boolean available, String message) {
    }

    public record NextPortResponse(Integer port) {
    }

    public record TrafficPoint(long time, long inBytes, long outBytes) {
    }
}
