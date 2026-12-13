package com.agentreview.vo;

/**
 * Agent 统计（FR-70）。
 *
 * @param successRate   成功次数 / 执行次数，保留两位小数
 * @param avgDurationMs 平均耗时，仅统计有耗时的执行记录；无数据时为 null
 * @param issueCount    该 Agent 作为来源的问题数（多来源问题按来源分别计数）
 */
public record DashboardAgentStatsVO(String agentName, long executionCount, double successRate,
                                    Long avgDurationMs, long issueCount) {
}
