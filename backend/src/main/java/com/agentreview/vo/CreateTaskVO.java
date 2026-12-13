package com.agentreview.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 创建任务结果。
 */
public record CreateTaskVO(Long taskId, String status, String reviewMode,
                           List<String> enabledAgents, LocalDateTime createdAt) {
}
