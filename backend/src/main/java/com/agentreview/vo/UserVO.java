package com.agentreview.vo;

import java.time.LocalDateTime;

/**
 * 用户信息视图。不含密码哈希。
 */
public record UserVO(Long userId, String username, String email, String displayName,
                     String role, LocalDateTime createdAt) {
}
