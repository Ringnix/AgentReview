package com.agentreview.controller;

import com.agentreview.common.Result;
import com.agentreview.dto.ChangePasswordRequest;
import com.agentreview.dto.LoginRequest;
import com.agentreview.dto.RegisterRequest;
import com.agentreview.dto.UpdateProfileRequest;
import com.agentreview.security.CurrentUser;
import com.agentreview.security.LoginUser;
import com.agentreview.service.AuthService;
import com.agentreview.vo.LoginVO;
import com.agentreview.vo.UserVO;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证与用户资料接口。
 */
@RestController
@RequestMapping("/api")
public class AuthController {

    private static final String BEARER_PREFIX = "Bearer ";

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/auth/register")
    public Result<UserVO> register(@Valid @RequestBody RegisterRequest request) {
        return Result.ok(authService.register(request));
    }

    @PostMapping("/auth/login")
    public Result<LoginVO> login(@Valid @RequestBody LoginRequest request) {
        return Result.ok(authService.login(request));
    }

    @PostMapping("/auth/logout")
    public Result<Void> logout(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
                               @CurrentUser LoginUser loginUser) {
        String token = extractToken(authorization);
        authService.logout(token, loginUser.userId());
        return Result.ok();
    }

    @GetMapping("/users/me")
    public Result<UserVO> me(@CurrentUser LoginUser loginUser) {
        return Result.ok(authService.currentUser(loginUser.userId()));
    }

    @PutMapping("/users/me")
    public Result<UserVO> updateProfile(@CurrentUser LoginUser loginUser,
                                        @Valid @RequestBody UpdateProfileRequest request) {
        return Result.ok(authService.updateProfile(loginUser.userId(), request));
    }

    @PutMapping("/users/me/password")
    public Result<Void> changePassword(@CurrentUser LoginUser loginUser,
                                       @Valid @RequestBody ChangePasswordRequest request) {
        authService.changePassword(loginUser.userId(), request);
        return Result.ok();
    }

    private String extractToken(String authorization) {
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)) {
            return null;
        }
        return authorization.substring(BEARER_PREFIX.length()).trim();
    }
}
