package com.agentreview.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * 分页查询基类。current 从 1 开始，pageSize 上限与 MyBatis-Plus 分页插件一致。
 */
public class PageQuery {

    @NotNull(message = "不能为空")
    @Min(value = 1, message = "必须大于等于 1")
    private Long current = 1L;

    @NotNull(message = "不能为空")
    @Min(value = 1, message = "必须大于等于 1")
    @Max(value = 100, message = "不能超过 100")
    private Long pageSize = 20L;

    public Long getCurrent() {
        return current;
    }

    public void setCurrent(Long current) {
        this.current = current;
    }

    public Long getPageSize() {
        return pageSize;
    }

    public void setPageSize(Long pageSize) {
        this.pageSize = pageSize;
    }
}
