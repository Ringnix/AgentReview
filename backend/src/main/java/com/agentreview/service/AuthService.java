package com.agentreview.service;

import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.dto.ChangePasswordRequest;
import com.agentreview.dto.LoginRequest;
import com.agentreview.dto.RegisterRequest;
import com.agentreview.dto.UpdateProfileRequest;
import com.agentreview.entity.SysUser;
import com.agentreview.mapper.SysUserMapper;
import com.agentreview.security.JwtTokenProvider;
import com.agentreview.vo.LoginVO;
import com.agentreview.vo.UserVO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import java.time.LocalDateTime;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 认证与用户资料服务。
 */
@Service
public class AuthService {

    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider tokenProvider;
    private final TokenBlacklistService tokenBlacklistService;

    public AuthService(SysUserMapper userMapper,
                       PasswordEncoder passwordEncoder,
                       JwtTokenProvider tokenProvider,
                       TokenBlacklistService tokenBlacklistService) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.tokenProvider = tokenProvider;
        this.tokenBlacklistService = tokenBlacklistService;
    }

    @Transactional(rollbackFor = Exception.class)
    public UserVO register(RegisterRequest request) {
        Long existing = userMapper.selectCount(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, request.username()));
        if (existing != null && existing > 0) {
            throw new BizException(ErrorCode.USERNAME_EXISTS);
        }

        SysUser user = new SysUser();
        user.setUsername(request.username());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setEmail(blankToNull(request.email()));
        user.setDisplayName(blankToNull(request.displayName()));
        user.setRole("USER");
        user.setStatus("ACTIVE");
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.insert(user);

        return toVO(user);
    }

    public LoginVO login(LoginRequest request) {
        SysUser user = userMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, request.username()));

        // 不区分账号是否存在与密码错误，防止账号枚举
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BizException(ErrorCode.BAD_CREDENTIALS);
        }
        if (!"ACTIVE".equalsIgnoreCase(user.getStatus())) {
            throw new BizException(ErrorCode.FORBIDDEN, "账号已被禁用");
        }

        String token = tokenProvider.generateToken(user.getId(), user.getUsername(), user.getRole());
        return new LoginVO(token, tokenProvider.getExpireSeconds(), toVO(user));
    }

    public void logout(String token, Long userId) {
        if (token == null || token.isBlank()) {
            return;
        }
        tokenBlacklistService.revoke(token,
                java.time.Instant.now().plusSeconds(tokenProvider.getExpireSeconds()));
    }

    public UserVO currentUser(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return toVO(user);
    }

    @Transactional(rollbackFor = Exception.class)
    public UserVO updateProfile(Long userId, UpdateProfileRequest request) {
        SysUser user = requireUser(userId);
        user.setEmail(blankToNull(request.email()));
        user.setDisplayName(blankToNull(request.displayName()));
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);
        return toVO(user);
    }

    @Transactional(rollbackFor = Exception.class)
    public void changePassword(Long userId, ChangePasswordRequest request) {
        SysUser user = requireUser(userId);
        if (!passwordEncoder.matches(request.oldPassword(), user.getPasswordHash())) {
            throw new BizException(ErrorCode.BAD_CREDENTIALS, "原密码错误");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setUpdatedAt(LocalDateTime.now());
        userMapper.updateById(user);
    }

    private SysUser requireUser(Long userId) {
        SysUser user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }
        return user;
    }

    private UserVO toVO(SysUser user) {
        return new UserVO(user.getId(), user.getUsername(), user.getEmail(), user.getDisplayName(),
                user.getRole(), user.getCreatedAt());
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
