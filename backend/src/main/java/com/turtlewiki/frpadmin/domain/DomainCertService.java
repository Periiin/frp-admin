package com.turtlewiki.frpadmin.domain;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.turtlewiki.frpadmin.alert.AlertService;
import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class DomainCertService {

    public static final String VERIFY_PREFIX = "_frp-verify.";
    public static final String VERIFY_VALUE_PREFIX = "frp-admin-verify=";
    private static final Pattern EXPIRES_PATTERN = Pattern.compile("(?m)^CERT_EXPIRES_AT=(\\d+)\\s*$");
    private static final long PENDING_TIMEOUT_MS = 10 * 60 * 1000L;

    private final AppProperties properties;
    private final CustomDomainMapper domainMapper;
    private final ObjectMapper objectMapper;
    private final AlertService alertService;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public boolean isCertEnabled() {
        return properties.getDomain().isCertEnabled();
    }

    public boolean verifyTxt(String domain, String token) {
        String name = VERIFY_PREFIX + domain;
        String expected = VERIFY_VALUE_PREFIX + token;
        String baseUrl = properties.getDomain().getDnsResolverUrl();
        if (!StringUtils.hasText(baseUrl)) {
            throw new BizException(500, "未配置 DNS TXT 校验接口");
        }
        baseUrl = baseUrl.trim();
        String url = baseUrl + (baseUrl.contains("?") ? "&" : "?")
                + "name=" + URLEncoder.encode(name, StandardCharsets.UTF_8)
                + "&type=TXT";
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("Accept", "application/dns-json")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new BizException(502, "DNS 查询失败：HTTP " + response.statusCode());
            }
            JsonNode root = objectMapper.readTree(response.body());
            if (root.path("Status").asInt(0) != 0) {
                return false;
            }
            for (JsonNode answer : root.path("Answer")) {
                if (answer.path("type").asInt(0) != 16) {
                    continue;
                }
                if (decodeTxt(answer.path("data").asText("")).contains(expected)) {
                    return true;
                }
            }
            return false;
        } catch (BizException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(502, "DNS 查询被中断");
        } catch (Exception e) {
            throw new BizException(502, "DNS 查询失败：" + e.getMessage());
        }
    }

    private String decodeTxt(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        return value.replace("\\\"", "\"").replace("\\\\", "\\");
    }

    @Async("domainExecutor")
    public void issueAsync(Long domainId, String upstream) {
        CustomDomain domain = domainMapper.selectById(domainId);
        if (domain == null) {
            return;
        }
        try {
            String output = runHelper("issue", domain.getDomain(), upstream).output();
            Long expiresAt = parseExpires(output);
            updateCert(domainId, "ISSUED", expiresAt, null);
            alertService.resolve("CERT_ISSUE_FAILED", "CUSTOM_DOMAIN", domainId);
            evaluateExpiryAlert(domainId, domain.getDomain(), expiresAt);
            log.info("custom domain certificate issued: {}", domain.getDomain());
        } catch (Exception e) {
            String message = truncate(e.getMessage(), 500);
            updateCert(domainId, "FAILED", null, message);
            alertService.raise("CERT_ISSUE_FAILED", "WARNING", "CUSTOM_DOMAIN", domainId,
                    "域名证书签发失败: " + domain.getDomain(),
                    message, "cert-issue-failed-" + domainId);
            log.warn("custom domain certificate issue failed: domain={}, error={}",
                    domain.getDomain(), message);
        }
    }

    public void removeSync(CustomDomain domain) {
        if (!isCertEnabled()) {
            return;
        }
        runHelper("remove", domain.getDomain());
    }

    public HelperResult status(String domain) {
        return runHelper("status", domain);
    }

    public Long parseExpires(String output) {
        if (output == null) {
            return null;
        }
        Matcher matcher = EXPIRES_PATTERN.matcher(output);
        return matcher.find() ? toEpochMillis(Long.parseLong(matcher.group(1))) : null;
    }

    public static long toEpochMillis(long value) {
        return value > 0 && value < 10_000_000_000L ? value * 1000L : value;
    }

    public boolean certificateExists(String output) {
        return output != null && output.lines().anyMatch(line -> "CERT_EXISTS=1".equals(line.trim()));
    }

    private void updateCert(Long domainId, String status, Long expiresAt, String error) {
        LambdaUpdateWrapper<CustomDomain> update = new LambdaUpdateWrapper<CustomDomain>()
                .eq(CustomDomain::getId, domainId)
                .set(CustomDomain::getCertStatus, status)
                .set(CustomDomain::getCertError, error)
                .set(CustomDomain::getUpdatedAt, System.currentTimeMillis());
        if (expiresAt != null) {
            update.set(CustomDomain::getCertExpiresAt, expiresAt);
        } else if ("FAILED".equals(status)) {
            update.set(CustomDomain::getCertExpiresAt, null);
        }
        domainMapper.update(null, update);
    }

    @Scheduled(cron = "0 20 */6 * * *")
    public void refreshCertificates() {
        if (!isCertEnabled()) {
            return;
        }
        List<CustomDomain> domains = domainMapper.selectList(new LambdaQueryWrapper<CustomDomain>()
                .in(CustomDomain::getCertStatus, "ISSUED", "PENDING"));
        long now = System.currentTimeMillis();
        for (CustomDomain domain : domains) {
            try {
                String output = status(domain.getDomain()).output();
                boolean exists = certificateExists(output);
                Long expiresAt = parseExpires(output);
                if ("ISSUED".equals(domain.getCertStatus())) {
                    if (!exists) {
                        updateCert(domain.getId(), "FAILED", null, "证书文件不存在，请重新签发");
                        alertService.raise("CERT_EXPIRY", "CRITICAL", "CUSTOM_DOMAIN", domain.getId(),
                                "自定义域名证书文件丢失: " + domain.getDomain(),
                                "证书文件不存在，请重新签发证书。",
                                "cert-expiry-domain-" + domain.getId());
                    } else {
                        if (expiresAt != null && !expiresAt.equals(domain.getCertExpiresAt())) {
                            domainMapper.update(null, new LambdaUpdateWrapper<CustomDomain>()
                                    .eq(CustomDomain::getId, domain.getId())
                                    .set(CustomDomain::getCertExpiresAt, expiresAt)
                                    .set(CustomDomain::getCertError, null)
                                    .set(CustomDomain::getUpdatedAt, now));
                        }
                        evaluateExpiryAlert(domain.getId(), domain.getDomain(),
                                expiresAt != null ? expiresAt : domain.getCertExpiresAt());
                    }
                } else if ("PENDING".equals(domain.getCertStatus())) {
                    if (exists) {
                        updateCert(domain.getId(), "ISSUED", expiresAt, null);
                        alertService.resolve("CERT_ISSUE_FAILED", "CUSTOM_DOMAIN", domain.getId());
                        evaluateExpiryAlert(domain.getId(), domain.getDomain(), expiresAt);
                    } else if (domain.getUpdatedAt() != null
                            && now - domain.getUpdatedAt() > PENDING_TIMEOUT_MS) {
                        updateCert(domain.getId(), "FAILED", null, "签发超时，请重试");
                        alertService.raise("CERT_ISSUE_FAILED", "WARNING", "CUSTOM_DOMAIN", domain.getId(),
                                "域名证书签发超时: " + domain.getDomain(),
                                "签发超时，请重新申请证书。", "cert-issue-failed-" + domain.getId());
                    }
                }
            } catch (Exception e) {
                log.warn("refresh certificate status failed: domain={}, error={}",
                        domain.getDomain(), e.getMessage());
            }
        }
    }

    public void clearDomainAlerts(Long domainId) {
        alertService.resolve("CERT_EXPIRY", "CUSTOM_DOMAIN", domainId);
        alertService.resolve("CERT_ISSUE_FAILED", "CUSTOM_DOMAIN", domainId);
    }

    private void evaluateExpiryAlert(Long domainId, String domain, Long expiresAt) {
        if (expiresAt == null) {
            return;
        }
        long remaining = expiresAt - System.currentTimeMillis();
        long daysLeft = remaining <= 0
                ? Math.floorDiv(remaining, 86_400_000L)
                : (remaining + 86_399_999L) / 86_400_000L;
        if (remaining <= 0) {
            alertService.raise("CERT_EXPIRY", "CRITICAL", "CUSTOM_DOMAIN", domainId,
                    "自定义域名证书已过期: " + domain,
                    "证书已过期，请立即重新签发。",
                    "cert-expiry-domain-" + domainId);
        } else if (daysLeft <= 30) {
            alertService.raise("CERT_EXPIRY", "WARNING", "CUSTOM_DOMAIN", domainId,
                    "自定义域名证书即将到期: " + domain,
                    "证书将在 " + daysLeft + " 天后到期。",
                    "cert-expiry-domain-" + domainId);
        } else {
            alertService.resolve("CERT_EXPIRY", "CUSTOM_DOMAIN", domainId);
        }
    }

    public HelperResult runHelper(String... args) {
        String helper = properties.getDomain().getCertHelper();
        List<String> command = new ArrayList<>();
        if (StringUtils.hasText(helper)) {
            for (String part : helper.trim().split("\\s+")) {
                if (!part.isBlank()) {
                    command.add(part);
                }
            }
        }
        if (command.isEmpty()) {
            throw new BizException(500, "未配置证书辅助脚本");
        }
        command.addAll(List.of(args));

        Path logFile = null;
        try {
            logFile = Files.createTempFile("frp-cert-", ".log");
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            builder.redirectOutput(logFile.toFile());
            Process process = builder.start();
            boolean finished = process.waitFor(
                    properties.getDomain().getCertHelperTimeoutMs(), TimeUnit.MILLISECONDS);
            String output = Files.readString(logFile, StandardCharsets.UTF_8).trim();
            if (!finished) {
                process.destroyForcibly();
                throw new BizException(500, "证书辅助脚本执行超时");
            }
            if (process.exitValue() != 0) {
                throw new BizException(500, StringUtils.hasText(output)
                        ? output : "证书辅助脚本执行失败（exit " + process.exitValue() + "）");
            }
            return new HelperResult(process.exitValue(), output);
        } catch (BizException e) {
            throw e;
        } catch (IOException e) {
            throw new BizException(500, "无法执行证书辅助脚本：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException(500, "证书辅助脚本执行被中断");
        } finally {
            if (logFile != null) {
                try {
                    Files.deleteIfExists(logFile);
                } catch (IOException ignored) {
                    // ignore
                }
            }
        }
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    public record HelperResult(int exitCode, String output) {
    }
}
