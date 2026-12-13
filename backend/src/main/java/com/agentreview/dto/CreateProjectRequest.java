package com.agentreview.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建项目请求。
 */
public record CreateProjectRequest(
        @NotBlank(message = "不能为空")
        @Size(min = 1, max = 100, message = "长度需在 1-100 字符之间")
        String name,

        @Size(max = 500, message = "不能超过 500 字符")
        String description,

        @Size(max = 255, message = "不能超过 255 字符")
        String repoUrl,

        @Size(max = 100, message = "不能超过 100 字符")
        String branch) {
}
