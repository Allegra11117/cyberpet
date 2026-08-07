package com.cyberpet.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import com.cyberpet.model.ChatMessage;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * 飞书开放平台自建应用双向聊天服务。
 *
 * <p>与 {@link FeishuService}（群机器人单向 Webhook 推送）不同，本服务对接
 * 飞书开放平台「自建应用」：通过事件订阅（im.message.receive_v1）接收用户
 * 在飞书里发给机器人的消息，调用桌宠 AI（{@link Chatservice}）生成回复，
 * 再调用飞书「回复消息」API 把白厄的回复发回去，实现真正的双向聊天。</p>
 *
 * <p>必需配置：{@code feishu.bot.app-id} / {@code feishu.bot.app-secret}。
 * 可选配置：{@code feishu.bot.encrypt-key}（事件加密+验签）、
 * {@code feishu.bot.verification-token}（旧版 v1 token 校验）。
 * 任何一个缺省时，对应校验自动跳过，保证未配置也能跑通。</p>
 *
 * <p>回调入口见 {@link com.cyberpet.controller.FeishuChatController}，
 * 路径 {@code /api/feishu/bot/webhook}（已放行，不走 JWT）。</p>
 */
@Service
public class FeishuBotService {

    /** 飞书开放平台 API 基址 */
    private static final String BASE = "https://open.feishu.cn";

    /** 飞书应用 App ID（feishu.bot.app-id） */
    @Value("${feishu.bot.app-id:}")
    private String appId;

    /** 飞书应用 App Secret（feishu.bot.app-secret） */
    @Value("${feishu.bot.app-secret:}")
    private String appSecret;

    /** 事件订阅 Encrypt Key（可选，用于解密与验签） */
    @Value("${feishu.bot.encrypt-key:}")
    private String encryptKey;

    /** Verification Token（可选，旧版 v1 事件校验） */
    @Value("${feishu.bot.verification-token:}")
    private String verificationToken;

    private final Chatservice chatservice;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate = new RestTemplate();

    /** tenant_access_token 缓存 */
    private volatile String cachedToken;
    /** token 过期时间戳（毫秒），提前 5 分钟刷新 */
    private volatile long tokenExpireAt;

    /** 已处理 message_id 幂等去重（message_id -> 处理时间戳） */
    private final Map<String, Long> processedIds = new ConcurrentHashMap<>();

    /** 每个飞书用户（open_id）的短期上下文（最近 10 条），保证多轮对话连贯 */
    private final Map<String, Deque<ChatMessage>> userHistory = new ConcurrentHashMap<>();

    public FeishuBotService(Chatservice chatservice, ObjectMapper objectMapper) {
        this.chatservice = chatservice;
        this.objectMapper = objectMapper;
    }

    /** 是否已启用（App ID 与 App Secret 均已配置） */
    public boolean isEnabled() {
        return appId != null && !appId.isBlank()
                && appSecret != null && !appSecret.isBlank();
    }

    // ==================== Webhook 入口处理 ====================

    /**
     * 处理飞书事件订阅回调。
     *
     * <p>流程：验签（可选）→ 解密（可选）→ URL 验证（challenge）→ 事件分发。
     * 消息事件全部异步处理，保证 3 秒内返回 200（飞书硬性要求）。</p>
     *
     * @param rawBody    原始请求体（验签时需要原文字节串）
     * @param signature  请求头 X-Lark-Signature（可能为空）
     * @param timestamp  请求头 X-Lark-Request-Timestamp（可能为空）
     * @param nonce      请求头 X-Lark-Request-Nonce（可能为空）
     * @return 需要回给飞书的响应体；无特殊响应时返回空 Map
     */
    public Map<String, Object> handleWebhook(String rawBody, String signature,
                                             String timestamp, String nonce) {
        if (rawBody == null || rawBody.isBlank()) return Map.of();

        // 1. 验签（配置了 Encrypt Key 且飞书带签名时）
        if (encryptKey != null && !encryptKey.isBlank()
                && signature != null && !signature.isBlank()
                && timestamp != null && nonce != null) {
            String expected = sha256(timestamp + nonce + encryptKey + rawBody);
            if (!expected.equalsIgnoreCase(signature)) {
                System.err.println("[FeishuBot] 签名校验失败，丢弃该回调");
                return Map.of();
            }
        }

        try {
            JsonNode root0 = objectMapper.readTree(rawBody);

            // 2. 加密事件：有 encrypt 字段则解密
            if (root0.has("encrypt") && encryptKey != null && !encryptKey.isBlank()) {
                String decrypted = decrypt(root0.get("encrypt").asText(), encryptKey);
                root0 = objectMapper.readTree(decrypted);
            }
            // 固化为 final，供下方 lambda 捕获
            final JsonNode root = root0;

            // 3. URL 验证（订阅时飞书下发 challenge）
            if ("url_verification".equals(root.path("type").asText())) {
                String token = root.path("token").asText();
                if (verificationToken != null && !verificationToken.isBlank()
                        && !verificationToken.equals(token)) {
                    System.err.println("[FeishuBot] challenge token 校验失败");
                    return Map.of();
                }
                String challenge = root.path("challenge").asText();
                return Map.of("challenge", challenge);
            }

            // 4. 事件分发（v2 schema）
            JsonNode header = root.path("header");
            String eventType = header.path("event_type").asText();
            if ("im.message.receive_v1".equals(eventType)) {
                // 异步处理消息，立即返回，避免飞书 3 秒超时重试
                CompletableFuture.runAsync(() -> handleReceiveMessage(root));
            }
            return Map.of();
        } catch (Exception e) {
            System.err.println("[FeishuBot] 解析回调失败: " + e.getMessage());
            return Map.of();
        }
    }

    // ==================== 消息事件处理 ====================

    /**
     * 处理「接收消息」事件：提取文本 → 调用 AI → 回复到飞书。
     */
    private void handleReceiveMessage(JsonNode eventRoot) {
        try {
            JsonNode event = eventRoot.path("event");
            JsonNode message = event.path("message");
            JsonNode sender = event.path("sender");

            String messageId = message.path("message_id").asText();
            String openId = sender.path("sender_id").path("open_id").asText();

            // 幂等：飞书可能重复推送同一条消息
            if (messageId.isBlank() || markProcessed(messageId)) {
                return;
            }

            // 只处理文本消息
            String userText = extractText(message);
            if (userText == null || userText.isBlank()) {
                replyText(messageId, "白厄暂时只看得懂文字哦~ [表情:default]");
                return;
            }

            // 调用桌宠 AI（带该用户的短期上下文）
            List<ChatMessage> history = loadHistory(openId);
            long now = System.currentTimeMillis();
            history.add(new ChatMessage("user", userText, now));

            String reply;
            try {
                List<String> chunks = chatservice.chatStream(userText, history)
                        .collectList().block();
                reply = chunks == null ? "" : String.join("", chunks);
            } catch (Exception e) {
                System.err.println("[FeishuBot] AI 调用失败: " + e.getMessage());
                reply = "喵~我现在脑子有点晕，稍后再陪你聊天哦。 [表情:default]";
            }
            if (reply == null || reply.isBlank()) {
                reply = "喵~我现在脑子有点晕，稍后再陪你聊天哦。 [表情:default]";
            }

            // 记录该用户上下文
            appendHistory(openId, new ChatMessage("user", userText, now));
            appendHistory(openId, new ChatMessage("assistant", reply, System.currentTimeMillis()));

            // 回复到飞书
            replyText(messageId, reply);
        } catch (Exception e) {
            System.err.println("[FeishuBot] 处理消息事件失败: " + e.getMessage());
        }
    }

    /**
     * 从消息事件中提取纯文本内容，去除 @机器人 占位（如 @_user_1）。
     */
    private String extractText(JsonNode message) {
        String content = message.path("content").asText("");
        if (content.isBlank()) return null;
        try {
            JsonNode node = objectMapper.readTree(content);
            String text = node.path("text").asText("");
            // 去掉 @ 用户占位
            text = text.replaceAll("@_user_\\d+", "").trim();
            return text;
        } catch (Exception e) {
            // 非 JSON 退化处理
            Matcher m = Pattern.compile("\"text\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"")
                    .matcher(content);
            if (m.find()) {
                return m.group(1).replaceAll("@_user_\\d+", "").trim();
            }
            return null;
        }
    }

    // ==================== 飞书 API：Token 与回复 ====================

    /**
     * 获取 tenant_access_token（带本地缓存，到期前 5 分钟自动刷新）。
     */
    private synchronized String getTenantAccessToken() {
        long now = System.currentTimeMillis();
        if (cachedToken != null && now < tokenExpireAt - 5 * 60 * 1000L) {
            return cachedToken;
        }
        try {
            Map<String, Object> body = new HashMap<>();
            body.put("app_id", appId);
            body.put("app_secret", appSecret);

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            @SuppressWarnings("unchecked")
            Map<String, Object> resp = restTemplate.postForObject(
                    BASE + "/open-apis/auth/v3/tenant_access_token/internal",
                    new HttpEntity<>(body, headers), Map.class);

            if (resp != null && resp.get("tenant_access_token") != null) {
                cachedToken = (String) resp.get("tenant_access_token");
                int expire = resp.get("expire") != null
                        ? ((Number) resp.get("expire")).intValue() : 7200;
                tokenExpireAt = now + expire * 1000L;
                return cachedToken;
            }
            System.err.println("[FeishuBot] 获取 token 失败: " + resp);
        } catch (Exception e) {
            System.err.println("[FeishuBot] 获取 token 异常: " + e.getMessage());
        }
        return null;
    }

    /**
     * 在指定消息下回复一条文本（token 过期会自动刷新重试一次）。
     *
     * @param messageId 被回复的飞书消息 ID（om_xxx）
     * @param text       回复文本
     * @return true 成功
     */
    public boolean replyText(String messageId, String text) {
        if (!isEnabled() || messageId == null || messageId.isBlank()
                || text == null || text.isBlank()) {
            return false;
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            String token = getTenantAccessToken();
            if (token == null) return false;
            if (doReply(messageId, text, token)) return true;
            // 失败多为 token 失效，强制刷新后重试一次
            cachedToken = null;
        }
        return false;
    }

    /**
     * 下载飞书消息中的图片（用于视觉理解）。
     *
     * <p>注意：飞书有"下载图片"和"获取消息中资源文件"两个 API。前者
     * {@code /im/v1/images/{image_key}} <b>只支持下载机器人自己上传的图片</b>，
     * 接收用户发来的图片必须用后者。统一用消息资源 API 才能覆盖全部场景。</p>
     *
     * <p>接口：{@code GET /open-apis/im/v1/messages/{message_id}/resources/{image_key}?type=image}
     * 需在飞书后台开通读取消息相关权限（如「读取用户发给机器人的单聊消息」）。</p>
     *
     * @param messageId 消息 ID（om_xxx）
     * @param imageKey  图片 key（来自消息 content 的 image_key 字段）
     * @return 图片字节；失败返回 null
     */
    public byte[] downloadImage(String messageId, String imageKey) {
        if (!isEnabled() || messageId == null || messageId.isBlank()
                || imageKey == null || imageKey.isBlank()) return null;
        String token = getTenantAccessToken();
        if (token == null) return null;
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setBearerAuth(token);
            ResponseEntity<byte[]> resp = restTemplate.exchange(
                    BASE + "/open-apis/im/v1/messages/" + messageId
                            + "/resources/" + imageKey + "?type=image",
                    HttpMethod.GET, new HttpEntity<>(headers), byte[].class);
            return resp.getBody();
        } catch (Exception e) {
            System.err.println("[FeishuBot] 下载图片失败: " + e.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private boolean doReply(String messageId, String text, String token) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(token);

            Map<String, Object> body = new HashMap<>();
            body.put("msg_type", "text");
            body.put("content", objectMapper.writeValueAsString(
                    Collections.singletonMap("text", text)));

            Map<String, Object> resp = restTemplate.postForObject(
                    BASE + "/open-apis/im/v1/messages/" + messageId + "/reply",
                    new HttpEntity<>(body, headers), Map.class);

            Object code = resp == null ? null : resp.get("code");
            if (code != null && "0".equals(code.toString())) {
                return true;
            }
            System.err.println("[FeishuBot] 回复失败: " + resp);
            // 99991663 / 99991661 等为 token 失效类错误
            return false;
        } catch (Exception e) {
            System.err.println("[FeishuBot] 回复异常: " + e.getMessage());
            return false;
        }
    }

    // ==================== 用户短期上下文 ====================

    private List<ChatMessage> loadHistory(String openId) {
        Deque<ChatMessage> dq = userHistory.get(openId);
        if (dq == null) return new ArrayList<>();
        return new ArrayList<>(dq);
    }

    private void appendHistory(String openId, ChatMessage msg) {
        Deque<ChatMessage> dq = userHistory.computeIfAbsent(openId,
                k -> new ConcurrentLinkedDeque<>());
        dq.addLast(msg);
        // 保留最近 10 条
        while (dq.size() > 10) {
            dq.pollFirst();
        }
    }

    // ==================== 幂等去重 ====================

    /**
     * 标记 message_id 已处理。
     *
     * @return true 表示之前已处理过（本次应跳过）；false 表示首次处理
     */
    private boolean markProcessed(String messageId) {
        long now = System.currentTimeMillis();
        // 顺带清理 1 小时前的记录，防止内存无限增长
        if (processedIds.size() > 2000) {
            processedIds.entrySet().removeIf(e -> now - e.getValue() > 3600_000L);
        }
        Long prev = processedIds.putIfAbsent(messageId, now);
        return prev != null;
    }

    // ==================== 工具：SHA-256 / AES 解密 ====================

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("SHA-256 计算失败", e);
        }
    }

    /**
     * 解密飞书加密事件。
     * <p>算法：key = SHA256(EncryptKey)（32 字节），
     * 密文 = Base64decode(encrypt)，iv = 密文前 16 字节，
     * 明文 = AES-256-CBC 解密密文[16:] 并去除 PKCS7 填充。</p>
     */
    private static String decrypt(String encryptStr, String encryptKey) throws Exception {
        byte[] key = MessageDigest.getInstance("SHA-256")
                .digest(encryptKey.getBytes(StandardCharsets.UTF_8));
        byte[] all = Base64.getDecoder().decode(encryptStr);
        byte[] iv = new byte[16];
        byte[] data = new byte[all.length - 16];
        System.arraycopy(all, 0, iv, 0, 16);
        System.arraycopy(all, 16, data, 0, data.length);

        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.DECRYPT_MODE,
                new SecretKeySpec(key, "AES"),
                new IvParameterSpec(iv));
        byte[] plain = cipher.doFinal(data);
        return new String(plain, StandardCharsets.UTF_8);
    }
}
