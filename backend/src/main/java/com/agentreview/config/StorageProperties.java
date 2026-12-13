package com.agentreview.config;

import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 上传文件存储配置。根目录来自环境变量 STORAGE_ROOT。
 */
@ConfigurationProperties(prefix = "app.storage")
public record StorageProperties(String root) {

    public Path rootPath() {
        return Path.of(root).toAbsolutePath().normalize();
    }
}
