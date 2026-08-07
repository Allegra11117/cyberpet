package com.cyberpet.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Map;

/**
 * JWT 工具类 —— Token 的生成、解析与校验。
 *
 * <p>使用 HMAC-SHA256 签名算法，密钥通过配置文件注入。
 * Token 中包含 userId、username 等自定义声明，过期时间默认 7 天。</p>
 *
 * <p>典型用法：
 * <pre>{@code
 *   String token = jwtUtil.generateToken(1L, "alice");
 *   Long userId  = jwtUtil.getUserIdFromToken(token);
 * }</pre>
 */
@Component
public class JwtUtil {

    @Value("${jwt.secret:CyberPet-2024-Secret-Key-For-JWT-Token-Generation-Must-Be-256-Bits-Long!}")
    private String secret;

    /** Token 有效期（毫秒），默认 7 天 */
    @Value("${jwt.expiration:604800000}")
    private long expiration;

    /** 获取签名密钥 */
    private SecretKey getSigningKey() {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        // 确保密钥长度 >= 256 bits（HS256 最低要求）
        if (keyBytes.length < 32) {
            throw new IllegalStateException("JWT 密钥长度不足 32 字节，请修改 jwt.secret 配置");
        }
        return Keys.hmacShaKeyFor(keyBytes);
    }

    // ==================== Token 生成 ====================

    /**
     * 生成 JWT Token。
     *
     * @param userId   用户 ID
     * @param username 用户名
     * @return JWT 字符串
     */
    public String generateToken(Long userId, String username) {
        Date now = new Date();
        Date expiry = new Date(now.getTime() + expiration);

        return Jwts.builder()
                .subject(String.valueOf(userId))
                .claim("userId", userId)
                .claim("username", username)
                .issuedAt(now)
                .expiration(expiry)
                .signWith(getSigningKey())
                .compact();
    }

    /**
     * 生成带自定义声明的 JWT Token。
     *
     * @param userId   用户 ID
     * @param username 用户名
     * @param claims   自定义声明
     * @return JWT 字符串
     */
    public String generateToken(Long userId, String username, Map<String, Object> claims) {
        Date now = new Date();
        Date expiry = new Date(now.getTime() + expiration);

        var builder = Jwts.builder()
                .subject(String.valueOf(userId))
                .issuedAt(now)
                .expiration(expiry);

        // 标准声明
        builder.claim("userId", userId);
        builder.claim("username", username);

        // 自定义声明
        if (claims != null && !claims.isEmpty()) {
            claims.forEach(builder::claim);
        }

        return builder.signWith(getSigningKey()).compact();
    }

    // ==================== Token 解析 ====================

    /**
     * 从 Token 中提取用户 ID。
     *
     * @param token JWT 字符串
     * @return 用户 ID
     */
    public Long getUserIdFromToken(String token) {
        Claims claims = parseClaims(token);
        Object userId = claims.get("userId");
        if (userId instanceof Integer) {
            return ((Integer) userId).longValue();
        }
        return (Long) userId;
    }

    /**
     * 从 Token 中提取用户名。
     *
     * @param token JWT 字符串
     * @return 用户名
     */
    public String getUsernameFromToken(String token) {
        return parseClaims(token).get("username", String.class);
    }

    /**
     * 解析 Token 中的所有 Claims。
     *
     * @param token JWT 字符串
     * @return Claims
     */
    public Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    // ==================== Token 校验 ====================

    /**
     * 验证 Token 是否有效（签名正确 + 未过期）。
     *
     * @param token JWT 字符串
     * @return true 表示有效
     */
    public boolean validateToken(String token) {
        try {
            Jwts.parser()
                    .verifyWith(getSigningKey())
                    .build()
                    .parseSignedClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * 判断 Token 是否已过期。
     *
     * @param token JWT 字符串
     * @return true 表示已过期
     */
    public boolean isTokenExpired(String token) {
        try {
            Date expiration = parseClaims(token).getExpiration();
            return expiration.before(new Date());
        } catch (Exception e) {
            return true;
        }
    }
}
