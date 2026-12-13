package com.agentreview.config;

import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Configuration;

/**
 * 启用 @ConfigurationProperties 记录绑定。
 */
@Configuration
@ConfigurationPropertiesScan("com.agentreview.config")
public class PropertiesConfig {
}
