package com.cyberpet.controller;

import java.io.IOException;
import java.util.Map;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.cyberpet.service.Chatservice;

/**
 * 聊天接口控制器。
 *
 * <p>提供基于 SSE（Server-Sent Events）的流式聊天接口，
 * 使用 {@link SseEmitter} 将大模型流式输出的每个字/词
 * 逐块推送给前端，并在结束时发送 {@code [DONE]} 关闭连接。</p>
 *
 * @author cyberpet
 */
@Controller
@RequestMapping("/api")
@CrossOrigin("*")
public class Chatcontroller {

    /** AI 对话核心服务，提供流式聊天能力 */
    private final Chatservice chatservice;

    /**
     * 构造器注入 ChatService。
     *
     * @param chatservice 自动注入的 ChatService Bean
     */
    public Chatcontroller(Chatservice chatservice) {
        this.chatservice = chatservice;
    }

    /**
     * 聊天测试页面入口。
     *
     * <p>浏览器直接访问 {@code /api/text-chat} 时，
     * 服务端转发到静态资源 {@code /test-chat.html}，
     * 从而打开桌面宠物对话测试页面。</p>
     *
     * @return 转发到 test-chat.html 的视图名
     */
    @GetMapping("/text-chat")
    public String chatPage() {
        return "forward:/test-chat.html";
    }

    /**
     * 流式聊天接口。
     *
     * <p>接收 JSON 格式的用户消息，通过 {@link SseEmitter} 逐 token 推送 AI 回复。
     * 空消息直接发送 {@code [DONE]} 并关闭连接；
     * 正常消息则订阅 {@link Chatservice#chatStream(String)} 响应式流，
     * 每收到一个字/词就调用 {@link SseEmitter#send(Object)} 推送给前端，
     * 流结束或发生异常时发送 {@code [DONE]} 并 {@link SseEmitter#complete()} 关闭连接。</p>
     *
     * @param request 包含 {@code text} 字段的请求体 Map
     * @return SseEmitter，由 Spring MVC 异步管理其生命周期
     */
    @PostMapping(value = "/text-chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @ResponseBody
    public SseEmitter textChat(@RequestBody Map<String, Object> request) {
        String text = (String) request.get("message");
        SseEmitter emitter = new SseEmitter(300000L);

        if (text == null || text.isBlank()) {
            sendAndComplete(emitter, "呜，我没听清你说什么呢~");
            return emitter;
        }

        chatservice.chatStream(text).subscribe(
                chunk -> {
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
                    } catch (IOException ignored) {
                    }
                    emitter.completeWithError(error);
                },
                () -> sendAndComplete(emitter, "[DONE]")
        );

        return emitter;
    }

    /**
     * 安全地向 SseEmitter 发送数据并关闭连接。
     *
     * <p>先调用 {@link SseEmitter#send(Object)} 发送数据，
     * 然后调用 {@link SseEmitter#complete()} 关闭 SSE 连接。
     * 若发送过程中发生 IO 异常，则以异常方式完成。</p>
     *
     * @param emitter SSE 发射器
     * @param data    待发送的数据
     */
    private void sendAndComplete(SseEmitter emitter, String data) {
        try {
            emitter.send(data);
        } catch (IOException e) {
            emitter.completeWithError(e);
            return;
        }
        emitter.complete();
    }
}
