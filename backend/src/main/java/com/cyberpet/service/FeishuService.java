package com.cyberpet.service;

import java.util.HashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

/**
 * 飞书自定义机器人推送服务（群机器人 Webhook，单向发消息）。
 *
 * <p>通过在飞书群「设置 → 群机器人 → 添加机器人 → 自定义机器人」得到的
 * Webhook 地址，向群里推送文本消息。只能发送、不能接收（无法双向聊天）。</p>
 *
 * <p>安全设置：若群机器人开启了「自定义关键词」校验，消息必须包含关键词，
 * 这里自动用 {@code feishu.keyword}（默认「白厄」）做前缀兜底。</p>
 *
 * <p>双向聊天（在飞书里和白厄对话）需要飞书开放平台自建应用
 * （App ID/App Secret + 事件订阅 + 公网回调），Webhook 做不到，见 README 说明。</p>
 */
@Service
public class FeishuService {

    /** 群机器人 Webhook 地址（配置项 feishu.webhook.url） */
    @Value("${feishu.webhook.url:}")
    private String webhookUrl;

    /** 总开关（feishu.enabled） */
    @Value("${feishu.enabled:false}")
    private boolean enabled;

    /** 安全关键词（feishu.keyword），用于绕过群机器人「自定义关键词」校验 */
    @Value("${feishu.keyword:白厄}")
    private String keyword;

    private final RestTemplate restTemplate = new RestTemplate();

    /** 是否已启用（开关打开且 webhook 已配置） */
    public boolean isEnabled() {
        return enabled && webhookUrl != null && !webhookUrl.isBlank();
    }

    /**
     * 发送一条文本消息到飞书群。
     *
     * @param text 消息内容；若未包含安全关键词会自动加上「【关键词】」前缀
     * @return true 推送成功；false 未启用或推送失败
     */
    public boolean sendText(String text) {
        if (!isEnabled() || text == null || text.isBlank()) return false;
        try {
            String content = (keyword != null && !keyword.isBlank() && !text.contains(keyword))
                    ? "【" + keyword + "】" + text
                    : text;
            Map<String, Object> body = new HashMap<>();
            body.put("msg_type", "text");
            body.put("content", Map.of("text", content));

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            @SuppressWarnings("unchecked")
            Map<String, Object> resp = restTemplate.postForObject(
                    webhookUrl, new HttpEntity<>(body, headers), Map.class);
            Object code = resp == null ? null : resp.get("code");
            boolean ok = code != null && "0".equals(code.toString());
            if (!ok) {
                System.err.println("[Feishu] 推送返回非 0: " + resp);
            }
            return ok;
        } catch (Exception e) {
            System.err.println("[Feishu] 推送失败: " + e.getMessage());
            return false;
        }
    }
}
