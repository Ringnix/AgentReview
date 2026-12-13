package com.agentreview.vo;

import java.math.BigDecimal;
import java.util.List;

/**
 * 问题列表项视图。
 *
 * @param conflictFlag 0 无分歧，1 存在 Agent 分歧
 */
public record IssueVO(Long issueId, String filePath, Integer startLine, Integer endLine,
                      String category, String severity, String title, BigDecimal confidence,
                      String status, String verifyFlag, Integer conflictFlag, String ruleId,
                      List<String> sourceAgents) {
}
