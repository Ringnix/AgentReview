package com.agentreview.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 任务执行配置。
 *
 * @param autoSubmit 是否在创建任务后自动异步提交执行；测试中关闭以获得确定性
 */
@ConfigurationProperties(prefix = "app.task")
public record TaskProperties(boolean autoSubmit) {
}
