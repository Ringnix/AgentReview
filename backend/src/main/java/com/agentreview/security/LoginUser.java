package com.agentreview.security;

/**
 * 登录用户上下文。由 JWT 过滤器解析后放入 SecurityContext。
 */
public record LoginUser(Long userId, String username, String role) {

    public boolean isAdmin() {
        return "ADMIN".equalsIgnoreCase(role);
    }
}
