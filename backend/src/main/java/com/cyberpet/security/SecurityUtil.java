package com.cyberpet.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Spring Security 上下文工具类。
 *
 * <p>从 SecurityContextHolder 中获取当前登录用户的信息，
 * 提供静态辅助方法供 Controller 层直接调用。</p>
 */
@Component
public class SecurityUtil {

    /** 默认用户 ID（未认证场景的兜底值） */
    public static final long DEFAULT_USER_ID = 1L;

    /**
     * 从 SecurityContext 获取当前登录用户的 ID。
     *
     * @return 用户 ID，未认证时返回默认值 1
     */
    public static Long getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Long) {
            return (Long) auth.getPrincipal();
        }
        return DEFAULT_USER_ID;
    }

    /**
     * 判断当前请求是否已认证。
     *
     * @return true 表示用户已登录
     */
    public static boolean isAuthenticated() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.isAuthenticated()
                && !"anonymousUser".equals(auth.getPrincipal());
    }
}
