package com.agentreview.dto;

/**
 * 问题列表查询条件。
 *
 * <p>筛选值不区分大小写，服务端统一转大写后校验；非法取值返回 40001。
 * {@code filePath} 为包含匹配，便于按目录或文件名片段筛选。
 */
public class IssueQuery extends PageQuery {

    private String severity;
    private String category;
    private String status;
    private String filePath;
    private String keyword;

    public String getKeyword() {
        return keyword;
    }

    public void setKeyword(String keyword) {
        this.keyword = keyword;
    }

    public String getSeverity() {
        return severity;
    }

    public void setSeverity(String severity) {
        this.severity = severity;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }
}
