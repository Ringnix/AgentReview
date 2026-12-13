package com.agentreview.vo;

/**
 * 登录结果。
 */
public record LoginVO(String token, long expiresIn, UserVO user) {
}
