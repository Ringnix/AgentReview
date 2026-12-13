package com.agentreview.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 修改个人资料请求。
 */
public record UpdateProfileRequest(
        @Size(max = 100, message = "不能超过 100 字符")
        @Pattern(regexp = "^$|^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$", message = "邮箱格式不正确")
        String email,

        @Size(max = 50, message = "不能超过 50 字符")
        String displayName) {
}
