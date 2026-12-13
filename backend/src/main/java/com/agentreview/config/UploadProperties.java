package com.agentreview.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 上传限制配置。对应详细设计 DP-06。
 */
@ConfigurationProperties(prefix = "app.upload")
public record UploadProperties(int maxFiles,
                               long maxFileSizeBytes,
                               long maxTotalSizeBytes,
                               long maxUncompressedSizeBytes,
                               int maxZipEntries) {
}
