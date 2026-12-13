package com.agentreview.security;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import com.agentreview.service.TokenBlacklistService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * JWT 认证过滤器。解析 Bearer 令牌并写入 SecurityContext。
 *
 * <p>解析失败不直接返回 401，而是交由后续的 AuthenticationEntryPoint 统一处理，
 * 以保证错误响应格式一致。
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);
    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtTokenProvider tokenProvider;
    private final TokenBlacklistService tokenBlacklistService;

    public JwtAuthenticationFilter(JwtTokenProvider tokenProvider,
                                   TokenBlacklistService tokenBlacklistService) {
        this.tokenProvider = tokenProvider;
        this.tokenBlacklistService = tokenBlacklistService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            String token = header.substring(BEARER_PREFIX.length()).trim();
            if (tokenBlacklistService.isRevoked(token)) {
                request.setAttribute("jwt_error", "TOKEN_INVALID");
                log.debug("令牌已注销");
            } else {
                try {
                    LoginUser loginUser = tokenProvider.parseToken(token);
                    var authorities = java.util.List.of(new SimpleGrantedAuthority("ROLE_" + loginUser.role()));
                    var authentication = new UsernamePasswordAuthenticationToken(loginUser, null, authorities);
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                } catch (ExpiredJwtException e) {
                    request.setAttribute("jwt_error", "TOKEN_EXPIRED");
                    log.debug("令牌已过期");
                } catch (JwtException | IllegalArgumentException e) {
                    request.setAttribute("jwt_error", "TOKEN_INVALID");
                    log.debug("令牌无效：{}", e.getMessage());
                }
            }
        }
        filterChain.doFilter(request, response);
    }
}
