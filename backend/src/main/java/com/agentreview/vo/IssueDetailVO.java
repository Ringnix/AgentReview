package com.agentreview.vo;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 问题详情视图。
 *
 * @param conflictFlag 0 无分歧，1 存在 Agent 分歧
 */
public record IssueDetailVO(Long issueId, Long taskId, String filePath, Integer startLine,
                            Integer endLine, String category, String severity, String title,
                            String description, String evidence, String suggestion,
                            BigDecimal confidence, String status, String verifyFlag,
                            Integer conflictFlag, String ruleId, List<IssueSourceVO> sources,
                            LocalDateTime createdAt, LocalDateTime statusUpdatedAt) {
}
