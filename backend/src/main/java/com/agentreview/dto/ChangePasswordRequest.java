package com.agentreview.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 修改密码请求。
 */
public record ChangePasswordRequest(
        @NotBlank(message = "不能为空") String oldPassword,
        @NotBlank(message = "不能为空")
        @Size(min = 8, max = 32, message = "长度需在 8-32 字符之间")
        String newPassword) {
}
