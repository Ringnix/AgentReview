package com.agentreview.vo;

import java.time.LocalDateTime;

/**
 * 任务执行日志视图。
 */
public record TaskLogVO(String stage, String level, String agentName, String message,
                        LocalDateTime createdAt) {
}
