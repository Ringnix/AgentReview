package com.agentreview.dto;

/**
 * 项目列表查询。
 */
public class ProjectQuery extends PageQuery {

    private String keyword;

    public String getKeyword() {
        return keyword;
    }

    public void setKeyword(String keyword) {
        this.keyword = keyword;
    }
}
