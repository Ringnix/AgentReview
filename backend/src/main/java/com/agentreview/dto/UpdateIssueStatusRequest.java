package com.agentreview.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 更新问题状态请求。
 *
 * @param status 取值 OPEN / CONFIRMED / FALSE_POSITIVE / FIXED，由服务端校验
 */
public record UpdateIssueStatusRequest(@NotBlank(message = "不能为空") String status) {
}
