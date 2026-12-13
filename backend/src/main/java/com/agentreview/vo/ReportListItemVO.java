package com.agentreview.vo;

import java.time.LocalDateTime;

/**
 * 报告列表项视图，用于历史报告查询。
 */
public record ReportListItemVO(Long reportId, Long taskId, Long projectId, String projectName,
                               String reviewMode, String conclusion, String summary,
                               Integer issueCount, LocalDateTime generatedAt) {
}
