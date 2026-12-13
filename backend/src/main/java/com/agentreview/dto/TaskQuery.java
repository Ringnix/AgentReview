package com.agentreview.dto;

/**
 * 任务列表查询。
 */
public class TaskQuery extends PageQuery {

    private Long projectId;
    private String status;
    private String reviewMode;

    public Long getProjectId() {
        return projectId;
    }

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getReviewMode() {
        return reviewMode;
    }

    public void setReviewMode(String reviewMode) {
        this.reviewMode = reviewMode;
    }
}
