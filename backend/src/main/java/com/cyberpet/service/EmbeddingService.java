package com.cyberpet.service;

import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Embedding 向量化服务。
 *
 * <p>通过阿里云百炼 OpenAI 兼容接口调用 text-embedding-v3 模型，
 * 将文本转换为浮点数向量，供 RAG 检索使用。
 * 复用已有 API Key，无需额外配置密钥。</p>
 */
@Service
public class EmbeddingService {

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String model;

    public EmbeddingService(
            @Value("${spring.ai.openai.base-url}") String baseUrl,
            @Value("${spring.ai.openai.api-key}") String apiKey,
            @Value("${spring.ai.openai.embedding.model:text-embedding-v3}") String model) {
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .build();
        this.objectMapper = new ObjectMapper();
        this.model = model;
    }

    /**
     * 将单段文本转化为 Embedding 向量。
     *
     * @param text 待向量化的文本
     * @return float[] 向量，请求失败时返回长度为 0 的数组
     */
    public float[] embed(String text) {
        if (text == null || text.isBlank()) {
            return new float[0];
        }
        try {
            Map<String, Object> body = Map.of(
                    "model", model,
                    "input", text
            );
            String resp = restClient.post()
                    .uri("/v1/embeddings")
                    .body(body)
                    .retrieve()
                    .body(String.class);

            JsonNode root = objectMapper.readTree(resp);
            JsonNode data = root.path("data");
            if (!data.isArray() || data.isEmpty()) {
                System.err.println("[Embedding] 响应无 data 数组，原文: " + text.substring(0, Math.min(50, text.length())));
                return new float[0];
            }
            JsonNode embedding = data.get(0).path("embedding");
            float[] result = new float[embedding.size()];
            for (int i = 0; i < embedding.size(); i++) {
                result[i] = (float) embedding.get(i).asDouble();
            }
            return result;
        } catch (Exception e) {
            System.err.println("[Embedding] 向量化失败: " + e.getMessage());
            return new float[0];
        }
    }
}
