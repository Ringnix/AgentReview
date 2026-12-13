package com.agentreview.vo;

/**
 * Agent 执行状态视图。
 */
public record AgentStatusVO(String agentName, String agentType, String detectorType,
                            String status, Integer attemptCount, Long durationMs,
                            String errorCode, String errorMessage) {
}
