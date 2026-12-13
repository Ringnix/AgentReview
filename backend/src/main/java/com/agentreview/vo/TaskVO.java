package com.agentreview.vo;

import java.time.LocalDateTime;

/**
 * 任务列表项视图。
 */
public record TaskVO(Long taskId, Long projectId, String projectName, String reviewMode,
                     String status, Integer issueCount, Long durationMs,
                     LocalDateTime createdAt, LocalDateTime finishedAt) {
}
