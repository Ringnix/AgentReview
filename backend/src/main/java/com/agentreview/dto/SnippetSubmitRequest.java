package com.agentreview.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 提交代码片段请求。
 */
public record SnippetSubmitRequest(
        @NotNull(message = "不能为空") Long projectId,

        @NotBlank(message = "不能为空")
        @Size(max = 255, message = "不能超过 255 字符")
        String fileName,

        @NotBlank(message = "不能为空")
        @Size(max = 262144, message = "代码片段不能超过 256 KB")
        String code) {
}
