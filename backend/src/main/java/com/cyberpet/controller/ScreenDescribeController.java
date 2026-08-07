package com.cyberpet.controller;

import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

/**
 * 屏幕/图片描述功能 Controller。
 *
 * <p>接收前端上传的截图，调用百炼视觉多模态模型（qwen-vl-max）
 * 生成中文描述文本，让桌宠"看一眼屏幕"。</p>
 *
 * <p>设计：本接口需要登录（带 JWT），但不在 SecurityConfig 白名单中。
 * 上传的图片只临时用于模型推理，不在服务端持久化。</p>
 */
@RestController
@RequestMapping("/api")
public class ScreenDescribeController {

    /** 视觉多模态模型 Bean（来自 AiConfig.visionChatModel） */
    private final ChatModel visionChatModel;

    /** 内置默认提问，让模型描述屏幕内容 */
    private static final String DEFAULT_PROMPT =
            "请用简短活泼的中文描述这张屏幕截图：主要的应用窗口、可见的文字内容、用户大概在做什么。" +
                    "150 字以内，第一人称视角（白厄你看到的），不要用 Markdown 列表。";

    public ScreenDescribeController(@Qualifier("visionChatModel") ChatModel visionChatModel) {
        this.visionChatModel = visionChatModel;
    }

    /**
     * 上传截图并获取 AI 描述。
     *
     * @param image    截图文件（PNG/JPG）
     * @param question 可选的自定义提问（如"屏幕上的错误信息是什么"），为空时用内置默认提问
     * @return {@code {ok, description}} 或 {@code {ok:false, error}}
     */
    @PostMapping(value = "/screen-describe", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> describeScreen(
            @RequestParam("image") MultipartFile image,
            @RequestParam(value = "question", required = false) String question) {

        if (image == null || image.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("ok", false, "error", "截图不能为空"));
        }

        String contentType = image.getContentType();
        if (contentType == null || !contentType.startsWith("image/")) {
            contentType = "image/png";
        }

        try {
            // 构造 Spring AI 的 Media 对象，用 InputStreamResource 包装
            org.springframework.core.io.InputStreamResource resource =
                    new org.springframework.core.io.InputStreamResource(image.getInputStream(), image.getOriginalFilename());

            // Media 构造器签名 (MimeType, Resource)
            Media imageMedia = new Media(
                    MimeTypeUtils.parseMimeType(contentType),
                    resource
            );

            String userPrompt = (question == null || question.isBlank()) ? DEFAULT_PROMPT : question;
            // Spring AI 1.0 UserMessage 用 builder 构造带图片的消息
            UserMessage userMessage = UserMessage.builder()
                    .text(userPrompt)
                    .media(imageMedia)
                    .build();

            // 同步调用视觉模型（流式不太适用于图片描述场景，这里阻塞等待结果）
            ChatResponse response = visionChatModel.call(new Prompt(userMessage));
            String description = response.getResult().getOutput().getText();

            if (description == null || description.isBlank()) {
                return ResponseEntity.ok(Map.of("ok", false, "error", "瞄了一眼但没看明白"));
            }
            return ResponseEntity.ok(Map.of("ok", true, "description", description.trim()));

        } catch (IOException e) {
            System.err.println("[ScreenDescribe] 读取上传图片失败: " + e.getMessage());
            return ResponseEntity.internalServerError()
                    .body(Map.of("ok", false, "error", "读取截图失败"));
        } catch (Exception e) {
            System.err.println("[ScreenDescribe] 视觉模型调用失败: " + e.getMessage());
            return ResponseEntity.internalServerError()
                    .body(Map.of("ok", false, "error", "瞄一眼失败了…稍后再试"));
        }
    }
}