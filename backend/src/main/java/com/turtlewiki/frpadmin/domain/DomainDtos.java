package com.turtlewiki.frpadmin.domain;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class DomainDtos {

    private DomainDtos() {
    }

    public record CreateRequest(
            @NotBlank(message = "请输入域名")
            @Size(max = 253, message = "域名最长 253 位")
            String domain) {
    }

    public record VerifyResponse(boolean verified, String message) {
    }

    public record Response(
            Long id,
            Long tunnelId,
            String domain,
            String verifyName,
            String verifyValue,
            boolean verified,
            String certStatus,
            Long certExpiresAt,
            String certError,
            String accessAddress,
            Long createdAt,
            Long updatedAt) {
    }
}
