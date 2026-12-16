package com.turtlewiki.frpadmin.ops;

import com.turtlewiki.frpadmin.alert.AlertService;
import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.config.AppProperties;
import com.turtlewiki.frpadmin.domain.DomainCertService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class SystemCertService {

    private static final long CACHE_TTL_MS = 60_000L;
    private static final long EXPIRING_DAYS = 30L;
    private static final long SYSTEM_TARGET_ID = 0L;
    private static final Pattern KV_PATTERN = Pattern.compile("^([A-Z0-9_]+)=(.*)$");

    private final AppProperties properties;
    private final DomainCertService certHelper;
    private final AlertService alertService;
    private final Executor domainExecutor;

    private final AtomicBoolean renewing = new AtomicBoolean(false);
    private volatile OpsDtos.SystemCertStatus cached;
    private volatile long cachedAt;
    private volatile String renewMessage;
    private volatile Long renewAt;

    public SystemCertService(AppProperties properties,
                             DomainCertService certHelper,
                             AlertService alertService,
                             @Qualifier("domainExecutor") Executor domainExecutor) {
        this.properties = properties;
        this.certHelper = certHelper;
        this.alertService = alertService;
        this.domainExecutor = domainExecutor;
    }

    public OpsDtos.SystemCertStatus status(boolean force) {
        if (!properties.getDomain().isCertEnabled()) {
            return new OpsDtos.SystemCertStatus(false, false, "DISABLED", null, null,
                    null, null, List.of(), null, false, null, null,
                    System.currentTimeMillis(), "证书自动化未启用（DOMAIN_CERT_ENABLED=false）");
        }
        if (renewing.get() && !force) {
            return cached != null ? withRenewState(cached) : renewingPlaceholder();
        }
        long now = System.currentTimeMillis();
        if (!force && cached != null && now - cachedAt < CACHE_TTL_MS) {
            return withRenewState(cached);
        }
        try {
            String output = certHelper.runHelper("system-status").output();
            OpsDtos.SystemCertStatus parsed = parseStatus(output);
            cached = parsed;
            cachedAt = now;
            return withRenewState(parsed);
        } catch (Exception e) {
            OpsDtos.SystemCertStatus error = new OpsDtos.SystemCertStatus(
                    true, false, "ERROR", null, null, null, null, List.of(), null,
                    false, null, null, now, truncate(e.getMessage(), 300));
            cached = error;
            cachedAt = now;
            return withRenewState(error);
        }
    }

    public OpsDtos.SystemCertStatus renew() {
        if (!properties.getDomain().isCertEnabled()) {
            throw new BizException(400, "证书自动化未启用，请先部署证书辅助脚本并设置 DOMAIN_CERT_ENABLED=true");
        }
        if (!renewing.compareAndSet(false, true)) {
            throw new BizException(409, "系统证书正在续期中，请稍后刷新");
        }
        renewMessage = "正在续期系统证书…";
        renewAt = System.currentTimeMillis();
        cached = null;
        cachedAt = 0L;
        try {
            domainExecutor.execute(this::renewCertificateAsync);
        } catch (RuntimeException e) {
            renewing.set(false);
            renewMessage = "无法启动续期任务：" + truncate(e.getMessage(), 200);
            throw new BizException(500, renewMessage);
        }
        return renewingPlaceholder();
    }

    private void renewCertificateAsync() {
        try {
            certHelper.runHelper("system-renew");
            renewMessage = "续期完成";
            cached = null;
            cachedAt = 0L;
            alertService.resolve("CERT_RENEW_FAILED", "SYSTEM", SYSTEM_TARGET_ID);
            OpsDtos.SystemCertStatus fresh = status(true);
            checkCertAlert(fresh);
            log.info("system certificate renewed, status={}", fresh.status());
        } catch (Exception e) {
            String message = truncate(e.getMessage(), 500);
            renewMessage = message;
            alertService.raise("CERT_RENEW_FAILED", "CRITICAL", "SYSTEM", SYSTEM_TARGET_ID,
                    "系统证书续期失败", message, "system-cert-renew-failed");
            log.warn("system certificate renew failed: {}", message);
        } finally {
            renewAt = System.currentTimeMillis();
            renewing.set(false);
        }
    }

    @Scheduled(cron = "0 40 * * * *")
    public void scheduledCertCheck() {
        if (!properties.getDomain().isCertEnabled()) {
            return;
        }
        checkCertAlert(status(true));
    }

    private void checkCertAlert(OpsDtos.SystemCertStatus status) {
        if (status == null || !status.enabled()) {
            return;
        }
        String state = status.status();
        if ("OK".equals(state)) {
            alertService.resolve("CERT_EXPIRY", "SYSTEM", SYSTEM_TARGET_ID);
            return;
        }
        if ("EXPIRING".equals(state)) {
            alertService.raise("CERT_EXPIRY", "WARNING", "SYSTEM", SYSTEM_TARGET_ID,
                    "系统证书即将到期",
                    "系统证书将在 " + status.daysLeft() + " 天后到期，请尽快续期。",
                    "system-cert-expiry");
        } else if ("EXPIRED".equals(state)) {
            alertService.raise("CERT_EXPIRY", "CRITICAL", "SYSTEM", SYSTEM_TARGET_ID,
                    "系统证书已过期",
                    "系统证书已过期，请立即续期。",
                    "system-cert-expiry");
        } else if ("MISSING".equals(state)) {
            alertService.raise("CERT_EXPIRY", "CRITICAL", "SYSTEM", SYSTEM_TARGET_ID,
                    "系统证书缺失",
                    status.message() == null ? "未找到系统证书文件。" : status.message(),
                    "system-cert-expiry");
        } else if ("ERROR".equals(state)) {
            alertService.raise("CERT_EXPIRY", "WARNING", "SYSTEM", SYSTEM_TARGET_ID,
                    "系统证书状态检查失败",
                    status.message() == null ? "无法读取系统证书状态。" : status.message(),
                    "system-cert-expiry");
        }
    }

    private OpsDtos.SystemCertStatus parseStatus(String output) {
        Map<String, String> values = new HashMap<>();
        if (output != null) {
            for (String line : output.split("\\R")) {
                Matcher matcher = KV_PATTERN.matcher(line.trim());
                if (matcher.matches()) {
                    values.put(matcher.group(1), matcher.group(2).trim());
                }
            }
        }
        long now = System.currentTimeMillis();
        boolean exists = "1".equals(values.get("SYSTEM_CERT_EXISTS"));
        String file = values.get("SYSTEM_CERT_FILE");
        if (!exists) {
            return new OpsDtos.SystemCertStatus(true, false, "MISSING", null, null,
                    null, null, List.of(), file, renewing.get(), renewMessage, renewAt, now,
                    "未找到系统证书文件");
        }
        Long expiresAt = parseLong(values.get("SYSTEM_CERT_EXPIRES_AT"));
        if (expiresAt != null) {
            expiresAt = DomainCertService.toEpochMillis(expiresAt);
        }
        if (expiresAt == null) {
            return new OpsDtos.SystemCertStatus(true, true, "ERROR", null, null,
                    values.get("SYSTEM_CERT_SUBJECT"), values.get("SYSTEM_CERT_ISSUER"),
                    splitDomains(values.get("SYSTEM_CERT_DOMAINS")), file,
                    renewing.get(), renewMessage, renewAt, now, "无法解析证书到期时间");
        }
        long remaining = expiresAt - now;
        long daysLeft = remaining <= 0
                ? Math.floorDiv(remaining, 86_400_000L)
                : (remaining + 86_399_999L) / 86_400_000L;
        String state;
        String message = null;
        if (remaining <= 0) {
            state = "EXPIRED";
            message = "证书已过期";
        } else if (daysLeft <= EXPIRING_DAYS) {
            state = "EXPIRING";
            message = "证书将在 " + daysLeft + " 天后到期";
        } else {
            state = "OK";
        }
        return new OpsDtos.SystemCertStatus(
                true, true, state, expiresAt, daysLeft,
                values.get("SYSTEM_CERT_SUBJECT"), values.get("SYSTEM_CERT_ISSUER"),
                splitDomains(values.get("SYSTEM_CERT_DOMAINS")), file,
                renewing.get(), renewMessage, renewAt, now, message);
    }

    private Long parseLong(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private List<String> splitDomains(String value) {
        if (!StringUtils.hasText(value)) {
            return List.of();
        }
        List<String> domains = new ArrayList<>();
        Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(StringUtils::hasText)
                .forEach(domains::add);
        return domains;
    }

    private OpsDtos.SystemCertStatus withRenewState(OpsDtos.SystemCertStatus status) {
        return new OpsDtos.SystemCertStatus(
                status.enabled(), status.exists(), status.status(), status.expiresAt(),
                status.daysLeft(), status.subject(), status.issuer(), status.domains(),
                status.file(), renewing.get(), renewMessage, renewAt,
                status.checkedAt(), status.message());
    }

    private OpsDtos.SystemCertStatus renewingPlaceholder() {
        return new OpsDtos.SystemCertStatus(
                true, false, "RENEWING", null, null, null, null, List.of(), null,
                true, renewMessage, renewAt, System.currentTimeMillis(), "正在续期系统证书…");
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
