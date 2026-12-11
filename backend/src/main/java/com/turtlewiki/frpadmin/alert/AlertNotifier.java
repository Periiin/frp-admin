package com.turtlewiki.frpadmin.alert;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

@Slf4j
@Component
@RequiredArgsConstructor
public class AlertNotifier {

    private final AlertSettingsService settingsService;
    private final AlertEventMapper eventMapper;
    private final ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Async("alertExecutor")
    public void notify(AlertEvent event) {
        NotificationResult result = dispatch(event, false);
        eventMapper.update(null, new LambdaUpdateWrapper<AlertEvent>()
                .eq(AlertEvent::getId, event.getId())
                .set(AlertEvent::getNotifyStatus, result.status())
                .set(AlertEvent::getNotifiedAt, System.currentTimeMillis()));
    }

    @Async("alertExecutor")
    public void notifyRecovered(AlertEvent event) {
        dispatch(event, true);
    }

    /**
     * 设置页的“发送测试通知”，同步返回每个渠道的结果。
     */
    public List<String> test() {
        AlertEvent event = new AlertEvent();
        event.setType("TEST");
        event.setLevel("INFO");
        event.setTargetType("SYSTEM");
        event.setTitle("测试通知");
        event.setMessage("这是一条来自 frp-admin 的测试通知");
        event.setCreatedAt(System.currentTimeMillis());
        return dispatch(event, false).details();
    }

    private NotificationResult dispatch(AlertEvent event, boolean recovered) {
        boolean attempted = false;
        boolean anySuccess = false;
        boolean anyFailure = false;
        List<String> details = new ArrayList<>();

        String webhookUrl = settingsService.getWebhookUrl();
        if (StringUtils.hasText(webhookUrl)) {
            attempted = true;
            boolean ok = sendWebhook(event, recovered);
            anySuccess |= ok;
            anyFailure |= !ok;
            details.add("Webhook: " + (ok ? "成功" : "失败"));
        } else {
            details.add("Webhook: 未配置");
        }

        if (settingsService.isEmailEnabled()) {
            attempted = true;
            boolean ok = sendEmail(event, recovered);
            anySuccess |= ok;
            anyFailure |= !ok;
            details.add("Email: " + (ok ? "成功" : "失败"));
        } else {
            details.add("Email: 未启用");
        }

        String status;
        if (!attempted) {
            status = "SKIPPED";
        } else if (anyFailure && anySuccess) {
            status = "PARTIAL";
        } else if (anyFailure) {
            status = "FAILED";
        } else {
            status = "SENT";
        }
        return new NotificationResult(status, details);
    }

    private boolean sendWebhook(AlertEvent event, boolean recovered) {
        try {
            String type = settingsService.getWebhookType();
            String url = settingsService.getWebhookUrl();
            String secret = settingsService.getWebhookSecret();
            if ("dingtalk".equals(type) && StringUtils.hasText(secret)) {
                url = signDingTalk(url, secret);
            }

            String body;
            if ("dingtalk".equals(type)) {
                body = objectMapper.writeValueAsString(Map.of(
                        "msgtype", "text",
                        "text", Map.of("content", content(event, recovered))));
            } else if ("wecom".equals(type)) {
                body = objectMapper.writeValueAsString(Map.of(
                        "msgtype", "markdown",
                        "markdown", Map.of("content", "**" + prefix(recovered) + "**\n"
                                + content(event, recovered))));
            } else {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("source", "frp-admin");
                payload.put("event", recovered ? "RECOVERED" : event.getType());
                payload.put("state", recovered ? "RECOVERED" : "OPEN");
                payload.put("level", event.getLevel());
                payload.put("title", event.getTitle());
                payload.put("message", recovered ? "该告警已关闭。" : event.getMessage());
                payload.put("targetType", event.getTargetType());
                payload.put("targetId", event.getTargetId());
                payload.put("time", System.currentTimeMillis());
                body = objectMapper.writeValueAsString(payload);
            }

            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("alert webhook returned HTTP {}", response.statusCode());
                return false;
            }
            String responseBody = response.body();
            if (StringUtils.hasText(responseBody)) {
                try {
                    JsonNode node = objectMapper.readTree(responseBody);
                    if (node.has("errcode") && node.get("errcode").asInt(0) != 0) {
                        log.warn("alert webhook errcode {}: {}", node.get("errcode").asInt(), responseBody);
                        return false;
                    }
                } catch (Exception ignored) {
                    // 非 JSON 响应视为成功
                }
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            log.warn("send alert webhook failed: {}", e.getMessage());
            return false;
        }
    }

    private boolean sendEmail(AlertEvent event, boolean recovered) {
        try {
            String host = settingsService.getEmailHost();
            String from = settingsService.getEmailFrom();
            String to = settingsService.getEmailTo();
            if (!StringUtils.hasText(host) || !StringUtils.hasText(from) || !StringUtils.hasText(to)) {
                return false;
            }
            String[] recipients = Arrays.stream(to.split("[,;\\s]+"))
                    .filter(StringUtils::hasText)
                    .toArray(String[]::new);
            if (recipients.length == 0) {
                return false;
            }

            JavaMailSenderImpl sender = new JavaMailSenderImpl();
            sender.setHost(host);
            sender.setPort(settingsService.getEmailPort());
            String username = settingsService.getEmailUsername();
            String password = settingsService.getEmailPassword();
            sender.setUsername(username);
            sender.setPassword(password);
            sender.setDefaultEncoding("UTF-8");

            Properties props = sender.getJavaMailProperties();
            props.put("mail.smtp.auth", String.valueOf(StringUtils.hasText(username)));
            props.put("mail.smtp.connectiontimeout", "5000");
            props.put("mail.smtp.timeout", "5000");
            props.put("mail.smtp.writetimeout", "5000");
            if (settingsService.isEmailSsl()) {
                props.put("mail.smtp.ssl.enable", "true");
            } else {
                props.put("mail.smtp.starttls.enable", "true");
            }

            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(recipients);
            message.setSubject("[frp-admin] " + (recovered ? "恢复: " : "告警: ") + event.getTitle());
            message.setText(content(event, recovered));
            sender.send(message);
            return true;
        } catch (Exception e) {
            log.warn("send alert email failed: {}", e.getMessage());
            return false;
        }
    }

    private String signDingTalk(String url, String secret) throws Exception {
        long timestamp = System.currentTimeMillis();
        String stringToSign = timestamp + "\n" + secret;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String sign = URLEncoder.encode(Base64.getEncoder()
                .encodeToString(mac.doFinal(stringToSign.getBytes(StandardCharsets.UTF_8))),
                StandardCharsets.UTF_8);
        return url + (url.contains("?") ? "&" : "?") + "timestamp=" + timestamp + "&sign=" + sign;
    }

    private String content(AlertEvent event, boolean recovered) {
        String message = recovered
                ? "该告警已关闭。"
                : (event.getMessage() == null ? "" : event.getMessage());
        return prefix(recovered) + event.getTitle() + "\n" + message;
    }

    private String prefix(boolean recovered) {
        return recovered ? "[恢复到正常] " : "[告警] ";
    }

    private record NotificationResult(String status, List<String> details) {
    }
}
