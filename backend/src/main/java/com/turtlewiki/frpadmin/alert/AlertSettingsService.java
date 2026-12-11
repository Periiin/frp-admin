package com.turtlewiki.frpadmin.alert;

import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.crypto.CryptoService;
import com.turtlewiki.frpadmin.settings.SettingsService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class AlertSettingsService {

    public static final String SECRET_MASK = "******";
    private static final String ENC_PREFIX = "enc:";
    private static final Set<String> WEBHOOK_TYPES = Set.of("generic", "dingtalk", "wecom");

    private final SettingsService settingsService;
    private final CryptoService cryptoService;

    public AlertSettingsDtos.Response get() {
        return new AlertSettingsDtos.Response(
                settingsService.getBoolean(SettingsService.ALERT_ENABLED, false),
                settingsService.getBoolean(SettingsService.ALERT_NODE_OFFLINE, true),
                settingsService.getBoolean(SettingsService.ALERT_TUNNEL_OFFLINE, true),
                settingsService.getInt(SettingsService.ALERT_TRAFFIC_THRESHOLD_MB, 0),
                settingsService.get(SettingsService.ALERT_WEBHOOK_URL, ""),
                settingsService.get(SettingsService.ALERT_WEBHOOK_TYPE, "generic"),
                mask(getWebhookSecret()),
                settingsService.getBoolean(SettingsService.ALERT_EMAIL_ENABLED, false),
                settingsService.get(SettingsService.ALERT_EMAIL_HOST, ""),
                settingsService.getInt(SettingsService.ALERT_EMAIL_PORT, 465),
                settingsService.get(SettingsService.ALERT_EMAIL_USERNAME, ""),
                mask(getEmailPassword()),
                settingsService.get(SettingsService.ALERT_EMAIL_FROM, ""),
                settingsService.get(SettingsService.ALERT_EMAIL_TO, ""),
                settingsService.getBoolean(SettingsService.ALERT_EMAIL_SSL, true));
    }

    public void update(AlertSettingsDtos.Request request) {
        String webhookType = StringUtils.hasText(request.webhookType())
                ? request.webhookType().trim().toLowerCase() : "generic";
        if (!WEBHOOK_TYPES.contains(webhookType)) {
            throw new BizException("Webhook 类型只能是 generic、dingtalk 或 wecom");
        }
        if (request.trafficThresholdMb() < 0) {
            throw new BizException("流量阈值不能为负");
        }
        if (request.emailPort() < 1 || request.emailPort() > 65535) {
            throw new BizException("SMTP 端口必须在 1-65535 之间");
        }
        if (request.emailEnabled()) {
            if (!StringUtils.hasText(request.emailHost())
                    || !StringUtils.hasText(request.emailFrom())
                    || !StringUtils.hasText(request.emailTo())) {
                throw new BizException("启用邮件通知时需填写 SMTP 主机、发件人和收件人");
            }
        }

        Map<String, String> values = new LinkedHashMap<>();
        values.put(SettingsService.ALERT_ENABLED, String.valueOf(request.enabled()));
        values.put(SettingsService.ALERT_NODE_OFFLINE, String.valueOf(request.nodeOffline()));
        values.put(SettingsService.ALERT_TUNNEL_OFFLINE, String.valueOf(request.tunnelOffline()));
        values.put(SettingsService.ALERT_TRAFFIC_THRESHOLD_MB, String.valueOf(request.trafficThresholdMb()));
        values.put(SettingsService.ALERT_WEBHOOK_URL, trimToEmpty(request.webhookUrl()));
        values.put(SettingsService.ALERT_WEBHOOK_TYPE, webhookType);
        values.put(SettingsService.ALERT_EMAIL_ENABLED, String.valueOf(request.emailEnabled()));
        values.put(SettingsService.ALERT_EMAIL_HOST, trimToEmpty(request.emailHost()));
        values.put(SettingsService.ALERT_EMAIL_PORT, String.valueOf(request.emailPort()));
        values.put(SettingsService.ALERT_EMAIL_USERNAME, trimToEmpty(request.emailUsername()));
        values.put(SettingsService.ALERT_EMAIL_FROM, trimToEmpty(request.emailFrom()));
        values.put(SettingsService.ALERT_EMAIL_TO, trimToEmpty(request.emailTo()));
        values.put(SettingsService.ALERT_EMAIL_SSL, String.valueOf(request.emailSsl()));

        if (shouldUpdateSecret(request.webhookSecret())) {
            values.put(SettingsService.ALERT_WEBHOOK_SECRET,
                    ENC_PREFIX + cryptoService.encrypt(request.webhookSecret().trim()));
        }
        if (shouldUpdateSecret(request.emailPassword())) {
            values.put(SettingsService.ALERT_EMAIL_PASSWORD,
                    ENC_PREFIX + cryptoService.encrypt(request.emailPassword()));
        }
        settingsService.update(values);
    }

    public String getWebhookSecret() {
        return decrypt(settingsService.get(SettingsService.ALERT_WEBHOOK_SECRET, ""));
    }

    public String getEmailPassword() {
        return decrypt(settingsService.get(SettingsService.ALERT_EMAIL_PASSWORD, ""));
    }

    public String getWebhookUrl() {
        return settingsService.get(SettingsService.ALERT_WEBHOOK_URL, "");
    }

    public String getWebhookType() {
        return settingsService.get(SettingsService.ALERT_WEBHOOK_TYPE, "generic");
    }

    public boolean isEmailEnabled() {
        return settingsService.getBoolean(SettingsService.ALERT_EMAIL_ENABLED, false);
    }

    public String getEmailHost() {
        return settingsService.get(SettingsService.ALERT_EMAIL_HOST, "");
    }

    public int getEmailPort() {
        return settingsService.getInt(SettingsService.ALERT_EMAIL_PORT, 465);
    }

    public String getEmailUsername() {
        return settingsService.get(SettingsService.ALERT_EMAIL_USERNAME, "");
    }

    public String getEmailFrom() {
        return settingsService.get(SettingsService.ALERT_EMAIL_FROM, "");
    }

    public String getEmailTo() {
        return settingsService.get(SettingsService.ALERT_EMAIL_TO, "");
    }

    public boolean isEmailSsl() {
        return settingsService.getBoolean(SettingsService.ALERT_EMAIL_SSL, true);
    }

    private boolean shouldUpdateSecret(String value) {
        return StringUtils.hasText(value) && !SECRET_MASK.equals(value);
    }

    private String decrypt(String stored) {
        if (!StringUtils.hasText(stored)) {
            return "";
        }
        if (!stored.startsWith(ENC_PREFIX)) {
            return stored;
        }
        try {
            return cryptoService.decrypt(stored.substring(ENC_PREFIX.length()));
        } catch (Exception e) {
            log.warn("decrypt alert secret failed: {}", e.getMessage());
            return "";
        }
    }

    private String mask(String secret) {
        return StringUtils.hasText(secret) ? SECRET_MASK : "";
    }

    private String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
