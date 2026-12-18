package com.agentreview.vo;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.Map;

/**
 * 报告统计。
 *
 * <p>由 {@code review_report.statistics_json} 解析而来，字段与融合阶段写入的结构一致。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ReportStatistics(int total, Map<String, Integer> bySeverity,
                               Map<String, Integer> byCategory, Map<String, Integer> byAgent,
                               Map<String, Integer> byLanguage, Integer submittedFiles, Integer reviewedFiles) {
}
