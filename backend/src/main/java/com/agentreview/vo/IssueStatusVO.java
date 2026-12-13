package com.agentreview.vo;

import java.time.LocalDateTime;

/**
 * 问题状态更新结果。
 */
public record IssueStatusVO(Long issueId, String status, LocalDateTime statusUpdatedAt) {
}
