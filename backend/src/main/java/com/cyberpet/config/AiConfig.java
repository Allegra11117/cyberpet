package com.cyberpet.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
public class AiConfig {

    @Value("${spring.ai.openai.api-key}")
    private String apiKey;

    @Value("${spring.ai.openai.base-url}")
    private String baseUrl;

    @Value("${spring.ai.openai.chat.options.model}")
    private String model;

    /** 视觉多模态模型，用于"描述当前屏幕"功能 */
    @Value("${cyberpet.vision.model:qwen-vl-max}")
    private String visionModel;

    @Bean
    OpenAiApi openAiApi() {
        return OpenAiApi.builder()
                .baseUrl(baseUrl)
                .apiKey(apiKey)
                .build();
    }

    /**
     * 主文本对话模型 Bean（qwen-turbo）。
     * 标记为 {@link Primary} 以便多个同类型 Bean 时默认注入这个。
     */
    @Bean
    @Primary
    OpenAiChatModel openAiChatModel(OpenAiApi openAiApi) {
        return OpenAiChatModel.builder()
                .openAiApi(openAiApi)
                .defaultOptions(OpenAiChatOptions.builder().model(model).build())
                .build();
    }

    /**
     * 视觉多模态模型 Bean（qwen-vl-max）。
     * <p>与主对话模型共用同一 {@link OpenAiApi}（同 API Key、同 base-url），
     * 但通过不同 model 参数指定支持图像输入的 qwen-vl-max。
     * 在 {@link com.cyberpet.controller.ScreenDescribeController} 中通过
     * {@code @Qualifier("visionChatModel")} 注入使用。</p>
     */
    @Bean(name = "visionChatModel")
    OpenAiChatModel visionChatModel(OpenAiApi openAiApi) {
        return OpenAiChatModel.builder()
                .openAiApi(openAiApi)
                .defaultOptions(OpenAiChatOptions.builder().model(visionModel).build())
                .build();
    }

    @Bean
    ChatClient.Builder chatClientBuilder(ChatModel chatModel) {
        return ChatClient.builder(chatModel);
    }
}