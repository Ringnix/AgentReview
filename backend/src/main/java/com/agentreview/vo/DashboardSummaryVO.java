package com.agentreview.vo;

import java.util.List;

/**
 * 首页概览（FR-67）。
 */
public record DashboardSummaryVO(long projectCount, long taskCount, long issueCount,
                                 List<TaskVO> recentTasks) {
}
