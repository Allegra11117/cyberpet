package com.cyberpet.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * JWT 认证过滤器 —— 每次请求只执行一次。
 *
 * <p>从请求头 {@code Authorization: Bearer <token>} 中提取 JWT Token，
 * 解析出用户信息后注入 Spring Security 的 SecurityContext，
 * 使后续 Controller 能通过 {@code SecurityContextHolder} 获取当前用户。</p>
 *
 * <p>如果 Token 无效或缺失，不会抛出异常，
 * 后续由 Spring Security 的认证入口点统一处理 401 响应。</p>
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtUtil jwtUtil;

    /** 请求头名称 */
    private static final String AUTH_HEADER = "Authorization";

    /** Token 前缀 */
    private static final String BEARER_PREFIX = "Bearer ";

    public JwtAuthenticationFilter(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain)
            throws ServletException, IOException {

        String token = extractToken(request);

        if (token != null && jwtUtil.validateToken(token)) {
            // 解析用户信息
            Long userId = jwtUtil.getUserIdFromToken(token);

            // 构建认证对象（角色 ROLE_USER）
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(
                            userId,          // principal = 用户 ID
                            token,           // credentials = JWT Token
                            List.of(new SimpleGrantedAuthority("ROLE_USER"))
                    );

            // 补充请求详情
            authentication.setDetails(
                    new WebAuthenticationDetailsSource().buildDetails(request));

            // 设置到安全上下文
            SecurityContextHolder.getContext().setAuthentication(authentication);
        }

        filterChain.doFilter(request, response);
    }

    /**
     * 从请求头提取 Bearer Token。
     *
     * @param request HTTP 请求
     * @return Token 字符串，缺失时返回 null
     */
    private String extractToken(HttpServletRequest request) {
        String header = request.getHeader(AUTH_HEADER);
        if (StringUtils.hasText(header) && header.startsWith(BEARER_PREFIX)) {
            return header.substring(BEARER_PREFIX.length());
        }
        return null;
    }
}
