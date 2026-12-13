package com.agentreview.vo;

import java.util.Map;

/**
 * 任务统计（FR-68）。
 *
 * @param byMode 键固定包含 RULE 与 AI，无数据时为 0
 */
public record DashboardTaskStatsVO(long total, long successCount, long failedCount,
                                   Map<String, Long> byMode) {
}
