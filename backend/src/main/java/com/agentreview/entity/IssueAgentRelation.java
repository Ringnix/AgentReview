package com.agentreview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 问题与 Agent 执行的关联，支持多来源追溯。
 */
@TableName("issue_agent_relation")
public class IssueAgentRelation {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long issueId;
    private Long agentExecutionId;
    private String rawIssueJson;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getIssueId() {
        return issueId;
    }

    public void setIssueId(Long issueId) {
        this.issueId = issueId;
    }

    public Long getAgentExecutionId() {
        return agentExecutionId;
    }

    public void setAgentExecutionId(Long agentExecutionId) {
        this.agentExecutionId = agentExecutionId;
    }

    public String getRawIssueJson() {
        return rawIssueJson;
    }

    public void setRawIssueJson(String rawIssueJson) {
        this.rawIssueJson = rawIssueJson;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
