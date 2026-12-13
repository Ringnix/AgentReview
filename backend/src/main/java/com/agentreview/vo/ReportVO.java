package com.agentreview.vo;

import java.time.LocalDateTime;

/**
 * 报告概览视图（FR-60）。
 */
public record ReportVO(Long taskId, String reviewMode, String conclusion, String summary,
                       String coverageNote, ReportStatistics statistics,
                       LocalDateTime generatedAt) {
}
