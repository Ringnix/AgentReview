package com.agentreview.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TokenBlacklistServiceTest {

    private final TokenBlacklistService service = new TokenBlacklistService();

    @Test
    @DisplayName("未注销的令牌不生效")
    void shouldNotRevokeUnknownToken() {
        assertThat(service.isRevoked("unknown")).isFalse();
    }

    @Test
    @DisplayName("注销后的令牌生效")
    void shouldRevokeToken() {
        service.revoke("token-1", Instant.now().plusSeconds(60));

        assertThat(service.isRevoked("token-1")).isTrue();
    }

    @Test
    @DisplayName("已过期的注销记录自动失效")
    void shouldExpireRevocation() {
        service.revoke("token-2", Instant.now().minusSeconds(1));

        assertThat(service.isRevoked("token-2")).isFalse();
    }

    @Test
    @DisplayName("空令牌不产生记录")
    void shouldIgnoreBlankToken() {
        service.revoke(null, Instant.now().plusSeconds(60));
        service.revoke("  ", Instant.now().plusSeconds(60));

        assertThat(service.isRevoked(null)).isFalse();
        assertThat(service.isRevoked("  ")).isFalse();
    }

    @Test
    @DisplayName("注销记录互不影响")
    void shouldKeepOtherTokens() {
        service.revoke("token-a", Instant.now().plusSeconds(60));

        assertThat(service.isRevoked("token-a")).isTrue();
        assertThat(service.isRevoked("token-b")).isFalse();
    }
}
