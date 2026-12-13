package com.agentreview.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.agentreview.config.JwtProperties;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JwtTokenProviderTest {

    private static final String SECRET = "dGVzdC1zZWNyZXQtZm9yLXVuaXQtdGVzdHMtb25seS0xMjM0NTY3ODkwYWJj";

    private JwtTokenProvider provider(long expireHours) {
        return new JwtTokenProvider(new JwtProperties(SECRET, expireHours));
    }

    @Test
    @DisplayName("签发的令牌可以正确解析出用户信息")
    void shouldParseGeneratedToken() {
        JwtTokenProvider provider = provider(24);

        String token = provider.generateToken(7L, "zhangsan", "USER");
        LoginUser user = provider.parseToken(token);

        assertThat(user.userId()).isEqualTo(7L);
        assertThat(user.username()).isEqualTo("zhangsan");
        assertThat(user.role()).isEqualTo("USER");
        assertThat(user.isAdmin()).isFalse();
    }

    @Test
    @DisplayName("管理员角色识别正确")
    void shouldIdentifyAdmin() {
        JwtTokenProvider provider = provider(24);

        LoginUser user = provider.parseToken(provider.generateToken(1L, "admin", "ADMIN"));

        assertThat(user.isAdmin()).isTrue();
    }

    @Test
    @DisplayName("被篡改的令牌解析失败")
    void shouldRejectTamperedToken() {
        JwtTokenProvider provider = provider(24);
        String token = provider.generateToken(1L, "zhangsan", "USER");
        String tampered = token.substring(0, token.length() - 3) + "abc";

        assertThatThrownBy(() -> provider.parseToken(tampered))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("使用其他密钥签发的令牌解析失败")
    void shouldRejectTokenSignedWithOtherSecret() {
        JwtTokenProvider issuer = provider(24);
        JwtTokenProvider verifier = new JwtTokenProvider(
                new JwtProperties("YW5vdGhlci1zZWNyZXQtZm9yLXVuaXQtdGVzdHMtb25seS0xMjM0NTY3ODk", 24));

        String token = issuer.generateToken(1L, "zhangsan", "USER");

        assertThatThrownBy(() -> verifier.parseToken(token))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("过期令牌抛出过期异常")
    void shouldRejectExpiredToken() throws InterruptedException {
        JwtTokenProvider provider = new JwtTokenProvider(new JwtProperties(SECRET, 0L));
        String token = provider.generateToken(1L, "zhangsan", "USER");
        Thread.sleep(1100L);

        assertThatThrownBy(() -> provider.parseToken(token))
                .isInstanceOf(ExpiredJwtException.class);
    }

    @Test
    @DisplayName("缺少密钥时启动失败并指出变量名")
    void shouldFailWhenSecretMissing() {
        assertThatThrownBy(() -> new JwtTokenProvider(new JwtProperties(null, 24)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    @DisplayName("空白密钥同样视为缺失")
    void shouldFailWhenSecretBlank() {
        assertThatThrownBy(() -> new JwtTokenProvider(new JwtProperties("   ", 24)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }

    @Test
    @DisplayName("过期秒数与配置一致")
    void shouldExposeExpireSeconds() {
        assertThat(provider(24).getExpireSeconds()).isEqualTo(86400L);
    }
}
