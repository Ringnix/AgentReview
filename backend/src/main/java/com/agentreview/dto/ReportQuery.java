package com.agentreview.dto;

import java.time.LocalDate;

/**
 * 报告查询条件（FR-62、FR-65）。
 *
 * <p>{@code from}、{@code to} 按报告生成日期过滤，含端点当天。
 */
public class ReportQuery extends PageQuery {

    private Long projectId;
    private Long taskId;
    private LocalDate from;
    private LocalDate to;

    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    public Long getTaskId() {
        return taskId;
    }

    public void setTaskId(Long taskId) {
        this.taskId = taskId;
    }

    public LocalDate getFrom() {
        return from;
    }

    public void setFrom(LocalDate from) {
        this.from = from;
    }

    public LocalDate getTo() {
        return to;
    }

    public void setTo(LocalDate to) {
        this.to = to;
    }
}
