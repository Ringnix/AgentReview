package com.agentreview.vo;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 任务详情视图。
 */
public record TaskDetailVO(Long taskId, Long projectId, Long submissionId, String reviewMode,
                           String status, String scopeType, List<String> enabledAgents,
                           Integer totalFiles, Integer issueCount, String errorCode,
                           String errorMessage, LocalDateTime startedAt, LocalDateTime finishedAt,
                           Long durationMs, LocalDateTime createdAt,
                           List<AgentStatusVO> agents, String coverageNote) {
}
