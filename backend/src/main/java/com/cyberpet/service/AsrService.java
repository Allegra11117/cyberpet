package com.cyberpet.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 阿里云百炼 Paraformer 实时语音识别服务。
 *
 * <p>后端作为代理：接收前端上传的 WAV 音频，通过 WebSocket 流式传给阿里 ASR，
 * 收集识别结果后返回文本。</p>
 */
@Service
public class AsrService {

    @Value("${spring.ai.openai.api-key}")
    private String apiKey;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private static final String ASR_WS_URL = "wss://dashscope.aliyuncs.com/api-ws/v1/inference/";
    private static final int CONNECT_TIMEOUT_SECONDS = 10;
    private static final int RECOGNIZE_TIMEOUT_SECONDS = 60;
    private static final int CHUNK_SIZE = 10240; // 320ms @ 16kHz 16bit mono

    public String recognize(byte[] audioData) throws Exception {
        CompletableFuture<String> resultFuture = new CompletableFuture<>();
        AsrWebSocketClient client = new AsrWebSocketClient(audioData, resultFuture);

        boolean connected = client.connectBlocking(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        if (!connected) {
            throw new RuntimeException("无法连接到阿里云语音识别服务");
        }

        try {
            return resultFuture.get(RECOGNIZE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            client.close();
            throw new RuntimeException("语音识别超时");
        }
    }

    private class AsrWebSocketClient extends WebSocketClient {

        private final byte[] audioData;
        private final CompletableFuture<String> resultFuture;
        private final String taskId;
        /**
         * 按 sentence_id 存储每句话的最新文本。
         * LinkedHashMap 保证遍历顺序=插入顺序，还原多句语音的先后关系。
         * 同 sentence_id 的中间结果会覆盖旧值，避免 "几 几点 几点了" 重复叠加。
         */
        private final java.util.LinkedHashMap<Integer, String> sentenceMap = new java.util.LinkedHashMap<>();
        private volatile boolean finishedSent = false;

        AsrWebSocketClient(byte[] audioData, CompletableFuture<String> resultFuture) {
            super(URI.create(ASR_WS_URL));
            this.audioData = audioData;
            this.resultFuture = resultFuture;
            this.taskId = UUID.randomUUID().toString();

            addHeader("Authorization", "Bearer " + apiKey);
            addHeader("user-agent", "cyberpet-asr");
            addHeader("X-DashScope-DataInspection", "enable");
        }

        @Override
        public void onOpen(ServerHandshake handshake) {
            System.out.println("[ASR] WebSocket 已连接，task_id=" + taskId);
            sendRunTask();
        }

        @Override
        public void onMessage(String message) {
            try {
                JsonNode root = objectMapper.readTree(message);
                JsonNode header = root.path("header");
                String event = header.path("event").asText("");

                switch (event) {
                    case "task-started":
                        streamAudio();
                        break;
                    case "result-generated":
                        appendResult(root);
                        break;
                    case "task-finished":
                        finish(0, null);
                        break;
                    case "task-failed":
                        String errCode = header.path("error_code").asText("Unknown");
                        String errMsg = header.path("error_message").asText("Unknown error");
                        finish(1, errCode + ": " + errMsg);
                        break;
                    default:
                        System.out.println("[ASR] 未处理事件: " + event);
                }
            } catch (Exception e) {
                finish(1, "解析消息失败: " + e.getMessage());
            }
        }

        @Override
        public void onClose(int code, String reason, boolean remote) {
            System.out.println("[ASR] WebSocket 关闭 code=" + code + " reason=" + reason);
            if (!resultFuture.isDone()) {
                finish(0, null);
            }
        }

        @Override
        public void onError(Exception ex) {
            System.err.println("[ASR] WebSocket 错误: " + ex.getMessage());
            finish(1, "WebSocket 错误: " + ex.getMessage());
        }

        private void sendRunTask() {
            try {
                String msg = objectMapper.writeValueAsString(Map.of(
                    "header", Map.of(
                        "action", "run-task",
                        "task_id", taskId,
                        "streaming", "duplex"
                    ),
                    "payload", Map.of(
                        "task_group", "audio",
                        "task", "asr",
                        "function", "recognition",
                        "model", "paraformer-realtime-v2",
                        "parameters", Map.of(
                            "format", "wav",
                            "sample_rate", 16000,
                            "disfluency_removal", true,
                            "punctuation_prediction", true,
                            "language_hint", "zh",
                            "enable_inverse_text_normalization", true
                        ),
                        "input", Map.of()
                    )
                ));
                send(msg);
                System.out.println("[ASR] 已发送 run-task");
            } catch (Exception e) {
                finish(1, "构造 run-task 失败: " + e.getMessage());
            }
        }

        private void streamAudio() {
            if (audioData == null || audioData.length == 0) {
                sendFinishTask();
                return;
            }

            new Thread(() -> {
                try {
                    int offset = 0;
                    while (offset < audioData.length) {
                        int len = Math.min(CHUNK_SIZE, audioData.length - offset);
                        byte[] chunk = new byte[len];
                        System.arraycopy(audioData, offset, chunk, 0, len);
                        send(chunk);
                        offset += len;
                        // 控制发送速率，模拟实时流
                        Thread.sleep(40);
                    }
                    sendFinishTask();
                } catch (Exception e) {
                    finish(1, "发送音频失败: " + e.getMessage());
                }
            }, "asr-audio-sender").start();
        }

        private void sendFinishTask() {
            if (finishedSent) return;
            finishedSent = true;
            try {
                String msg = objectMapper.writeValueAsString(Map.of(
                    "header", Map.of(
                        "action", "finish-task",
                        "task_id", taskId,
                        "streaming", "duplex"
                    ),
                    "payload", Map.of("input", Map.of())
                ));
                send(msg);
                System.out.println("[ASR] 已发送 finish-task");
            } catch (Exception e) {
                finish(1, "构造 finish-task 失败: " + e.getMessage());
            }
        }

        private void appendResult(JsonNode root) {
            JsonNode sentence = root.path("payload").path("output").path("sentence");
            if (sentence.isMissingNode()) return;
            String text = sentence.path("text").asText("");
            if (text.isBlank()) return;
            int sid = sentence.path("sentence_id").asInt(0);

            synchronized (sentenceMap) {
                // 同 sentence_id 的中间结果 → 覆盖旧值
                // 不同 sentence_id → 新增一句
                sentenceMap.put(sid, text);
            }
        }

        private void finish(int error, String errorMessage) {
            if (resultFuture.isDone()) return;
            close();
            if (error != 0) {
                resultFuture.completeExceptionally(new RuntimeException(errorMessage));
            } else {
                synchronized (sentenceMap) {
                    StringBuilder sb = new StringBuilder();
                    for (String s : sentenceMap.values()) {
                        if (sb.length() > 0) sb.append(" ");
                        sb.append(s);
                    }
                    resultFuture.complete(postProcessText(sb.toString().trim()));
                }
            }
        }
    }

    /**
     * 对 ASR 识别结果做后处理：
     * 1. 过滤句首无意义的英文单词/音节（呼吸声/杂音误识为英文）
     * 2. 过滤纯非中文内容
     * 3. 规范化空格与标点
     * 4. 合并相邻重复片段
     *
     * @param raw 原始识别文本
     * @return 处理后的文本
     */
    private String postProcessText(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String text = raw.trim();

        // ---- 1. 过滤句首无意义英文单词（ASR 将呼吸声/杂音幻听为英文） ----
        // 匹配：句首的常见幻觉词（大小写不敏感），支持后跟空格或逗号
        // We / we / Ah / ah / Oh / oh / Um / um / Uh / uh / Er / er / Hmm / hmm 等
        String halluPattern = "^(?i)(We|Ah|Oh|Um|Uh|Er|Hmm|Ugh|Huh|Eh|Mmm|Shh|Pff|Tsk|Pst|Well|So|And|But|Or|The|A|I)\\s*,?\\s*";
        text = text.replaceFirst(halluPattern, "").trim();

        // 也尝试匹配开头独立的单个大写英文字母（如 "W "、" A "）
        text = text.replaceFirst("^[A-Za-z]\\s+,?\\s*", "").trim();

        // ---- 2. 如果剩余内容完全不包含中文字符，返回空 ----
        if (!text.matches(".*[\\u4e00-\\u9fff\\u3400-\\u4dbf].*")) {
            // 可能是纯英文误识别或纯标点/符号
            return "";
        }

        // ---- 3. 去除多餘空格：中文之间不应有空格 ----
        // "你 好" → "你好"
        text = text.replaceAll("([\\u4e00-\\u9fff\\u3400-\\u4dbf])\\s+([\\u4e00-\\u9fff\\u3400-\\u4dbf])", "$1$2");

        // ---- 4. 规范化标点：多余连续相同标点合并 ----
        text = text.replaceAll("([，。！？、])\\1+", "$1");
        text = text.replaceAll("([.!,?])\\1+", "$1");

        // ---- 5. 合并相邻重复/前缀重复片段（兜底，核心逻辑已在 sentenceMap 覆盖中解决） ----
        String[] words = text.split("\\s+");
        if (words.length <= 1) {
            return text.trim();
        }

        java.util.List<String> result = new java.util.ArrayList<>();
        for (String word : words) {
            if (word.isBlank()) continue;
            if (result.isEmpty()) {
                result.add(word);
                continue;
            }
            String last = result.get(result.size() - 1);
            if (word.equals(last)) {
                continue;
            }
            if (word.startsWith(last) && word.length() > last.length()) {
                result.set(result.size() - 1, word);
                continue;
            }
            if (last.startsWith(word) && last.length() > word.length()) {
                continue;
            }
            result.add(word);
        }
        return String.join(" ", result).trim();
    }
}
