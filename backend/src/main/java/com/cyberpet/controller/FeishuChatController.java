package com.cyberpet.controller;

import java.io.IOException;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cyberpet.service.FeishuBotService;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 飞书开放平台自建应用事件订阅回调入口（双向聊天）。
 *
 * <p>路径 {@code /api/feishu/bot/webhook}，已在 {@link com.cyberpet.config.SecurityConfig}
 * 白名单中放行，不走 JWT 认证（飞书服务器无法携带用户 Token）。</p>
 *
 * <p>安全校验由 {@link FeishuBotService#handleWebhook} 负责：可选验签
 * （X-Lark-Signature）与解密（Encrypt Key）。URL 验证（challenge）与消息事件
 * 全部在此转发，3 秒内同步返回 200，消息回复异步执行。</p>
 *
 * <p>注意：与 {@link FeishuController}（/api/feishu/send 单向推送）相互独立，互不影响。</p>
 */
@RestController
@RequestMapping("/api/feishu/bot")
public class FeishuChatController {

    private final FeishuBotService feishuBotService;

    public FeishuChatController(FeishuBotService feishuBotService) {
        this.feishuBotService = feishuBotService;
    }

    /**
     * 飞书事件订阅回调。
     *
     * <p>读取原始请求体用于验签，转发给 {@link FeishuBotService} 处理。
     * 任何异常都吞掉并返回 200，避免飞书因非 200 反复重试。</p>
     */
    @PostMapping(value = "/webhook")
    public ResponseEntity<Map<String, Object>> webhook(
            HttpServletRequest request,
            @RequestHeader(value = "X-Lark-Signature", required = false) String signature,
            @RequestHeader(value = "X-Lark-Request-Timestamp", required = false) String timestamp,
            @RequestHeader(value = "X-Lark-Request-Nonce", required = false) String nonce) {
        if (!feishuBotService.isEnabled()) {
            return ResponseEntity.ok(Map.of("ok", false,
                    "error", "飞书双向聊天未配置：请在 application.properties 设置 feishu.bot.app-id 与 feishu.bot.app-secret"));
        }
        try {
            String rawBody = readRawBody(request);
            Map<String, Object> resp = feishuBotService.handleWebhook(
                    rawBody, signature, timestamp, nonce);
            return ResponseEntity.ok(resp);
        } catch (Exception e) {
            System.err.println("[FeishuChat] 回调处理异常: " + e.getMessage());
            // 吞掉异常，仍返回 200，防止飞书重试轰炸
            return ResponseEntity.ok(Map.of());
        }
    }

    /** 读取原始请求体字节，保证验签字节与飞书一致 */
    private String readRawBody(HttpServletRequest request) throws IOException {
        byte[] buf = request.getInputStream().readAllBytes();
        return new String(buf, java.nio.charset.StandardCharsets.UTF_8);
    }
}
