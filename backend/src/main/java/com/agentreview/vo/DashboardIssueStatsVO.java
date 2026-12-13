package com.agentreview.vo;

import java.util.Map;

/**
 * 问题统计（FR-69）。
 *
 * <p>三个维度都补齐固定键（无数据时为 0），便于前端直接渲染图表。
 */
public record DashboardIssueStatsVO(Map<String, Long> bySeverity, Map<String, Long> byCategory,
                                    Map<String, Long> byStatus) {
}
