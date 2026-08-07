package com.cyberpet.config;

import com.cyberpet.security.JwtAuthenticationFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * Spring Security 配置类。
 *
 * <p>核心策略：
 * <ul>
 *   <li>无状态 Session（JWT 鉴权，不创建 HttpSession）</li>
 *   <li>放行登录/注册接口，其他所有 API 需要认证</li>
 *   <li>JWT Filter 在 UsernamePasswordAuthenticationFilter 之前执行</li>
 *   <li>禁用 CSRF（前后端分离架构）</li>
 *   <li>统一 401 响应（JSON 格式）</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
    }

    /**
     * 白名单：无需认证即可访问的接口。
     */
    private static final String[] WHITE_LIST = {
            "/api/auth/login",          // 登录
            "/api/auth/register",       // 注册
            "/api/avatar/**",           // 公开头像图片（供前端 <img> 直接访问）
            "/actuator/health",         // 健康检查（监控探针）
            "/actuator/metrics",        // 指标数据（Prometheus 等采集）
            "/api/feishu/bot/**",        // 飞书开放平台事件订阅回调（双向聊天，需公网可达，不走 JWT）
            "/error",                   // Spring Boot 错误页面
    };

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            // 1. 关闭 CSRF（前后端分离 + JWT，不存在 CSRF 风险）
            .csrf(csrf -> csrf.disable())

            // 2. CORS 配置
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))

            // 3. 无状态会话
            .sessionManagement(session ->
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

            // 4. 请求授权规则
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(WHITE_LIST).permitAll()
                .anyRequest().authenticated()
            )

            // 5. JWT Filter 在用户名密码认证 Filter 之前执行
            .addFilterBefore(jwtAuthenticationFilter,
                    UsernamePasswordAuthenticationFilter.class)

            // 6. 未认证时返回 401 JSON（而非重定向到登录页）
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
            );

        return http.build();
    }

    /**
     * BCrypt 密码编码器。
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /**
     * CORS 跨域配置（允许所有来源，生产环境应限定域名）。
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOriginPatterns(List.of("*"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
