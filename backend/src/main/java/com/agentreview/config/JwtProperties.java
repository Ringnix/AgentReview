package com.agentreview.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * JWT 配置。密钥只来自环境变量 JWT_SECRET，配置文件不保存任何真实凭据。
 */
@ConfigurationProperties(prefix = "app.jwt")
public record JwtProperties(String secret, long expireHours) {
}
