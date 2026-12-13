package com.agentreview.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 注册请求。
 */
public record RegisterRequest(
        @NotBlank(message = "不能为空")
        @Size(min = 4, max = 20, message = "长度需在 4-20 字符之间")
        @Pattern(regexp = "^[A-Za-z0-9_]+$", message = "只能包含字母、数字和下划线")
        String username,

        @NotBlank(message = "不能为空")
        @Size(min = 8, max = 32, message = "长度需在 8-32 字符之间")
        String password,

        @Size(max = 100, message = "不能超过 100 字符")
        @Pattern(regexp = "^$|^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$", message = "邮箱格式不正确")
        String email,

        @Size(max = 50, message = "不能超过 50 字符")
        String displayName) {
}
