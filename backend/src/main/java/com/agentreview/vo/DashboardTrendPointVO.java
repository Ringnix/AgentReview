package com.agentreview.vo;

import java.time.LocalDate;

/**
 * 趋势数据点（FR-71）。
 */
public record DashboardTrendPointVO(LocalDate date, long taskCount, long issueCount) {
}
