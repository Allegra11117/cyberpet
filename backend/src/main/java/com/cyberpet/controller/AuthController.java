package com.cyberpet.controller;

import com.cyberpet.security.JwtUtil;
import com.cyberpet.security.SecurityUtil;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.cyberpet.mapper.UserMapper;
import com.cyberpet.model.User;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 认证接口控制器 —— 登录 / 注册。
 *
 * <p>登录成功返回 JWT Token，注册成功后自动返回 Token（免二次登录）。
 * 接口路径在 SecurityConfig 白名单中，无需认证即可访问。</p>
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    public AuthController(UserMapper userMapper,
                          PasswordEncoder passwordEncoder,
                          JwtUtil jwtUtil) {
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
    }

    /**
     * 用户登录。
     *
     * <p>请求体：
     * <pre>{@code
     * {
     *   "username": "alice",
     *   "password": "cyberpet123"
     * }
     * }</pre>
     *
     * <p>成功响应：
     * <pre>{@code
     * {
     *   "ok": true,
     *   "token": "eyJhbG...",
     *   "userId": 1,
     *   "username": "alice",
     *   "nickname": "Alice"
     * }
     * }</pre>
     */
    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody Map<String, String> body) {
        String username = body.get("username");
        String password = body.get("password");

        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("ok", false, "error", "用户名和密码不能为空"));
        }

        // 查找用户
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(User::getUsername, username);
        User user = userMapper.selectOne(wrapper);

        if (user == null) {
            return ResponseEntity.status(401)
                    .body(Map.of("ok", false, "error", "用户名或密码错误"));
        }

        // 校验密码
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            return ResponseEntity.status(401)
                    .body(Map.of("ok", false, "error", "用户名或密码错误"));
        }

        // 检查账户状态
        if (user.getStatus() != null && user.getStatus() == 0) {
            return ResponseEntity.status(403)
                    .body(Map.of("ok", false, "error", "账户已被禁用"));
        }

        // 生成 Token
        String token = jwtUtil.generateToken(user.getId(), user.getUsername());

        return ResponseEntity.ok(Map.of(
                "ok", true,
                "token", token,
                "userId", user.getId(),
                "username", user.getUsername(),
                "nickname", user.getNickname() != null ? user.getNickname() : user.getUsername()
        ));
    }

    /**
     * 用户注册。
     *
     * <p>请求体：
     * <pre>{@code
     * {
     *   "username": "alice",
     *   "password": "cyberpet123",
     *   "nickname": "Alice"   // 可选
     * }
     * }</pre>
     *
     * <p>成功响应：自动返回 Token，无需再次登录。
     */
    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(@RequestBody Map<String, String> body) {
        String username = body.get("username");
        String password = body.get("password");
        String nickname = body.getOrDefault("nickname", username);

        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("ok", false, "error", "用户名和密码不能为空"));
        }

        if (username.length() < 3 || username.length() > 64) {
            return ResponseEntity.badRequest()
                    .body(Map.of("ok", false, "error", "用户名长度需在 3-64 字符之间"));
        }

        if (password.length() < 6) {
            return ResponseEntity.badRequest()
                    .body(Map.of("ok", false, "error", "密码长度不能少于 6 位"));
        }

        // 检查用户名是否已存在
        LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(User::getUsername, username);
        if (userMapper.selectCount(wrapper) > 0) {
            return ResponseEntity.status(409)
                    .body(Map.of("ok", false, "error", "用户名已存在"));
        }

        // 创建用户
        User user = new User();
        user.setUsername(username);
        user.setNickname(nickname);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setStatus(1);
        userMapper.insert(user);

        // 注册成功，自动生成 Token
        String token = jwtUtil.generateToken(user.getId(), user.getUsername());

        return ResponseEntity.ok(Map.of(
                "ok", true,
                "token", token,
                "userId", user.getId(),
                "username", user.getUsername(),
                "nickname", user.getNickname()
        ));
    }

    // ============ 用户资料 / 头像 ============

    /** 头像文件存储目录（用户主目录下，避免安装目录无写入权限） */
    private static final String AVATAR_DIR = System.getProperty("user.home")
            + File.separator + ".cyberpet" + File.separator + "avatars";

    /** 获取当前登录用户的资料 */
    @GetMapping("/profile")
    public ResponseEntity<Map<String, Object>> getProfile() {
        User user = userMapper.selectById(SecurityUtil.getCurrentUserId());
        if (user == null) {
            return ResponseEntity.status(404).body(Map.of("ok", false, "error", "用户不存在"));
        }
        return ResponseEntity.ok(buildProfile(user));
    }

    /** 更新昵称 / 头像地址 */
    @PutMapping("/profile")
    public ResponseEntity<Map<String, Object>> updateProfile(@RequestBody Map<String, String> body) {
        User user = userMapper.selectById(SecurityUtil.getCurrentUserId());
        if (user == null) {
            return ResponseEntity.status(404).body(Map.of("ok", false, "error", "用户不存在"));
        }
        if (body.containsKey("nickname")) {
            String nickname = body.get("nickname");
            if (nickname != null && nickname.length() > 64) {
                return ResponseEntity.badRequest().body(Map.of("ok", false, "error", "昵称长度不能超过 64 字符"));
            }
            user.setNickname(nickname == null ? null : nickname.trim());
        }
        if (body.containsKey("avatarUrl")) {
            user.setAvatarUrl(body.get("avatarUrl"));
        }
        userMapper.updateById(user);
        return ResponseEntity.ok(buildProfile(user));
    }

    /** 上传头像图片（需登录），保存到本地并返回可访问地址 */
    @PostMapping("/avatar")
    public ResponseEntity<Map<String, Object>> uploadAvatar(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("ok", false, "error", "文件为空"));
        }
        String original = file.getOriginalFilename();
        String ext = "";
        if (original != null && original.contains(".")) {
            ext = original.substring(original.lastIndexOf(".")).toLowerCase();
        }
        if (!List.of(".png", ".jpg", ".jpeg", ".gif", ".webp").contains(ext)) {
            return ResponseEntity.badRequest().body(Map.of("ok", false, "error", "仅支持 png / jpg / gif / webp 格式"));
        }
        if (file.getSize() > 5 * 1024 * 1024) {
            return ResponseEntity.badRequest().body(Map.of("ok", false, "error", "图片大小不能超过 5MB"));
        }
        try {
            File dir = new File(AVATAR_DIR);
            dir.mkdirs();
            String filename = UUID.randomUUID().toString().replace("-", "") + ext;
            file.transferTo(new File(dir, filename));

            User user = userMapper.selectById(SecurityUtil.getCurrentUserId());
            if (user == null) {
                return ResponseEntity.status(404).body(Map.of("ok", false, "error", "用户不存在"));
            }
            String avatarUrl = "/api/avatar/" + filename;
            user.setAvatarUrl(avatarUrl);
            userMapper.updateById(user);
            return ResponseEntity.ok(Map.of("ok", true, "avatarUrl", avatarUrl));
        } catch (Exception e) {
            System.err.println("[Avatar] 上传失败: " + e.getMessage());
            return ResponseEntity.internalServerError().body(Map.of("ok", false, "error", "头像上传失败"));
        }
    }

    private Map<String, Object> buildProfile(User user) {
        return Map.of(
                "ok", true,
                "userId", user.getId(),
                "username", user.getUsername(),
                "nickname", user.getNickname() != null ? user.getNickname() : user.getUsername(),
                "avatarUrl", user.getAvatarUrl() != null ? user.getAvatarUrl() : "/api/avatar/default.png"
        );
    }
}
