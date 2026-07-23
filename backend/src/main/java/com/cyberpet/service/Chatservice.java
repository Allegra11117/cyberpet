package com.cyberpet.service;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/**
 * AI 对话核心服务类。
 *
 * <p>封装调用 AI 模型的业务逻辑，通过构造器注入 {@link ChatClient.Builder}
 * 构建 {@link ChatClient} 实例，并加载桌宠人设系统提示词，
 * 对外提供流式聊天方法供 Controller 层调用。</p>
 *
 * @author cyberpet
 */
@Service
public class Chatservice {

    /** 构建完成的 ChatClient 实例，线程安全，可复用 */
    private final ChatClient chatClient;

    /**
     * 构造器注入，构建 ChatClient 并加载系统提示词（桌宠人设）。
     *
     * <p>在构造阶段将 {@code systemPrompt} 设置为默认系统提示词，
     * 后续每次对话均自动携带该人设。</p>
     *
     * @param builder      自动注入的 ChatClient.Builder Bean（由 AiConfig 提供）
     * @param systemPrompt 从 {@code application.properties} 中
     *                     {@code bailian.system-prompt} 配置项读取的桌宠人设文本
     */
    public Chatservice(ChatClient.Builder builder,
                       @Value("${bailian.system-prompt}") String systemPrompt) {
        this.chatClient = builder.defaultSystem(systemPrompt).build();
    }

    /**
     * 流式聊天方法。
     *
     * <p>接收用户输入的文本消息，调用 AI 模型并以响应式流（Server-Sent Events 风格）
     * 逐 token 返回生成内容，适合前端实时展示打字效果。</p>
     *
     * @param userMessage 用户输入的文本内容
     * @return 流式返回的 AI 生成内容，类型为 {@link Flux}{@code <String>}
     */
    public Flux<String> chatStream(String userMessage) {
        return chatClient.prompt()
                .user(userMessage)
                .stream()
                .content();
    }
}
