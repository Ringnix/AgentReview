package com.agentreview.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AI 服务连接配置。共享密钥只来自环境变量 AI_SERVICE_SHARED_SECRET。
 */
@ConfigurationProperties(prefix = "app.ai-service")
public record AiServiceProperties(String baseUrl, String sharedSecret,
                                  long connectTimeoutMs, long readTimeoutMs) {
}
