package com.cyberpet.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.Map;

/**
 * 阿里云百炼 TTS 语音合成服务。
 *
 * <p>依次尝试多种端点签名，任一成功即返回 MP3 字节数组。</p>
 */
@Service
public class TtsService {

    @Value("${spring.ai.openai.api-key}")
    private String apiKey;

    /** 复刻音色绑定的合成模型（创建音色时的 target_model，必须与合成模型一致） */
    @Value("${cyberpet.tts.model:qwen3-tts-vc-2026-01-22}")
    private String ttsModel;

    /** 白厄复刻音色 voice_id */
    @Value("${cyberpet.tts.voice:qwen-tts-vc-baie-voice-20260727225829169-1fd3}")
    private String ttsVoice;

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final ObjectMapper objectMapper = new ObjectMapper();

    // 候选端点及其请求体构造器
    @FunctionalInterface
    private interface BodyBuilder {
        String build(String text) throws Exception;
    }

    private static class Endpoint {
        final String url;
        final BodyBuilder body;
        final boolean isBinaryResponse; // true → 直接返回二进制 MP3
        Endpoint(String url, BodyBuilder body, boolean isBinary) {
            this.url = url; this.body = body; this.isBinaryResponse = isBinary;
        }
    }

    public byte[] synthesize(String text) throws Exception {
        System.out.println("[TTS] 合成文本: " + text);
        Exception lastErr = null;

        // 2026-07-27 改用「白厄声音复刻」音色：
        // - 复刻音色绑定 qwen3-tts-vc-2026-01-22（target_model 须与合成模型完全一致）
        // - 请求仅需 input.text + input.voice，无需 language_type
        // - 返回为 24kHz WAV（output.audio.url），extractAudioFromJson 已兼容下载
        Endpoint[] endpoints = {
            // 方案 A：白厄复刻音色（模型/音色见 application.properties 的 cyberpet.tts.*）
            new Endpoint(
                "https://dashscope.aliyuncs.com/api/v1/services/aigc/multimodal-generation/generation",
                t -> objectMapper.writeValueAsString(Map.of(
                    "model", ttsModel,
                    "input", Map.of("text", t, "voice", ttsVoice)
                )),
                false
            ),
            // 方案 B：旧版 qwen-tts（voice 放 parameters 的兼容写法）
            new Endpoint(
                "https://dashscope.aliyuncs.com/api/v1/services/aigc/multimodal-generation/generation",
                t -> objectMapper.writeValueAsString(Map.of(
                    "model", "qwen-tts",
                    "input", Map.of("text", t),
                    "parameters", Map.of("voice", "Ethan", "format", "mp3")
                )),
                false
            ),
        };

        for (Endpoint ep : endpoints) {
            try {
                System.out.println("[TTS] 尝试: " + ep.url);
                return callEndpoint(ep, text);
            } catch (Exception e) {
                lastErr = e;
                System.err.println("[TTS] 失败 (" + ep.url + "): " + e.getMessage());
            }
        }

        throw new RuntimeException("TTS 所有端点均不可用", lastErr);
    }

    private byte[] callEndpoint(Endpoint ep, String text) throws Exception {
        String body = ep.body.build(text);

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(ep.url))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        if (ep.isBinaryResponse) {
            HttpResponse<byte[]> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() != 200) {
                String err = new String(resp.body());
                throw new RuntimeException("HTTP " + resp.statusCode() + ": " + err);
            }
            return resp.body();
        } else {
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() != 200) {
                throw new RuntimeException("HTTP " + resp.statusCode() + ": " + resp.body());
            }
            return extractAudioFromJson(resp.body());
        }
    }

    private byte[] extractAudioFromJson(String json) throws Exception {
        JsonNode root = objectMapper.readTree(json);

        // 尝试多种 JSON 路径提取 base64 音频
        String[] paths = {
            "output.audio.data",
            "output.choices[0].message.audio.data",
            "output.audio.url",
            "data"
        };

        for (String path : paths) {
            String b64 = resolveJsonPath(root, path);
            if (b64 != null && !b64.isBlank()) {
                if (b64.startsWith("http")) {
                    // 是 URL，下载
                    HttpRequest dl = HttpRequest.newBuilder().uri(URI.create(b64)).GET().build();
                    HttpResponse<byte[]> dlResp = httpClient.send(dl, HttpResponse.BodyHandlers.ofByteArray());
                    return dlResp.body();
                }
                return Base64.getDecoder().decode(b64);
            }
        }

        throw new RuntimeException("无法从响应中提取音频数据: " + json);
    }

    private String resolveJsonPath(JsonNode root, String path) {
        String[] parts = path.split("\\.");
        JsonNode current = root;
        for (String part : parts) {
            if (part.contains("[") && part.contains("]")) {
                // 数组索引，如 "choices[0]"
                String name = part.substring(0, part.indexOf('['));
                int idx = Integer.parseInt(part.substring(part.indexOf('[') + 1, part.indexOf(']')));
                current = current.path(name);
                if (current.isArray() && idx < current.size()) {
                    current = current.get(idx);
                } else {
                    return null;
                }
            } else {
                current = current.path(part);
            }
            if (current.isMissingNode()) return null;
        }
        return current.asText(null);
    }
}
