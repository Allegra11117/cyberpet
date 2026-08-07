package com.cyberpet.service;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.retry.annotation.Backoff;
import org.springframework.retry.annotation.EnableRetry;
import org.springframework.retry.annotation.Recover;
import org.springframework.retry.annotation.Retryable;
import org.springframework.stereotype.Service;

import com.cyberpet.model.ChatMessage;

import reactor.core.publisher.Flux;

/**
 * AI 对话核心服务类。
 *
 * <p>封装调用 AI 模型的业务逻辑，通过构造器注入 {@link ChatClient.Builder}
 * 构建 {@link ChatClient} 实例，并加载桌宠人设系统提示词，
 * 对外提供流式聊天方法供 Controller 层调用。</p>
 *
 * <p>含 RAG 长期记忆：每次对话前，从向量库检索与当前输入相关的历史记忆，
 * 作为额外 System 指令注入，使桌宠具备跨会话的记忆能力。</p>
 *
 * <p>含 Spring Retry 降级机制：LLM 调用失败时自动重试（最多 2 次，指数退避），
 * 全部失败后返回预设的兜底话术，避免前端直接报错崩溃。</p>
 *
 * @author cyberpet
 */
@Service
@EnableRetry
public class Chatservice {

    /** 构建完成的 ChatClient 实例，线程安全，可复用 */
    private final ChatClient chatClient;

    /** RAG 向量存储服务（长期记忆） */
    private final MemoryVectorStore vectorStore;

    /** Embedding 向量化服务 */
    private final EmbeddingService embeddingService;

    /**
     * 构造器注入，构建 ChatClient 并加载系统提示词（桌宠人设）。
     *
     * @param builder      自动注入的 ChatClient.Builder Bean
     * @param systemPrompt 桌宠人设文本（application.properties 中 bailian.system-prompt）
     * @param vectorStore  RAG 向量存储
     * @param embeddingService Embedding 服务
     */
    public Chatservice(ChatClient.Builder builder,
                       @Value("${bailian.system-prompt}") String systemPrompt,
                       MemoryVectorStore vectorStore,
                       EmbeddingService embeddingService) {
        this.chatClient = builder.defaultSystem(systemPrompt).build();
        this.vectorStore = vectorStore;
        this.embeddingService = embeddingService;
    }

    /**
     * 流式聊天方法（无短期上下文，兼容旧调用）。
     *
     * <p>仍会执行 RAG 长期记忆检索。</p>
     *
     * @param userMessage 用户输入的文本内容
     * @return 流式返回的 AI 生成内容
     */
    public Flux<String> chatStream(String userMessage) {
        return chatStream(userMessage, Collections.emptyList());
    }

    /**
     * 流式聊天方法（带短期上下文 + RAG 长期记忆）。
     *
     * <p>执行顺序：
     * <ol>
     *   <li>RAG 检索：将用户输入向量化 → 在向量库中 Top-K 检索 → 命中记忆作为额外 System 指令注入</li>
     *   <li>短期上下文：追加最近 10 条历史消息（user/assistant 交替）</li>
     *   <li>调用 LLM 流式生成回复</li>
     * </ol>
     *
     * <p>LLM 调用受 Spring Retry 保护：失败时最多重试 2 次（指数退避 1s→2s），
     * 全部失败后通过 {@link #fallbackChatStream(String, List, Exception)} 返回兜底话术，
     * 保证前端永远不收到 500 错误。</p>
     *
     * @param userMessage 当前用户输入的文本内容
     * @param history     历史消息列表（role 为 user 或 assistant）
     * @return 流式返回的 AI 生成内容（正常或降级话术）
     */
    @Retryable(
        retryFor = { Exception.class },
        maxAttempts = 3,
        backoff = @Backoff(delay = 1000, multiplier = 2.0)
    )
    public Flux<String> chatStream(String userMessage, List<ChatMessage> history) {
        return doChatStream(userMessage, history);
    }

    /**
     * 实际执行 LLM 调用的内部方法。
     * <p>被 {@link #chatStream(String, List)} 的 {@code @Retryable} 代理保护。</p>
     */
    private Flux<String> doChatStream(String userMessage, List<ChatMessage> history) {
        var prompt = chatClient.prompt();

        // ===== 1. RAG 长期记忆检索 =====
        String ragContext = retrieveContext(userMessage);
        if (ragContext != null && !ragContext.isEmpty()) {
            prompt.system("【记忆召回】以下是你与主人过去相关的对话记忆。"
                    + "请在回复中自然地参考这些内容，让主人感受到你记得之前的事，但不要生硬地逐字复述：\n\n"
                    + ragContext);
        }

        // ===== 1.5 主人身份卡：从对话历史中确定性提取主人自称，作为强记忆注入 =====
        String userName = extractUserName(history);
        if (userName != null && !userName.isEmpty()) {
            prompt.system("【主人身份卡】主人告诉你他/她叫「" + userName + "」。"
                    + "当主人问起自己的名字、称呼或身份时，请直接、自然地说出「" + userName + "」，"
                    + "展现你记得主人。这是必须记住的关键信息，绝不能说忘记。");
        }

        // ===== 2. 短期上下文（最近 10 条消息） =====
        int contextLimit = 10;
        int start = Math.max(0, history.size() - contextLimit);
        for (int i = start; i < history.size(); i++) {
            ChatMessage msg = history.get(i);
            Message springMessage = switch (msg.getRole()) {
                case "assistant" -> new AssistantMessage(msg.getContent());
                case "user" -> new UserMessage(msg.getContent());
                default -> new UserMessage(msg.getContent());
            };
            prompt.messages(springMessage);
        }

        try {
            return prompt.user(userMessage).stream().content();
        } catch (Exception e) {
            System.err.println("[ChatService] doChatStream 构建失败: " + e.getMessage());
            e.printStackTrace();
            return Flux.error(e);
        }
    }

    /**
     * 降级恢复方法 —— 当所有重试均失败后调用。
     *
     * <p>返回预设的兜底话术 Flux，确保前端不报错崩溃。
     * 使用 {@code @Recover} 注解，方法签名必须与 {@code @Retryable} 方法一致
     * （返回类型 + 参数列表相同，额外追加 {@code Throwable} 作为第一个参数）。</p>
     *
     * @param e           原始异常
     * @param userMessage 用户输入（不使用，仅为匹配 Retryable 方法签名）
     * @param history     历史消息（不使用，仅为匹配 Retryable 方法签名）
     * @return 降级话术的 Flux
     */
    @Recover
    public Flux<String> fallbackChatStream(Exception e, String userMessage, List<ChatMessage> history) {
        System.err.println("[Chat] LLM 调用全部重试失败，触发降级: " + e.getMessage());
        return Flux.just("喵~我现在脑子有点晕，稍后再陪你聊天哦。");
    }

    /**
     * 从向量库检索与当前用户输入最相关的历史记忆。
     *
     * <p>流程：用户输入 → Embedding → 余弦相似度 Top-K → 格式化文本。
     * 任何步骤失败均静默降级，不影响正常对话。</p>
     *
     * @param query 用户当前的输入文本
     * @return 格式化的记忆文本，无匹配时返回 null
     */
    private String retrieveContext(String query) {
        try {
            if (!vectorStore.isAvailable() || vectorStore.size() == 0) {
                return null;
            }
            float[] queryEmbedding = embeddingService.embed(query);
            if (queryEmbedding.length == 0) return null;

            List<String> memories = vectorStore.search(queryEmbedding, 3);
            if (memories.isEmpty()) return null;

            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < memories.size(); i++) {
                sb.append(i + 1).append(". ").append(memories.get(i)).append("\n");
            }
            return sb.toString();
        } catch (Exception e) {
            System.err.println("[RAG] 检索失败（继续正常对话）: " + e.getMessage());
            return null;
        }
    }

    // ==================== 主人身份提取 ====================

    /**
     * 用于匹配主人自称的正则模式（按优先级排列）：
     *   1. 我的名字是/叫 X
     *   2. 我叫 X
     *   3. 叫我 X
     *   4. 我是 X
     */
    private static final Pattern[] NAME_PATTERNS = {
        Pattern.compile("我[的]?名字(?:叫|是)\\s*([^，。！？\\s,!?\\n]{1,20})"),
        Pattern.compile("我叫\\s*([^，。！？\\s,!?\\n]{1,20})"),
        Pattern.compile("叫我\\s*([^，。！？\\s,!?\\n]{1,20})"),
        Pattern.compile("我是\\s*([^，。！？\\s,!?\\n]{1,20})"),
    };

    /**
     * 问句前缀黑名单：用于过滤 "我叫什么名字"、"我是谁" 等问句，
     * 避免把 "什么名字"、"谁" 误识别为主人的名字。
     */
    private static final Set<String> QUESTION_PREFIXES = Set.of(
            "什么", "谁", "哪", "怎么", "咋", "几", "为何", "为什"
    );

    /**
     * 从历史消息中提取主人自称的名字。
     * <p>策略：按时间顺序遍历用户消息，对每条匹配所有模式，
     * 取最后一次有效（不是问句形式、且去除语气词尾巴）的结果，
     * 这样既支持后续修正（"其实我叫小红"），又不会被 "我叫什么名字" 污染。</p>
     */
    private String extractUserName(List<ChatMessage> history) {
        String name = null;
        for (ChatMessage m : history) {
            if (!"user".equals(m.getRole())) continue;
            String content = m.getContent();
            if (content == null) continue;
            for (Pattern p : NAME_PATTERNS) {
                Matcher matcher = p.matcher(content);
                while (matcher.find()) {
                    String cand = matcher.group(1).trim();
                    // 去除语气词尾巴（啊呢哦呀嘛吧）
                    cand = cand.replaceAll("[啊呢哦呀嘛吧]+$", "");
                    // 排除问句形式
                    boolean bad = false;
                    for (String q : QUESTION_PREFIXES) {
                        if (cand.startsWith(q)) { bad = true; break; }
                    }
                    if (!bad && !cand.isEmpty()) {
                        name = cand;
                    }
                }
            }
        }
        return name;
    }
}
