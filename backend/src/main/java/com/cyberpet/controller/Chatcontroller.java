package com.cyberpet.controller;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.cyberpet.annotation.RateLimit;
import com.cyberpet.model.ChatMessage;
import com.cyberpet.service.ChatHistoryService;
import com.cyberpet.service.Chatservice;
import com.cyberpet.service.EmbeddingService;
import com.cyberpet.service.MemoryVectorStore;
import com.cyberpet.service.TtsService;

/**
 * 聊天接口控制器（多用户架构）。
 *
 * <p>支持通过 Header {@code X-User-Id} 或 Query Param {@code userId}
 * 传递用户身份，实现多用户聊天隔离。</p>
 *
 * <p>提供基于 SSE 的流式聊天接口，集成 RAG 长期记忆索引。
 * 每次 SSE 对话完成后自动将消息持久化到数据库，并异步索引到向量库。</p>
 */
@Controller
@RequestMapping("/api")
@CrossOrigin("*")
public class Chatcontroller {

    private final Chatservice chatservice;
    private final TtsService ttsService;
    private final ChatHistoryService chatHistoryService;
    private final EmbeddingService embeddingService;
    private final MemoryVectorStore vectorStore;

    public Chatcontroller(Chatservice chatservice, TtsService ttsService,
                          ChatHistoryService chatHistoryService,
                          EmbeddingService embeddingService,
                          MemoryVectorStore vectorStore) {
        this.chatservice = chatservice;
        this.ttsService = ttsService;
        this.chatHistoryService = chatHistoryService;
        this.embeddingService = embeddingService;
        this.vectorStore = vectorStore;
    }

    /**
     * 聊天测试页面入口。
     */
    @GetMapping("/text-chat")
    public String chatPage() {
        return "forward:/test-chat.html";
    }

    /**
     * 流式聊天接口（多用户版）。
     *
     * <p>通过 Header {@code X-User-Id} 或 Query Param {@code userId} 标识用户。
     * 未传递时使用默认用户 ID=1 向后兼容。</p>
     *
     * <p>对话完成后自动保存 user + assistant 两条消息到数据库。</p>
     *
     * @param request 包含 {@code message} 字段的请求体 Map
     * @param userIdHeader 通过 Header 传递的用户 ID
     * @param userIdParam  通过 Query Param 传递的用户 ID
     * @return SseEmitter
     */
    @RateLimit(key = "text-chat", limit = 20, windowSeconds = 60,
               message = "说话太快啦，休息一下再和我说吧喵~")
    @PostMapping(value = "/text-chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @ResponseBody
    public SseEmitter textChat(@RequestBody Map<String, Object> request,
                               @RequestHeader(value = "X-User-Id", required = false) Long userIdHeader,
                               @RequestParam(value = "userId", required = false) Long userIdParam) {
        Long userId = resolveUserId(userIdHeader, userIdParam);
        String text = (String) request.get("message");
        SseEmitter emitter = new SseEmitter(300000L);

        if (text == null || text.isBlank()) {
            sendAndComplete(emitter, "呜，我没听清你说什么呢~");
            return emitter;
        }

        long now = System.currentTimeMillis();
        // 保存用户消息
        ChatMessage userMsg = new ChatMessage("user", text, now);
        chatHistoryService.append(userId, userMsg);

        // 累积 AI 回复
        StringBuilder fullReply = new StringBuilder();

        // 加载该用户的历史上下文
        List<ChatMessage> history = chatHistoryService.loadAll(userId);
        chatservice.chatStream(text, history).subscribe(
                chunk -> {
                    fullReply.append(chunk);
                    try {
                        emitter.send(chunk);
                    } catch (IOException e) {
                        emitter.completeWithError(e);
                    }
                },
                error -> {
                    System.err.println("[Chat] AI 调用失败: " + error.getMessage());
                    error.printStackTrace();
                    try {
                        emitter.send("呜，后端出错了：" + error.getMessage());
                    } catch (IOException ignored) {}
                    emitter.completeWithError(error);
                },
                () -> {
                    // 保存 AI 回复
                    String replyText = fullReply.toString();
                    ChatMessage aiMsg = new ChatMessage("assistant", replyText, System.currentTimeMillis());
                    chatHistoryService.append(userId, aiMsg);

                    sendAndComplete(emitter, "[DONE]");
                    // RAG 异步索引
                    indexConversationAsync(text, replyText);
                }
        );

        return emitter;
    }

    /**
     * 解析用户 ID：优先取 Header，其次 Query Param，都没有则使用默认值 1。
     */
    private Long resolveUserId(Long header, Long param) {
        if (header != null) return header;
        if (param != null) return param;
        return ChatHistoryService.DEFAULT_USER_ID;
    }

    /**
     * 异步将一轮对话存入向量记忆库。
     */
    private void indexConversationAsync(String userMessage, String aiReply) {
        if (userMessage == null || aiReply == null) return;
        String memoryText = "用户: " + userMessage + "\n小黑: " + aiReply;
        if (memoryText.length() < 5) return;

        CompletableFuture.runAsync(() -> {
            try {
                float[] embedding = embeddingService.embed(memoryText);
                if (embedding.length > 0) {
                    vectorStore.add(memoryText, embedding);
                }
            } catch (Exception e) {
                System.err.println("[RAG] 异步索引失败: " + e.getMessage());
            }
        });
    }

    private void sendAndComplete(SseEmitter emitter, String data) {
        try {
            emitter.send(data);
        } catch (IOException e) {
            emitter.completeWithError(e);
            return;
        }
        emitter.complete();
    }

    /**
     * TTS 语音合成接口。
     */
    @PostMapping("/tts")
    @ResponseBody
    public ResponseEntity<byte[]> tts(@RequestBody Map<String, Object> request) {
        String text = (String) request.get("text");
        if (text == null || text.isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        try {
            byte[] audio = ttsService.synthesize(text);
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType("audio/mpeg"))
                    .body(audio);
        } catch (Exception e) {
            StringWriter sw = new StringWriter();
            e.printStackTrace(new PrintWriter(sw));
            String errMsg = sw.toString();
            System.err.println("[TTS] 合成失败:\n" + errMsg);
            return ResponseEntity.internalServerError()
                    .contentType(MediaType.TEXT_PLAIN)
                    .body(("TTS_ERROR:\n" + errMsg).getBytes());
        }
    }

    // ==================== 聊天历史 API（多用户版） ====================

    /**
     * 加载指定用户的聊天历史。
     *
     * @param userIdHeader 通过 Header 传递的用户 ID
     * @param userIdParam  通过 Query Param 传递的用户 ID
     * @return 聊天历史消息列表
     */
    @GetMapping("/chat-history")
    @ResponseBody
    public ResponseEntity<List<ChatMessage>> loadHistory(
            @RequestHeader(value = "X-User-Id", required = false) Long userIdHeader,
            @RequestParam(value = "userId", required = false) Long userIdParam) {
        try {
            Long userId = resolveUserId(userIdHeader, userIdParam);
            List<ChatMessage> history = chatHistoryService.loadAll(userId);
            return ResponseEntity.ok(history);
        } catch (Exception e) {
            System.err.println("[ChatHistory] 加载失败: " + e.getMessage());
            return ResponseEntity.internalServerError().build();
        }
    }

    /**
     * 保存（替换）指定用户的聊天历史。
     */
    @PostMapping("/chat-history")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> saveHistory(
            @RequestBody List<ChatMessage> messages,
            @RequestHeader(value = "X-User-Id", required = false) Long userIdHeader,
            @RequestParam(value = "userId", required = false) Long userIdParam) {
        try {
            Long userId = resolveUserId(userIdHeader, userIdParam);
            chatHistoryService.saveAll(userId, messages);
            return ResponseEntity.ok(Map.of("ok", true, "count", messages.size()));
        } catch (Exception e) {
            System.err.println("[ChatHistory] 保存失败: " + e.getMessage());
            return ResponseEntity.ok(Map.of("ok", false, "error", e.getMessage()));
        }
    }

    /**
     * 清空指定用户的聊天历史。
     */
    @DeleteMapping("/chat-history")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> clearHistory(
            @RequestHeader(value = "X-User-Id", required = false) Long userIdHeader,
            @RequestParam(value = "userId", required = false) Long userIdParam) {
        try {
            Long userId = resolveUserId(userIdHeader, userIdParam);
            chatHistoryService.clear(userId);
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (Exception e) {
            System.err.println("[ChatHistory] 清空失败: " + e.getMessage());
            return ResponseEntity.ok(Map.of("ok", false, "error", e.getMessage()));
        }
    }
}
