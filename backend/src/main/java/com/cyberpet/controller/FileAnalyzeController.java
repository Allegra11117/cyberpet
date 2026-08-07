package com.cyberpet.controller;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 文件上传分析 Controller。
 *
 * <p>接收前端上传的文件，按类型分流：</p>
 * <ul>
 *   <li>文本文件（txt/md/代码/json/csv 等）→ 文本对话模型（qwen-turbo）读取内容并介绍</li>
 *   <li>图片文件（png/jpg/...）→ 视觉多模态模型（qwen-vl-max）描述画面</li>
 *   <li>其他类型 → 返回"暂不支持"的友好提示</li>
 * </ul>
 *
 * <p>需要登录（JWT），不在 SecurityConfig 白名单中。上传内容仅临时用于模型推理，不持久化。</p>
 */
@RestController
@RequestMapping("/api")
public class FileAnalyzeController {

    /** 文本对话模型（Primary，qwen-turbo），bean 名为 openAiChatModel */
    private final ChatModel chatModel;
    /** 视觉多模态模型（qwen-vl-max），bean 名为 visionChatModel */
    private final ChatModel visionChatModel;

    /** 文本读取最大字符数（超出截断，防止 token 爆炸） */
    private static final int MAX_TEXT_CHARS = 8000;
    /** 上传文件最大字节数（10MB，超出直接拒绝） */
    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;

    /** 白厄口吻的文本分析指令 */
    private static final String TEXT_SYSTEM =
            "你是清冷白发少年白厄。主人上传了一个文件给你看。"
            + "请用你白厄的口吻，用简短活泼的中文向主人介绍这个文件：它大概是什么、主要内容是什么、有没有值得注意的地方。"
            + "200字以内，第一人称（我），不要用 Markdown 列表，不要用 emoji。";

    /** 白厄口吻的图片分析指令 */
    private static final String IMAGE_SYSTEM =
            "你是清冷白发少年白厄。主人上传了一张图片给你看。"
            + "请用你白厄的口吻，用简短活泼的中文向主人描述这张图片的内容。"
            + "150字以内，第一人称（我），不要用 Markdown 列表，不要用 emoji。";

    /** 可按文本读取的扩展名 */
    private static final Set<String> TEXT_EXTS = Set.of(
            "txt", "md", "markdown", "json", "csv", "log", "xml", "yaml", "yml", "html", "htm", "css",
            "js", "ts", "jsx", "tsx", "java", "py", "c", "h", "cpp", "cc", "go", "rs", "sql", "sh",
            "bat", "ini", "cfg", "conf", "properties", "vue", "toml", "kt", "swift", "php", "rb");

    /** 图片扩展名 */
    private static final Set<String> IMAGE_EXTS = Set.of(
            "png", "jpg", "jpeg", "gif", "webp", "bmp");

    public FileAnalyzeController(@Qualifier("openAiChatModel") ChatModel chatModel,
                                 @Qualifier("visionChatModel") ChatModel visionChatModel) {
        this.chatModel = chatModel;
        this.visionChatModel = visionChatModel;
    }

    /**
     * 上传文件并获取白厄的分析介绍。
     *
     * @param file     上传的文件
     * @param question 可选自定义提问（如"这个文件里有没有报错"）
     * @return {@code {ok, description}} 或 {@code {ok:false, error}}
     */
    @PostMapping(value = "/file-analyze", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> analyze(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "question", required = false) String question) {

        if (file == null || file.isEmpty()) {
            return err("文件不能为空");
        }
        if (file.getSize() > MAX_FILE_BYTES) {
            return err("文件太大啦，最多 10MB 哦");
        }

        String name = file.getOriginalFilename() == null ? "文件" : file.getOriginalFilename();
        String ext = ext(name);
        String ct = file.getContentType() == null ? "" : file.getContentType().toLowerCase();

        try {
            boolean isImage = ct.startsWith("image/") || IMAGE_EXTS.contains(ext);
            if (isImage) {
                return analyzeImage(file, ct, question);
            }
            boolean isText = ct.startsWith("text/") || ct.contains("json") || ct.contains("xml")
                    || TEXT_EXTS.contains(ext);
            if (isText) {
                return analyzeText(file, name, question);
            }
            return err("我目前只会看文本和图片文件哦，「." + (ext.isEmpty() ? "?" : ext) + "」这种我还看不懂");
        } catch (Exception e) {
            System.err.println("[FileAnalyze] 分析失败: " + e.getMessage());
            e.printStackTrace();
            return ResponseEntity.internalServerError()
                    .body(Map.of("ok", false, "error", "分析文件失败了…稍后再试"));
        }
    }

    /** 文本文件：读取内容（截断）→ 文本模型介绍 */
    private ResponseEntity<Map<String, Object>> analyzeText(
            MultipartFile file, String name, String question) throws IOException {
        String content = new String(file.getBytes(), StandardCharsets.UTF_8);
        if (content.length() > MAX_TEXT_CHARS) {
            content = content.substring(0, MAX_TEXT_CHARS) + "\n…(内容过长，已截断)";
        }
        String userText = "文件名：" + name + "\n\n内容如下：\n" + content;
        if (question != null && !question.isBlank()) {
            userText += "\n\n主人特别想问：" + question;
        }
        Prompt prompt = new Prompt(List.of(new SystemMessage(TEXT_SYSTEM), new UserMessage(userText)));
        ChatResponse resp = chatModel.call(prompt);
        return toResult(resp.getResult().getOutput().getText());
    }

    /** 图片文件：构造 Media → 视觉模型描述 */
    private ResponseEntity<Map<String, Object>> analyzeImage(
            MultipartFile file, String ct, String question) throws IOException {
        String contentType = ct.startsWith("image/") ? ct : "image/png";
        InputStreamResource resource =
                new InputStreamResource(file.getInputStream(), file.getOriginalFilename());
        Media media = new Media(MimeTypeUtils.parseMimeType(contentType), resource);
        String q = (question == null || question.isBlank()) ? "请描述这张图片的内容。" : question;
        UserMessage um = UserMessage.builder().text(IMAGE_SYSTEM + "\n\n" + q).media(media).build();
        ChatResponse resp = visionChatModel.call(new Prompt(um));
        return toResult(resp.getResult().getOutput().getText());
    }

    private ResponseEntity<Map<String, Object>> toResult(String text) {
        if (text == null || text.isBlank()) {
            return ResponseEntity.ok(Map.of("ok", false, "error", "看了一遍但没能看明白"));
        }
        return ResponseEntity.ok(Map.of("ok", true, "description", text.trim()));
    }

    private ResponseEntity<Map<String, Object>> err(String msg) {
        return ResponseEntity.badRequest().body(Map.of("ok", false, "error", msg));
    }

    private String ext(String name) {
        if (name == null) return "";
        int i = name.lastIndexOf('.');
        return i >= 0 ? name.substring(i + 1).toLowerCase() : "";
    }
}
