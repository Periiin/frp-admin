package com.turtlewiki.frpadmin.client;

import com.turtlewiki.frpadmin.common.BizException;
import com.turtlewiki.frpadmin.crypto.CryptoService;
import com.turtlewiki.frpadmin.settings.SettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Service
@RequiredArgsConstructor
public class InstallTokenService {

    private static final int MAX_USES = 5;

    private final SettingsService settingsService;
    private final Map<String, TokenEntry> tokens = new ConcurrentHashMap<>();

    public TokenInfo create(Long clientId, Long userId) {
        String token = CryptoService.randomToken();
        int ttlSeconds = settingsService.getInt(SettingsService.INSTALL_TOKEN_TTL_SECONDS, 600);
        long expiresAt = System.currentTimeMillis() + ttlSeconds * 1000L;
        tokens.put(token, new TokenEntry(clientId, userId, expiresAt, new AtomicInteger(MAX_USES)));
        return new TokenInfo(token, expiresAt);
    }

    public TokenEntry resolve(String token) {
        if (token == null || token.isBlank()) {
            throw new BizException(400, "缺少安装 token");
        }
        TokenEntry entry = tokens.get(token);
        if (entry == null) {
            throw new BizException(400, "安装 token 无效或已过期");
        }
        if (entry.expiresAt() < System.currentTimeMillis()) {
            tokens.remove(token);
            throw new BizException(400, "安装 token 已过期，请重新生成");
        }
        if (entry.remaining().get() <= 0) {
            tokens.remove(token);
            throw new BizException(400, "安装 token 已用完，请重新生成");
        }
        return entry;
    }

    public void markUsed(String token) {
        TokenEntry entry = tokens.get(token);
        if (entry == null) {
            return;
        }
        synchronized (entry) {
            if (entry.remaining().decrementAndGet() <= 0) {
                tokens.remove(token);
            }
        }
    }

    @Scheduled(fixedDelay = 300_000)
    public void cleanup() {
        long now = System.currentTimeMillis();
        tokens.entrySet().removeIf(entry ->
                entry.getValue().expiresAt() < now || entry.getValue().remaining().get() <= 0);
    }

    public record TokenInfo(String token, long expiresAt) {
    }

    public record TokenEntry(Long clientId, Long userId, long expiresAt, AtomicInteger remaining) {
    }
}
