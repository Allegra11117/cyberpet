package com.cyberpet.controller;

import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cyberpet.service.FeishuService;

/**
 * 飞书推送接口 Controller（供前端调用，把通知推到飞书群）。
 *
 * <p>需要登录（JWT），不在 SecurityConfig 白名单中。
 * 仅封装单向 Webhook 推送，不涉及飞书开放平台应用。</p>
 */
@RestController
@RequestMapping("/api")
public class FeishuController {

    private final FeishuService feishuService;

    public FeishuController(FeishuService feishuService) {
        this.feishuService = feishuService;
    }

    /**
     * 推送一条文本消息到飞书群（前端闹钟/通知触发时调用）。
     *
     * @param request 含 {@code text} 字段
     * @return {@code {ok:true}} 或 {@code {ok:false, error}}
     */
    @PostMapping("/feishu/send")
    public ResponseEntity<Map<String, Object>> send(@RequestBody Map<String, Object> request) {
        String text = (String) request.get("text");
        if (text == null || text.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("ok", false, "error", "内容不能为空"));
        }
        if (!feishuService.isEnabled()) {
            return ResponseEntity.ok(Map.of(
                    "ok", false,
                    "error", "飞书推送未配置或未启用（请在后端 application.properties 配置 feishu.webhook.url 并设 feishu.enabled=true）"));
        }
        boolean ok = feishuService.sendText(text);
        return ResponseEntity.ok(Map.of("ok", ok, "error", ok ? "" : "飞书推送失败，详见后端日志"));
    }

    /** 查询飞书推送是否已启用（前端据此决定是否展示相关功能）。 */
    @GetMapping("/feishu/status")
    public ResponseEntity<Map<String, Object>> status() {
        return ResponseEntity.ok(Map.of("ok", true, "enabled", feishuService.isEnabled()));
    }
}
