package com.agentreview.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import com.agentreview.config.JwtProperties;
import org.springframework.stereotype.Component;

/**
 * JWT 签发与解析。
 *
 * <p>底层使用成熟库 JJWT，不自行实现签名与校验算法。
 */
@Component
public class JwtTokenProvider {

    private final SecretKey key;
    private final long expireSeconds;

    public JwtTokenProvider(JwtProperties properties) {
        if (properties.secret() == null || properties.secret().isBlank()) {
            throw new IllegalStateException("缺少必需的环境变量：JWT_SECRET");
        }
        this.key = Keys.hmacShaKeyFor(properties.secret().getBytes(StandardCharsets.UTF_8));
        this.expireSeconds = Duration.ofHours(properties.expireHours()).toSeconds();
    }

    public String generateToken(Long userId, String username, String role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("username", username)
                .claim("role", role)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(expireSeconds)))
                .signWith(key)
                .compact();
    }

    public long getExpireSeconds() {
        return expireSeconds;
    }

    /**
     * 解析令牌。
     *
     * @return 解析结果
     * @throws ExpiredJwtException 令牌已过期
     * @throws JwtException        令牌无效
     */
    public LoginUser parseToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        return new LoginUser(
                Long.parseLong(claims.getSubject()),
                claims.get("username", String.class),
                claims.get("role", String.class));
    }
}
