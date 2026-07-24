package com.cyberpet.annotation;

import java.lang.annotation.*;

/**
 * Redis 限流注解。
 *
 * <p>标注在 Controller 方法上，基于 Redis 滑动窗口实现按用户维度的
 * 访问频率限制。</p>
 *
 * <p>示例：
 * <pre>{@code
 * @RateLimit(key = "text-chat", limit = 20, windowSeconds = 60)
 * public SseEmitter textChat(...) { ... }
 * }</pre>
 * 表示在 60 秒窗口内每个用户最多调用 20 次。</p>
 *
 * @author cyberpet
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RateLimit {

    /**
     * 限流键前缀，用于区分不同接口。
     */
    String key() default "default";

    /**
     * 时间窗口内允许的最大请求次数。
     */
    int limit() default 20;

    /**
     * 时间窗口大小（秒）。
     */
    int windowSeconds() default 60;

    /**
     * 超过限制时返回的提示信息。
     */
    String message() default "请求太频繁了，请稍后再试喵~";
}
