package com.cyberpet.aop;

import com.cyberpet.annotation.RateLimit;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * Redis 滑动窗口限流 AOP 切面。
 *
 * <p>拦截标注了 {@link RateLimit} 注解的方法，
 * 使用 Redis Lua 脚本实现按用户维度的滑动窗口计数。
 * 用户身份通过 Header {@code X-User-Id} 或 IP 兜底识别。</p>
 *
 * <p>Lua 脚本逻辑：
 * <ol>
 *   <li>移除窗口外（过期）的记录</li>
 *   <li>统计当前窗口内请求数</li>
 *   <li>若未超限，记录本次请求并设置 TTL</li>
 *   <li>若超限，返回剩余等待秒数</li>
 * </ol>
 */
@Aspect
@Component
public class RateLimitAspect {

    private final StringRedisTemplate redisTemplate;

    /**
     * 滑动窗口 Lua 脚本：
     * KEYS[1] = rate limit key（如 "rate:text-chat:userId:123"）
     * ARGV[1] = 窗口大小（秒）
     * ARGV[2] = 当前时间戳（毫秒）
     * ARGV[3] = 限制次数
     *
     * 返回：{allowed, remaining, resetSeconds}
     *   allowed=1 表示放行，allowed=0 表示拦截
     */
    @SuppressWarnings("rawtypes")
    private static final RedisScript<List> SLIDING_WINDOW_SCRIPT = RedisScript.of("""
            local key = KEYS[1]
            local window = tonumber(ARGV[1])
            local now = tonumber(ARGV[2])
            local limit = tonumber(ARGV[3])
            local windowStart = now - window * 1000

            -- 移除窗口外的旧记录
            redis.call('ZREMRANGEBYSCORE', key, 0, windowStart)

            -- 统计当前窗口内请求数
            local count = redis.call('ZCARD', key)

            if count < limit then
                -- 放行：添加当前请求时间戳
                redis.call('ZADD', key, now, now)
                redis.call('EXPIRE', key, window + 1)
                return {1, limit - count - 1, 0}
            else
                -- 拦截：计算最早记录过期时间
                local oldest = redis.call('ZRANGE', key, 0, 0, 'WITHSCORES')
                local resetAt = tonumber(oldest[2]) + window * 1000
                local waitSeconds = math.ceil((resetAt - now) / 1000)
                if waitSeconds < 1 then waitSeconds = 1 end
                return {0, 0, waitSeconds}
            end
            """);

    public RateLimitAspect(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 环绕通知：在目标方法执行前检查限流。
     */
    @Around("@annotation(com.cyberpet.annotation.RateLimit)")
    public Object around(ProceedingJoinPoint joinPoint) throws Throwable {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        RateLimit rateLimit = method.getAnnotation(RateLimit.class);

        String userId = resolveUserId();
        String redisKey = "rate:" + rateLimit.key() + ":userId:" + userId;

        long now = Instant.now().toEpochMilli();

        @SuppressWarnings("unchecked")
        List<Long> result;
        try {
            result = redisTemplate.execute(
                    SLIDING_WINDOW_SCRIPT,
                    Collections.singletonList(redisKey),
                    String.valueOf(rateLimit.windowSeconds()),
                    String.valueOf(now),
                    String.valueOf(rateLimit.limit())
            );
        } catch (Exception e) {
            // Redis 不可用时降级放行：限流是辅助功能，不能拖垮核心业务
            System.err.println("[RateLimit] Redis 异常，降级放行 (" + rateLimit.key() + "): " + e.getMessage());
            return joinPoint.proceed();
        }

        if (result == null || result.isEmpty()) {
            // Redis 异常，降级放行
            return joinPoint.proceed();
        }

        long allowed = result.get(0);
        long remaining = result.get(1);
        long waitSeconds = result.get(2);

        if (allowed == 1) {
            // 放行
            return joinPoint.proceed();
        } else {
            // 拦截：返回 429 Too Many Requests
            ServletRequestAttributes attrs =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                var response = attrs.getResponse();
                if (response != null) {
                    response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
                    response.setContentType("application/json;charset=UTF-8");
                    response.setHeader("X-RateLimit-Remaining", String.valueOf(remaining));
                    response.setHeader("X-RateLimit-Reset", String.valueOf(waitSeconds));
                    response.setHeader("Retry-After", String.valueOf(waitSeconds));
                    String body = String.format(
                            "{\"error\":\"%s\",\"retryAfter\":%d}",
                            rateLimit.message(), waitSeconds);
                    response.getWriter().write(body);
                    response.getWriter().flush();
                }
            }
            return null;
        }
    }

    /**
     * 解析当前请求的用户 ID。
     * 优先取 Header {@code X-User-Id}，其次用客户端 IP 兜底。
     */
    private String resolveUserId() {
        ServletRequestAttributes attrs =
                (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) {
            return "unknown";
        }
        HttpServletRequest request = attrs.getRequest();

        // 优先从 Header 取 userId
        String userId = request.getHeader("X-User-Id");
        if (userId != null && !userId.isBlank()) {
            return userId;
        }

        // 兜底用 IP
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isBlank()) {
            ip = request.getHeader("X-Real-IP");
        }
        if (ip == null || ip.isBlank()) {
            ip = request.getRemoteAddr();
        }
        return ip != null ? ip : "unknown";
    }
}
