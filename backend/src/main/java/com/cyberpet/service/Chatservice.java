package com.cyberpet.service;

import java.util.Collections;
import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.annotation.Value;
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
 * @author cyberpet
 */
@Service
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
     * @param userMessage 当前用户输入的文本内容
     * @param history     历史消息列表（role 为 user 或 assistant）
     * @return 流式返回的 AI 生成内容
     */
    public Flux<String> chatStream(String userMessage, List<ChatMessage> history) {
        var prompt = chatClient.prompt();

        // ===== 1. RAG 长期记忆检索 =====
        String ragContext = retrieveContext(userMessage);
        if (ragContext != null && !ragContext.isEmpty()) {
            prompt.system("【记忆召回】以下是你与主人过去相关的对话记忆。"
                    + "请在回复中自然地参考这些内容，让主人感受到你记得之前的事，但不要生硬地逐字复述：\n\n"
                    + ragContext);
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

        return prompt.user(userMessage).stream().content();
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
}
