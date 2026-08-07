package com.cyberpet.controller;

import com.cyberpet.mapper.UserMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.io.IOException;

/**
 * 公开提供头像图片（无需登录），供前端 <img> 直接访问。
 *
 * <p>URL 路径：/api/avatar/{filename}
 *
 * <p>注意：本 Controller 没有附加任何认证前缀（区别于 AuthController 的 /api/auth），
 * 配合 SecurityConfig 白名单 {@code /api/avatar/**}，可以直接被前端 &lt;img&gt; 标签加载。
 */
@RestController
@RequestMapping("/api/avatar")
public class AvatarController {

    /** 头像文件存储目录（用户主目录下，避免安装目录无写入权限） */
    private static final String AVATAR_DIR = System.getProperty("user.home")
            + File.separator + ".cyberpet" + File.separator + "avatars";

    /**
     * 提供头像图片字节流（公开访问）。
     *
     * @param filename 文件名（如 default.png、UUID.png 等）
     */
    @GetMapping("/{filename}")
    public ResponseEntity<byte[]> serveAvatar(@PathVariable String filename) {
        // 防目录穿越
        if (filename.contains("..") || filename.contains("/") || filename.contains("\\")) {
            return ResponseEntity.badRequest().build();
        }
        File f = new File(AVATAR_DIR, filename);
        if (!f.exists() || !f.isFile()) {
            return ResponseEntity.notFound().build();
        }
        try {
            byte[] data = java.nio.file.Files.readAllBytes(f.toPath());
            String contentType = "image/png";
            if (filename.endsWith(".jpg") || filename.endsWith(".jpeg")) contentType = "image/jpeg";
            else if (filename.endsWith(".gif")) contentType = "image/gif";
            else if (filename.endsWith(".webp")) contentType = "image/webp";
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(contentType))
                    .body(data);
        } catch (IOException e) {
            System.err.println("[Avatar] 读取失败: " + e.getMessage());
            return ResponseEntity.internalServerError().build();
        }
    }
}