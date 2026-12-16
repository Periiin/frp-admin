package com.turtlewiki.frpadmin.ops;

import java.util.List;

public final class OpsDtos {

    private OpsDtos() {
    }

    public record SystemCertStatus(
            boolean enabled,
            boolean exists,
            String status,
            Long expiresAt,
            Long daysLeft,
            String subject,
            String issuer,
            List<String> domains,
            String file,
            boolean renewing,
            String renewMessage,
            Long renewAt,
            Long checkedAt,
            String message) {
    }

    public record DiskStatus(
            String path,
            long totalBytes,
            long usableBytes,
            long usedBytes,
            double usedPercent,
            long checkedAt) {
    }

    public record SystemStatus(DiskStatus disk, SystemCertStatus cert) {
    }
}
