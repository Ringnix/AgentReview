package com.agentreview.service;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/**
 * 令牌失效列表（内存实现）。
 *
 * <p>第一版用于支撑"退出登录"。本地单实例部署场景下内存实现足够；
 * 多实例部署时需替换为 Redis，接口保持不变。
 */
@Service
public class TokenBlacklistService {

    private final Map<String, Instant> revoked = new ConcurrentHashMap<>();

    public void revoke(String token, Instant expiresAt) {
        if (token == null || token.isBlank()) {
            return;
        }
        revoked.put(token, expiresAt == null ? Instant.now().plusSeconds(86400) : expiresAt);
        purgeExpired();
    }

    public boolean isRevoked(String token) {
        if (token == null) {
            return false;
        }
        Instant expiresAt = revoked.get(token);
        if (expiresAt == null) {
            return false;
        }
        if (expiresAt.isBefore(Instant.now())) {
            revoked.remove(token);
            return false;
        }
        return true;
    }

    private void purgeExpired() {
        Instant now = Instant.now();
        revoked.entrySet().removeIf(e -> e.getValue().isBefore(now));
    }
}
