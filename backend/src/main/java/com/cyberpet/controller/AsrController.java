package com.cyberpet.controller;

import com.cyberpet.annotation.RateLimit;
import com.cyberpet.service.AsrService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * 语音识别接口：接收前端上传的 WAV 音频，返回识别文本。
 */
@RestController
@RequestMapping("/api")
@CrossOrigin("*")
public class AsrController {

    private final AsrService asrService;

    public AsrController(AsrService asrService) {
        this.asrService = asrService;
    }

    @RateLimit(key = "asr", limit = 20, windowSeconds = 60,
               message = "语音请求太频繁了，请稍后再试喵~")
    @PostMapping("/asr")
    public ResponseEntity<?> speechToText(@RequestParam("audio") MultipartFile audioFile) {
        if (audioFile == null || audioFile.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "音频文件为空"));
        }
        try {
            byte[] data = audioFile.getBytes();
            String text = asrService.recognize(data);
            return ResponseEntity.ok(Map.of("text", text));
        } catch (Exception e) {
            System.err.println("[ASR] 识别失败:");
            e.printStackTrace();
            return ResponseEntity.status(500)
                    .body(Map.of("error", "语音识别失败: " + e.getMessage()));
        }
    }
}
