package com.cyberpet.service;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeTypeUtils;

import com.cyberpet.model.ChatMessage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lark.oapi.event.EventDispatcher;
import com.lark.oapi.service.im.ImService;
import com.lark.oapi.service.im.v1.model.EventMessage;
import com.lark.oapi.service.im.v1.model.P2MessageReceiveV1;
import com.lark.oapi.service.im.v1.model.P2MessageReceiveV1Data;
import com.lark.oapi.ws.Client;

import jakarta.annotation.PostConstruct;

/**
 * 飞书开放平台「长连接（WebSocket）」模式双向聊天客户端。
 *
 * <p>通过官方 SDK {@code com.lark.oapi.ws.Client} 与飞书建立 WebSocket 全双工通道，
 * 订阅 {@code im.message.receive_v1} 事件。</p>
 *
 * <p><b>多模态支持</b>：不止处理文本，还能看懂图片、识别富文本与其他消息类型：
 * <ul>
 *   <li>{@code text}：提取纯文本</li>
 *   <li>{@code image}：下载图片 → 调 qwen-vl-max 视觉模型生成描述 → 注入对话让白厄基于图片回复</li>
 *   <li>{@code post / rich_text}：从富文本结构中提取所有文字段</li>
 *   <li>{@code file / audio / video / sticker / share_*}：识别类型并给出白厄风格的友好回应</li>
 * </ul>
 * 解析出的"用户文本"统一交给 {@link Chatservice} 生成白厄回复，再通过
 * {@link FeishuBotService#replyText} 发回飞书。</p>
 *
 * <p><b>跨端同步</b>：收消息并生成回复后,会把 user 与 assistant 两条消息
 * 通过 {@link ChatHistoryService#append} 写到数据库的 {@code chat_message} 表(关联
 * {@code feishu.bot.user-id},默认 1L),与 Electron 桌宠共享同一份历史,
 * 防止"手机飞书里聊的内容电脑桌宠看不到"。</p>
 *
 * <p>启动：应用启动时由 {@link PostConstruct} 异步建立长连接。异步的原因是
 * {@code Client.start()} 在首次连接失败且 {@code autoReconnect=true}（默认）时会
 * 进入无限重连循环阻塞调用线程，放后台线程可避免拖垮应用启动。</p>
 */
@Component
public class FeishuWsClient {

    @Value("${feishu.bot.app-id:}")
    private String appId;

    @Value("${feishu.bot.app-secret:}")
    private String appSecret;

    @Value("${feishu.bot.encrypt-key:}")
    private String encryptKey;

    @Value("${feishu.bot.verification-token:}")
    private String verificationToken;

    /**
     * 飞书对话要关联的本地用户 ID（默认 1L 即默认用户，与 Electron 桌宠共享历史）。
     * 可在 application.properties 里改 {@code feishu.bot.user-id} 切换。
     */
    @Value("${feishu.bot.user-id:1}")
    private Long feishuUserId;

    private final Chatservice chatservice;
    private final FeishuBotService feishuBotService;
    private final ObjectMapper objectMapper;
    /** 视觉多模态模型（qwen-vl-max），用于理解图片消息 */
    private final ChatModel visionChatModel;
    /** 聊天历史持久化（用于跨端同步） */
    private final ChatHistoryService chatHistoryService;

    /** 持有长连接 Client 引用，避免被 GC 导致内部线程池关闭 */
    private volatile Client client;

    public FeishuWsClient(Chatservice chatservice, FeishuBotService feishuBotService,
                          ObjectMapper objectMapper,
                          @Qualifier("visionChatModel") ChatModel visionChatModel,
                          ChatHistoryService chatHistoryService) {
        this.chatservice = chatservice;
        this.feishuBotService = feishuBotService;
        this.objectMapper = objectMapper;
        this.visionChatModel = visionChatModel;
        this.chatHistoryService = chatHistoryService;
    }

    /** 是否已启用（App ID 与 App Secret 均已配置） */
    private boolean enabled() {
        return appId != null && !appId.isBlank()
                && appSecret != null && !appSecret.isBlank();
    }

    /**
     * 应用启动时异步建立长连接。必须在独立线程启动——飞书 SDK 在连接失败时会
     * 触发 autoReconnect 无限重连，若在主线程会卡死应用启动。
     */
    @PostConstruct
    public void start() {
        if (!enabled()) {
            System.out.println("[FeishuWS] 飞书长连接未启用：请在 application.properties 配置 feishu.bot.app-id 与 feishu.bot.app-secret");
            return;
        }
        CompletableFuture.runAsync(this::connect);
    }

    /** 真正建立长连接（在后台线程执行，可能因重连而常驻） */
    private void connect() {
        try {
            // 长连接模式下 verificationToken/encryptKey 由 SDK 内部 doWithoutValidation 跳过校验，
            // 此处传入仅为保持构造参数完整（不影响功能）
            EventDispatcher dispatcher = EventDispatcher.newBuilder(
                            nullToEmpty(verificationToken), nullToEmpty(encryptKey))
                    .onP2MessageReceiveV1(new ImService.P2MessageReceiveV1Handler() {
                        @Override
                        public void handle(P2MessageReceiveV1 event) {
                            onMessageReceive(event);
                        }
                    })
                    .build();

            this.client = new Client.Builder(appId, appSecret)
                    .eventHandler(dispatcher)
                    .build();
            System.out.println("[FeishuWS] 正在与飞书建立长连接...");
            client.start();
            System.out.println("[FeishuWS] 飞书长连接已启动，等待消息中...");
        } catch (Exception e) {
            System.err.println("[FeishuWS] 启动长连接失败: " + e.getMessage());
        }
    }

    /**
     * 处理「接收消息」事件：按消息类型解析出可喂给桌宠 AI 的文本，
     * 生成白厄回复并发回飞书，最后写入聊天历史以同步到 Electron 桌宠。
     */
    private void onMessageReceive(P2MessageReceiveV1 event) {
        try {
            P2MessageReceiveV1Data data = event.getEvent();
            if (data == null) return;
            EventMessage msg = data.getMessage();
            if (msg == null) return;

            String content = msg.getContent();
            String messageId = msg.getMessageId();
            String messageType = msg.getMessageType();

            // 按消息类型解析出"喂给桌宠 AI 的用户文本"
            String userTextForChat = resolveUserText(messageType, content, messageId);

            System.out.println("[FeishuWS] 收到消息 message_id=" + messageId
                    + " message_type=" + messageType + " 解析文本=" + userTextForChat);

            if (userTextForChat == null || userTextForChat.isBlank()) {
                feishuBotService.replyText(messageId, "白厄没看明白这条消息~ [表情:default]");
                return;
            }
            String reply = generateReply(userTextForChat);
            feishuBotService.replyText(messageId, reply);

            // ===== 跨端同步：把飞书对话写入本地聊天历史，与 Electron 桌宠共享 =====
            persistHistory(userTextForChat, reply);
        } catch (Exception e) {
            System.err.println("[FeishuWS] 处理消息事件失败: " + e.getMessage());
        }
    }

    // ==================== 按消息类型解析用户文本 ====================

    /**
     * 根据飞书消息类型，把消息内容解析成一段可喂给桌宠 AI 的文本。
     *
     * @param messageType 飞书消息类型（text/image/post/file/audio/video...）
     * @param content    消息 content（JSON 字符串）
     * @param messageId  消息 ID（图片下载需要）
     * @return 解析出的文本；无法解析时返回 null
     */
    private String resolveUserText(String messageType, String content, String messageId) {
        if (messageType == null) return null;
        switch (messageType) {
            case "text":
                return extractText(content);
            case "image":
                return resolveImage(content, messageId);
            case "post":
            case "rich_text":
            case "rich_text_v2":
                return extractPostText(content);
            case "file":
                return resolveFile(content);
            case "audio":
                return "主人发了一段语音，白厄听不懂语音，主人打字告诉白厄吧。";
            case "video":
                return "主人发了一段视频，白厄暂时看不了视频。";
            case "sticker":
                return "主人发了一个表情贴纸，白厄看到了。";
            case "share_chat":
                return "主人分享了一个群名片，白厄看到了。";
            case "share_user":
                return "主人分享了一张用户名片，白厄看到了。";
            case "interactive":
                return "主人发了一张卡片消息，白厄看到了。";
            default:
                return "主人发了一条「" + messageType + "」类型的消息，白厄暂时看不懂。";
        }
    }

    /** 图片消息：下载 → 视觉模型描述 → 包装成对话文本 */
    private String resolveImage(String content, String messageId) {
        String imageKey = parseJsonField(content, "image_key");
        if (imageKey == null || imageKey.isBlank()) {
            return "主人发了一张图片，但白厄加载失败了。";
        }
        byte[] img = feishuBotService.downloadImage(messageId, imageKey);
        if (img == null || img.length == 0) {
            return "主人发了一张图片，但白厄加载失败了。";
        }
        String desc = describeImage(img);
        if (desc == null || desc.isBlank()) {
            return "主人发了一张图片，但白厄没看明白内容。";
        }
        return "主人给白厄发了一张图片，图片内容大致是：" + desc
                + "。请白厄基于这张图片自然地回应主人。";
    }

    /** 文件消息：提取文件名，告知白厄收到文件但看不了内容 */
    private String resolveFile(String content) {
        String fileName = parseJsonField(content, "file_name");
        return "主人发了一个文件" + (fileName != null ? "「" + fileName + "」" : "")
                + "，白厄暂时看不了文件内容。";
    }

    /**
     * 调用视觉多模态模型（qwen-vl-max）描述图片内容。
     *
     * @param imageBytes 图片字节
     * @return 中文描述；失败返回 null
     */
    private String describeImage(byte[] imageBytes) {
        try {
            InputStreamResource resource = new InputStreamResource(
                    new ByteArrayInputStream(imageBytes), "feishu-image");
            Media imageMedia = new Media(
                    MimeTypeUtils.parseMimeType("image/jpeg"), resource);
            UserMessage userMessage = UserMessage.builder()
                    .text("请用简短的中文描述这张图片的主要内容，50字以内，方便桌宠白厄据此回应主人。")
                    .media(imageMedia)
                    .build();
            ChatResponse response = visionChatModel.call(new Prompt(userMessage));
            String desc = response.getResult().getOutput().getText();
            return desc == null ? "" : desc.trim();
        } catch (Exception e) {
            System.err.println("[FeishuWS] 视觉理解失败: " + e.getMessage());
            return null;
        }
    }

    /**
     * 从富文本（post）消息 content 中提取所有文字段。
     *
     * <p>富文本结构：{@code {"zh_cn":{"title":"标题","content":[[{"tag":"text","text":"你好"}]]}}}</p>
     */
    private String extractPostText(String content) {
        if (content == null || content.isBlank()) return null;
        try {
            JsonNode root = objectMapper.readTree(content);
            // 富文本按语言分组：优先 zh_cn，其次 en_us，最后整体
            JsonNode lang = root.has("zh_cn") ? root.get("zh_cn")
                    : (root.has("en_us") ? root.get("en_us") : root);
            StringBuilder sb = new StringBuilder();
            String title = lang.path("title").asText("");
            if (!title.isBlank()) sb.append(title).append(" ");
            JsonNode contentArr = lang.path("content");
            if (contentArr.isArray()) {
                for (JsonNode line : contentArr) {
                    if (!line.isArray()) continue;
                    for (JsonNode node : line) {
                        if ("text".equals(node.path("tag").asText(""))) {
                            String t = node.path("text").asText("");
                            if (!t.isBlank()) {
                                sb.append(t.replaceAll("@_user_\\d+", "")).append(" ");
                            }
                        }
                    }
                }
            }
            String result = sb.toString().trim();
            return result.isBlank() ? null : result;
        } catch (Exception e) {
            return null;
        }
    }

    // ==================== 通用工具 ====================

    /** 调用桌宠 AI 生成回复（无飞书侧短期上下文，依赖 RAG 长期记忆） */
    private String generateReply(String userText) {
        try {
            List<String> chunks = chatservice.chatStream(userText,
                    List.<ChatMessage>of()).collectList().block();
            String reply = chunks == null ? "" : String.join("", chunks);
            if (reply == null || reply.isBlank()) {
                reply = "喵~我现在脑子有点晕，稍后再陪你聊天哦。 [表情:default]";
            }
            return reply;
        } catch (Exception e) {
            System.err.println("[FeishuWS] AI 调用失败: " + e.getMessage());
            return "喵~我现在脑子有点晕，稍后再陪你聊天哦。 [表情:default]";
        }
    }

    /**
     * 把飞书对话写入本地聊天历史(与 Electron 桌宠共享)。
     * 失败仅打日志,不影响飞书回复。
     */
    private void persistHistory(String userText, String reply) {
        try {
            long now = System.currentTimeMillis();
            chatHistoryService.append(feishuUserId, new ChatMessage("user", userText, now));
            chatHistoryService.append(feishuUserId, new ChatMessage("assistant", reply, now + 1));
        } catch (Exception e) {
            System.err.println("[FeishuWS] 保存聊天历史失败: " + e.getMessage());
        }
    }

    /** 从 text 消息 content 提取纯文本，去除 @机器人 占位 */
    private String extractText(String content) {
        if (content == null || content.isBlank()) return null;
        try {
            JsonNode node = objectMapper.readTree(content);
            String text = node.path("text").asText("");
            return text.replaceAll("@_user_\\d+", "").trim();
        } catch (Exception e) {
            return content.trim();
        }
    }

    /** 从消息 content JSON 中读取一个字符串字段 */
    private String parseJsonField(String content, String field) {
        if (content == null || content.isBlank()) return null;
        try {
            JsonNode node = objectMapper.readTree(content);
            String v = node.path(field).asText("");
            return v.isBlank() ? null : v;
        } catch (Exception e) {
            return null;
        }
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
