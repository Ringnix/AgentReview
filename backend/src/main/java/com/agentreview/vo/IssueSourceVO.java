package com.agentreview.vo;

/**
 * 问题来源。
 *
 * @param agentName    提出该问题的 Agent
 * @param rawIssueJson 该 Agent 的原始输出片段，用于追溯
 */
public record IssueSourceVO(String agentName, String rawIssueJson) {
}
