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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.cyberpet.annotation.RateLimit;
import com.cyberpet.model.ChatMessage;
import com.cyberpet.security.SecurityUtil;
import com.cyberpet.service.ChatHistoryService;
import com.cyberpet.service.Chatservice;
import com.cyberpet.service.EmbeddingService;
import com.cyberpet.service.MemoryVectorStore;
import com.cyberpet.service.TtsService;

/**
 * 聊天接口控制器（JWT 多用户架构）。
 *
 * <p>用户身份通过 JWT Token（{@code Authorization: Bearer <token>}）传递，
 * 经 {@link com.cyberpet.security.JwtAuthenticationFilter} 解析后
 * 注入 SecurityContext，Controller 通过 {@link SecurityUtil#getCurrentUserId()}
 * 获取当前用户 ID，实现不同用户的聊天历史隔离。</p>
 *
 * <p>提供基于 SSE 的流式聊天接口，集成 RAG 长期记忆索引。
 * 每次 SSE 对话完成后自动将消息持久化到数据库，并异步索引到向量库。</p>
 */
@Controller
@RequestMapping("/api")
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
     * 流式聊天接口（JWT 认证版）。
     *
     * <p>从 SecurityContext 中获取当前登录用户 ID，
     * 对话完成后自动保存 user + assistant 两条消息到数据库。</p>
     *
     * @param request 包含 {@code message} 字段的请求体 Map
     * @return SseEmitter
     */
    @RateLimit(key = "text-chat", limit = 20, windowSeconds = 60,
               message = "说话太快啦，休息一下再和我说吧喵~")
    @PostMapping(value = "/text-chat")
    @ResponseBody
    public ResponseEntity<Map<String, String>> textChat(@RequestBody Map<String, Object> request) {
        Long userId = SecurityUtil.getCurrentUserId();
        String text = (String) request.get("message");

        if (text == null || text.isBlank()) {
            return ResponseEntity.ok(Map.of("reply", "呜，我没听清你说什么呢~"));
        }

        String reply;
        try {
            long now = System.currentTimeMillis();
            chatHistoryService.append(userId, new ChatMessage("user", text, now));

            List<ChatMessage> history = chatHistoryService.loadAll(userId);

            // 同步收集流式结果为完整字符串，避免 SSE chunked encoding 在 Electron 中中断
            List<String> chunks = chatservice.chatStream(text, history).collectList().block();
            reply = chunks == null ? "" : String.join("", chunks);
            if (reply.isBlank()) {
                reply = "喵~我现在脑子有点晕，稍后再陪你聊天哦。";
            }
        } catch (Exception e) {
            System.err.println("[Chat] textChat 调用失败:");
            e.printStackTrace();
            reply = "喵~我现在脑子有点晕，稍后再陪你聊天哦。";
        }

        try {
            chatHistoryService.append(userId, new ChatMessage("assistant", reply, System.currentTimeMillis()));
        } catch (Exception ignored) {}

        indexConversationAsync(text, reply);

        return ResponseEntity.ok(Map.of("reply", reply));
    }

    /**
     * 安全关闭 SSE Emitter，任何 IOException 都只记录日志，不再向前端返回 500。
     */
    private void safeComplete(SseEmitter emitter) {
        try {
            emitter.send("[DONE]");
        } catch (IOException e) {
            System.err.println("[Chat] 发送 [DONE] 失败，直接关闭: " + e.getMessage());
        }
        emitter.complete();
    }

    /**
     * 异步将一轮对话存入向量记忆库。
     */
    private void indexConversationAsync(String userMessage, String aiReply) {
        if (userMessage == null || aiReply == null) return;
        String memoryText = "用户: " + userMessage + "\n白厄: " + aiReply;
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

    // ==================== 聊天历史 API（JWT 认证版） ====================

    /**
     * 加载当前登录用户的聊天历史。
     *
     * @return 聊天历史消息列表
     */
    @GetMapping("/chat-history")
    @ResponseBody
    public ResponseEntity<List<ChatMessage>> loadHistory() {
        try {
            Long userId = SecurityUtil.getCurrentUserId();
            List<ChatMessage> history = chatHistoryService.loadAll(userId);
            return ResponseEntity.ok(history);
        } catch (Exception e) {
            System.err.println("[ChatHistory] 加载失败: " + e.getMessage());
            return ResponseEntity.internalServerError().build();
        }
    }

    /**
     * 保存（替换）当前登录用户的聊天历史。
     */
    @PostMapping("/chat-history")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> saveHistory(
            @RequestBody List<ChatMessage> messages) {
        try {
            Long userId = SecurityUtil.getCurrentUserId();
            chatHistoryService.saveAll(userId, messages);
            return ResponseEntity.ok(Map.of("ok", true, "count", messages.size()));
        } catch (Exception e) {
            System.err.println("[ChatHistory] 保存失败: " + e.getMessage());
            return ResponseEntity.ok(Map.of("ok", false, "error", e.getMessage()));
        }
    }

    /**
     * 清空当前登录用户的聊天历史。
     *
     * <p>同步清空两处存储：
     * <ul>
     *   <li>MySQL 数据库中的聊天消息（{@link ChatHistoryService#clear(Long)}）</li>
     *   <li>RAG 向量记忆（{@link MemoryVectorStore#clear()}，持久化在 rag-memory.json）</li>
     * </ul>
     * 这样用户点击"清空聊天记录"后，下次重启后端不会再加载到旧的向量记忆。</p>
     */
    @DeleteMapping("/chat-history")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> clearHistory() {
        try {
            Long userId = SecurityUtil.getCurrentUserId();
            // 1. 清空数据库中的聊天历史
            chatHistoryService.clear(userId);
            // 2. 同步清空 RAG 向量记忆（内存 + rag-memory.json 文件）
            //    注意：当前 RAG 没有按用户隔离，单用户场景下直接全清即可
            vectorStore.clear();
            return ResponseEntity.ok(Map.of("ok", true));
        } catch (Exception e) {
            System.err.println("[ChatHistory] 清空失败: " + e.getMessage());
            return ResponseEntity.ok(Map.of("ok", false, "error", e.getMessage()));
        }
    }
}
