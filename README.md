# 🤖 CyberPet — AI 桌面宠物（白厄）

> **一款基于 AI 大模型的桌面宠物应用，支持账号登录、语音/文字对话、Live2D 角色展示、屏幕感知、文件分析、飞书联动、定时闹钟提醒和桌面悬浮交互。**

---

## 目录

- [项目简介](#项目简介)
- [核心功能](#核心功能)
- [技术架构](#技术架构)
- [系统架构图](#系统架构图)
- [数据流说明](#数据流说明)
- [项目结构](#项目结构)
- [快速开始](#快速开始)
- [环境变量与配置](#环境变量与配置)
- [API 接口文档](#api-接口文档)
- [Live2D 表情与模型](#live2d-表情与模型)
- [闹钟功能（前端本地）](#闹钟功能前端本地)
- [开发环境](#开发环境)
- [常见问题](#常见问题)
- [未来规划](#未来规划)

---

## 项目简介

CyberPet 是一个基于 **Spring Boot 3 + Vue 3 + Electron** 的全栈桌面应用。用户通过**账号登录**后，可以用**文字**或**语音**与一个 Live2D 虚拟宠物「**白厄**」进行实时对话。白厄是一个清冷、话少、温柔、嘴硬心软的白发少年（男生），名字是「白厄」（白天的白，厄运的厄），**不是白露、也不是小黑**。

应用集成了：

- **阿里云百炼大模型（通义千问 qwen-turbo）** —— 文字对话
- **qwen-vl-max 视觉模型** —— 屏幕截图理解与图片文件分析
- **RAG 向量记忆**（text-embedding-v3 + 本地向量库）+ **主人身份卡** —— 长期 & 关键信息记忆
- **Paraformer 实时语音识别** —— 语音输入（AudioWorklet + WAV 编码）
- **白厄声音复刻 TTS** —— 语音输出（qwen3-tts-vc 音色复刻，多端点自动回退）
- **Live2D Cubism 4 模型** —— 视线跟随鼠标、口型同步（RMS 音量驱动）、秋千物理模拟
- **本地定时闹钟** —— 到点桌宠语音播报 + 蜂鸣 + 系统通知
- **飞书联动** —— 自建应用双向聊天 + 群机器人推送，跨端同步聊天历史
- **屏幕感知** —— 截图 → 视觉模型分析 → 语音告诉你屏幕上有什么
- **文件分析** —— 上传文本/图片，AI 分析并以白厄口吻介绍

宠物以 Electron 透明无边框窗口悬浮在桌面上，可拖拽移动，并通过 MySQL 持久化每位用户的聊天历史，通过 JWT 实现多用户隔离。透明窗口在空白处**点击穿透**到下层软件，仅悬停在桌宠/聊天面板时才接收鼠标事件。

---

## 核心功能

| 功能 | 描述 |
|------|------|
| 🔐 **账号系统** | Spring Security + JWT，支持注册 / 登录 / 退出登录，密码 BCrypt 加密，多用户聊天历史隔离 |
| 👤 **用户资料** | 支持头像上传、昵称修改、个人信息编辑 |
| 🤖 **AI 对话** | 基于通义千问 qwen-turbo，带聊天历史上下文记忆（按用户存储于 MySQL） |
| 🧠 **RAG 长期记忆** | 每轮对话异步生成 embedding（text-embedding-v3）存入本地向量库，实现跨会话记忆 |
| 🪪 **主人身份卡** | 从对话中确定性提取主人自称（"我叫 X"），作为强指令注入，桌宠能记住并自然说出你的名字 |
| 🎤 **语音输入** | AudioWorklet 采集 16kHz 单声道 → 编码 WAV → 后端 Paraformer 实时语音识别 |
| 🔊 **语音合成（白厄复刻音色）** | 后端调用百炼 qwen3-tts-vc 白厄声音复刻，前端逐句断句播放（无缝预加载 + 口型同步） |
| 👄 **口型同步** | 实时 RMS 音量驱动 Live2D 模型 `ParamMouthOpenY`，指数平滑抑制抖动，说话时嘴巴自然开合 |
| 🎭 **Live2D 桌宠** | Cubism 4 模型主线程渲染（PIXI.js），视线跟随鼠标平滑追踪，12 种表情 + 3 种动作（点头/摇头/弹性呼吸），秋千物理模拟 |
| 🪟 **桌面悬浮 + 点击穿透** | Electron 透明无边框窗口，始终置顶、可拖拽；透明区域点击穿透到下层软件，悬停到桌宠/面板才接收事件 |
| 🎪 **秋千互动** | 长按拖拽桌宠进入物理模拟秋千摆动（阻尼单摆），摆动幅度由拖拽速度决定 |
| 💾 **聊天记忆** | MySQL 持久化聊天记录，按用户隔离，支持前端清空历史 + 关键词搜索高亮 |
| 🖥️ **设置面板** | 独立 Electron 设置窗口，自定义快捷键、编辑个人信息、上传头像 |
| 🚪 **退出账号** | 聊天面板头部一键退出，清空本地凭证与状态并回到登录界面，重新登录自动恢复历史 |
| ⏰ **闹钟提醒** | 支持多组定时闹钟（前端本地持久化），到点时自动打开聊天面板、桌宠语音播报 + 蜂鸣 + 系统通知 |
| 📸 **屏幕感知** | 点击"眼睛"按钮，桌宠截取当前屏幕 → qwen-vl-max 视觉模型分析 → 语音告诉你屏幕上有什么 |
| 📁 **文件分析** | 上传 txt/md/png 等文件 → AI 按类型分流模型分析 → 对话中以白厄口吻介绍内容 |
| 🤖 **飞书联动** | 自建应用双向聊天（支持文本/图片/富文本/文件/音频/视频/表情等）+ 群机器人推送，跨端同步聊天历史 |
| 🚦 **接口限流** | 基于 Redis Lua 滑动窗口的 AOP 限流，按用户维度，Redis 不可用时自动降级放行 |
| 🔄 **容错降级** | Spring Retry 指数退避重试（最多 3 次，1s→2s→4s），LLM 调用失败返回默认兜底话术 |
| 📦 **生产打包** | electron-builder 打包 NSIS 安装器，内置精简 JRE + Spring Boot JAR，开箱即用 |

---

## 技术架构

整体分为三层：**Electron 桌面壳层**（Vue 3 渲染进程 + 独立设置窗口）、**Spring Boot 后端服务**（端口 `8910`）、**阿里云百炼 AI 平台 / 飞书开放平台**。前端通过 HTTP（带 JWT）与后端通信，后端再调用百炼开放接口完成对话 / 语音 / 视觉 / 向量嵌入，通过飞书 SDK 实现长连接双向聊天。闹钟为纯前端功能，不依赖后端。

### 技术栈

| 层级 | 技术 | 版本 |
|------|------|------|
| **后端框架** | Spring Boot | 3.4.7 |
| **AI 客户端** | Spring AI（OpenAI 兼容） | 1.1.4 |
| **大语言模型** | 阿里云百炼 · 通义千问 Turbo | qwen-turbo |
| **视觉模型** | 阿里云百炼 · 通义千问 VL-Max | qwen-vl-max |
| **文本向量** | 阿里云百炼 · text-embedding-v3 | v3 |
| **语音识别** | 阿里云百炼 · Paraformer 实时 | v2 |
| **语音合成** | 阿里云百炼 · qwen3-tts-vc（白厄复刻音色） | 多端点自动回退 |
| **安全** | Spring Security + JJWT | 6.x / 0.12.6 |
| **ORM** | MyBatis-Plus | 3.5.9 |
| **缓存/限流** | Spring Data Redis（Lettuce + 连接池） | — |
| **重试降级** | Spring Retry（指数退避 3 次） | — |
| **监控** | Spring Boot Actuator | — |
| **WebSocket** | Java-WebSocket | 1.5.6 |
| **飞书 SDK** | lark-oapi-sdk | 2.6.1 |
| **音频解码** | mp3spi（TTS mp3 → PCM 用于口型同步） | 1.9.5.4 |
| **数据库** | MySQL（user / chat_message 表） | 8.x |
| **前端框架** | Vue 3（Composition API + `<script setup>`） | 3.4 |
| **语言** | TypeScript | 5.4 |
| **构建工具** | Vite | 5.2 |
| **桌面框架** | Electron | 30 |
| **打包工具** | electron-builder（NSIS 安装器） | 24.x |
| **Live2D 渲染** | PixiJS + pixi-live2d-display | 7.3 / 0.5.0 |
| **Live2D 格式** | Cubism 4 | — |
| **音频采集** | Web Audio API (AudioWorklet + AnalyserNode) | — |
| **Java 运行时** | Java（含精简 JRE 内嵌打包） | 21 |
| **构建工具** | Maven Wrapper | 3.x |

---

## 系统架构图

```
┌─────────────────────────────────────────────────────────────┐
│                    Electron Desktop Shell                    │
│                                                              │
│  ┌───────────────────────────┐  ┌─────────────────────────┐ │
│  │     Vue 3 渲染进程          │  │    设置窗口 (#settings)   │ │
│  │                           │  │    - 快捷键配置           │ │
│  │  ┌─────────────────────┐  │  │    - 昵称/头像编辑       │ │
│  │  │  Live2D Model (白厄) │  │  └─────────────────────────┘ │
│  │  │  (PIXI 主线程渲染)  │  │                              │
│  │  │  - 视线追踪          │  │   登录面板 LoginPanel.vue    │ │
│  │  │  - 口型同步 (RMS)    │  │   - 注册 / 登录 / 退出登录 │ │
│  │  │  - 秋千物理模拟      │  │                              │
│  │  │  - 12 表情 + 3 动作  │  │                              │
│  │  └─────────────────────┘  │                              │
│  │  ┌─────────────────────┐  │                              │
│  │  │  聊天面板             │  │                              │
│  │  │  - 文字/语音输入      │  │                              │
│  │  │  - AudioWorklet 录音 │  │                              │
│  │  │  - 非流式 JSON 回复  │  │                              │
│  │  │  - TTS 逐句朗读+口型 │  │                              │
│  │  │  - 屏幕感知 📸       │  │                              │
│  │  │  - 文件分析 📁       │  │                              │
│  │  │  - 闹钟面板 ⏰        │  │                              │
│  │  │  - 搜索历史 🔍       │  │                              │
│  │  │  - 退出账号 🚪       │  │                              │
│  │  │  - 清空历史 🗑       │  │                              │
│  │  │  - 静音控制 🔇       │  │                              │
│  │  └─────────────────────┘  │                              │
│  └───────────┬───────────────┘                              │
│              │  HTTP REST + JWT (Authorization: Bearer)      │
└──────────────┼──────────────────────────────────────────────┘
               │
┌──────────────┼──────────────────────────────────────────────┐
│              ▼         Spring Boot 3 后端服务 ( :8910 )       │
│                                                              │
│  ┌──────────────────────────────────────────────────────┐  │
│  │  SecurityConfig + JwtAuthenticationFilter (JWT 校验)   │  │
│  └───┬───────┬──────────┬──────────┬──────────┬────────┘  │
│      ▼       ▼          ▼          ▼          ▼              │
│  AuthCtrl  ChatCtrl   AsrCtrl   FileCtrl  FeishuCtrl         │
│  AvatarCtrl          ScreenCtrl  FeishuChatCtrl               │
│  /api/auth/*  /api/text-chat  /api/asr  /api/file-analyze    │
│  /api/avatar/*  /api/screen-describe  /api/feishu/*          │
│      │         │          │          │          │              │
│      ▼         ▼          ▼          ▼          ▼              │
│  UserMapper Chatservice AsrService FeishuService              │
│  (MySQL)   (Spring AI) (WebSocket) FeishuBotService           │
│             │  ├─ ChatHistoryService (MySQL)    FeishuWsClient │
│             │  ├─ EmbeddingService (百炼)                      │
│             │  ├─ MemoryVectorStore (rag-memory.json)         │
│             │  ├─ 主人身份卡抽取 (正则，强指令注入)             │
│             │  └─ 视觉模型 (qwen-vl-max)                       │
│             └─ TtsService (白厄复刻音色，多端点回退)            │
│                                                              │
│  MySQL (user / chat_message)   Redis (限流滑动窗口)          │
└──────┼──────────┼──────────────┼──────────────────────────────┘
       │          │              │
       ▼          ▼              ▼
┌──────────────────────────────────────────────────────────────┐
│                  阿里云百炼 API 平台                           │
│                                                              │
│  qwen-turbo (对话) │ qwen-vl-max (视觉) │ text-embedding-v3  │
│  OpenAI 兼容协议    │                     │                    │
│  paraformer-realtime-v2 (WebSocket 识别)                      │
│  qwen3-tts-vc (白厄声音复刻) │ qwen-tts (备用回退)           │
└──────────────────────────────────────────────────────────────┘
┌──────────────────────────────────────────────────────────────┐
│                    飞书开放平台                               │
│                                                              │
│  自建应用 WebSocket 长连接 │ 群机器人 Webhook 推送           │
│  双向聊天（文本/图片/文件/表情等）│ 跨端同步聊天历史          │
└──────────────────────────────────────────────────────────────┘
```

---

## 数据流说明

### 1. 登录与鉴权

```
前端 LoginPanel.vue
  → POST /api/auth/login  { username, password }
  → AuthController 查 MySQL user 表 + BCrypt 校验
  → 成功返回 JWT Token（7 天有效期）
前端将 token 存入 localStorage
  → 后续所有请求经 services/api.ts 的 apiFetch() 自动注入 Authorization: Bearer <token>
  → 后端 JwtAuthenticationFilter 解析 → SecurityUtil.getCurrentUserId()
退出登录（🚪）：logout() 清除本地 token/用户 → 回到登录面板，重新登录自动恢复历史
```

### 2. 文字聊天（非流式 JSON）

```
用户输入文字
  → App.vue → POST /api/text-chat  { message }
    → JwtAuthenticationFilter 解析用户
    → ChatHistoryService 取出该用户最近 10 条历史
    → ChatService → Spring AI ChatClient → 阿里云百炼 qwen-turbo
        ├─ RAG 检索：embedding 召回长期记忆片段（Top-5，余弦相似度阈值 0.35）
        └─ 主人身份卡：正则从历史提取主人自称，作为强 System 指令注入
    → Spring Retry 指数退避（3 次，1s→2s→4s，失败返回兜底话术）
    → Flux<String> 同步收集为完整字符串（避免 Electron 中 SSE chunked 中断）
  → 返回 JSON { "reply": "..." }
→ 前端 pickExpression() 解析回复末尾 [表情:xxx] 标记 → 切换 Live2D 表情
→ TtsQueue 逐句 TTS 朗读（filter.ts 过滤 emoji/乱码/半角括号标记）
→ TTS 播放时 lipsync.ts 实时 RMS 采样 → Live2D 口型同步
→ 完成后后端将 user/assistant 两条消息持久化到 MySQL
→ 异步将本轮对话 embedding 存入向量记忆库（RAG）
```

> 白厄的回复是纯文字对白（系统提示词禁止神态/动作描写），末尾以 `[表情:xxx]` 标记表达情绪，该标记仅用于驱动 Live2D 表情，不会显示在对话框里，也不参与 TTS 朗读。

### 3. 语音输入（AudioWorklet + WAV + ASR）

```
点击麦克风按钮（或全局快捷键，默认 Ctrl+Alt+L）
  → getUserMedia + AudioWorkletNode 采样 (16000Hz 单声道 PCM)
  → 编码为 WAV Blob
  → POST /api/asr (multipart/form-data)
    → AsrService WebSocket 连接阿里云 paraformer-realtime-v2
    → 分块发送音频，实时收集识别结果（后处理：过滤英文幻觉词、规范化标点、去重合并）
→ 返回 JSON { "text": "识别文本" }
→ 自动填入输入框并发送聊天
```

### 4. 语音合成（TTS + 口型同步）

```
前端 SentenceProcessor.feed(text)
  → filterNonVerbal() 去除 *动作*、（状态）、【标记】、emoji、乱码
  → extractSentences() 按 。！？；\n 提取完整句子
  → softBreakAt() 超长文本按逗号切分
  → TtsQueue.enqueue(sentence)
  → POST /api/tts  { text }   (带 JWT)
    → TtsService 优先使用白厄复刻音色 (qwen3-tts-vc)，失败自动回退到 qwen-tts
    → 返回 MP3 音频二进制
→ 前端 AudioContext.decodeAudioData() 解码
→ AudioBufferSourceNode 播放，同时 AnalyserNode 采样 RMS 音量
  → lipsync.ts 每帧 RAF 计算 normalize 后的 mouthLevel (0~1)
  → Live2D Canvas tick() 读取 mouthLevel → ParamMouthOpenY
→ 预加载机制：当前句子播放时后台 fetch + decode 下一句，消除网络停顿
→ 静音控制：立即 cancel() 停止所有播放并清空队列
```

### 5. 屏幕感知（截图 → 视觉模型）

```
点击"眼睛"按钮
  → Electron desktopCapturer.getSources() 获取屏幕截图
  → PNG 编码为 base64
  → POST /api/screen-describe  { image }
    → qwen-vl-max 视觉模型分析屏幕内容
  → 返回描述文本
→ 前端展示在对话中 + TTS 语音播报
```

### 6. 文件分析

```
上传文件（txt / md / png 等）
  → POST /api/file-analyze (multipart/form-data)
    → FileAnalyzeController 按 MIME 类型分流：
        ├─ 文本文件 → qwen-turbo 分析内容
        └─ 图片文件 → qwen-vl-max 视觉模型理解
    → 系统提示词以白厄口吻介绍文件内容
  → 返回分析文本
→ 前端展示在对话气泡中 + TTS 朗读
```

### 7. Live2D 渲染管线（主线程）

```
index.html <script> 加载 live2dcubismcore.min.js (全局)
  ↓
Live2DCanvas.vue (onMounted)
  → PIXI.Application 在透明 canvas 上初始化（默认 600×800，backgroundAlpha=0）
  → Live2DModel.from() 加载 Cubism 4 模型 (baie/白厄live2d.1.3.model3.json)
  → app.ticker 每帧驱动：
      ├─ 视线追踪：鼠标位置缓动 → ParamEyeBallX/Y、ParamAngleX/Y/Z、ParamBodyAngleX
      ├─ 口型同步：mouthLevel → ParamMouthOpenY（指数平滑 anti-shake）
      ├─ 秋千物理：长按拖拽设置摆角 → 松开后阻尼单摆自由衰减
      ├─ 动作系统：nod/shake/happy 周期性参数变化
      ├─ 表情参数覆盖（走 Cubism ExpressionManager，失败回退手动参数）
      ├─ 自动眨眼：播放"眨眼"表情时临时禁用 SDK 自动眨眼
      └─ 随机 Idle：每 300 帧触发 Idle 动画
退出登录时主窗口（含 Live2D）会被卸载，重新登录时干净地重新挂载
```

### 8. 透明窗口点击穿透

```
main.cjs：窗口启动即 setIgnoreMouseEvents(true, {forward:true})，默认全部点击穿透到下层软件；
          forward 让 mousemove 仍转发给渲染进程用于视线跟随与悬停检测。
App.vue onMouseMove：悬停在 .pet-wrapper / .chat-panel 上 → setIgnoreMouse(false) 恢复接收事件
                      进入透明区域或移出窗口 → setIgnoreMouse(true) 恢复穿透
秋千手势期间锁定不切换，避免手势中断。
```

### 9. 飞书联动

```
飞书自建应用事件订阅回调
  → POST /api/feishu/bot/webhook (白名单)
    → FeishuChatController 验签 + AES-256-CBC 解密 + URL challenge
    → FeishuBotService / FeishuWsClient 处理消息
    → WebSocket 长连接（SDK lark-oapi-sdk ws.Client）
    → 支持多模态消息：文本/图片→视觉模型描述/富文本/文件/音频/视频/表情/名片等
    → 消息幂等去重，按用户 open_id 维护短期上下文（最近 10 条）
    → 飞书对话自动写入 MySQL，与 Electron 桌宠共享同一份聊天历史

飞书群机器人推送
  → POST /api/feishu/send (JWT)
    → FeishuService 通过 Webhook URL 向群内发送文本消息
    → 自动添加安全关键词
```

### 10. 闹钟（纯前端定时器）

```
services/alarms.ts（单例）
  → alarms 响应式列表，持久化到 localStorage（cyberpet_alarms）
  → startAlarmChecker(triggerAlarm)：每 5 秒比对当前 HH:MM 与已启用闹钟
     命中且当天未响过（按 id → YYYY-MM-DD 去重）则触发回调
App.triggerAlarm(alarm)
  → 自动打开聊天面板 + 桌宠语音播报（中文数字时间）+ 三声蜂鸣 + 系统通知
```

---

## 项目结构

```
cyberpet/
├── start-all.bat                        # 一键启动脚本（后端 + Vite + Electron）
├── README.md
│
├── backend/                             # Spring Boot 后端
│   ├── pom.xml                          # Maven 依赖
│   ├── mvnw.cmd                         # Maven Wrapper (Windows)
│   ├── sql/
│   │   └── init-mysql.sql              # 建库建表脚本（user / chat_message）
│   ├── rag-memory.json                  # RAG 向量记忆持久化文件
│   ├── jre-minimal/                     # 精简 JRE（生产打包用）
│   └── src/main/java/com/cyberpet/
│       ├── CyberpetApplication.java     # 应用入口
│       ├── annotation/
│       │   └── RateLimit.java          # 限流注解
│       ├── aop/
│       │   └── RateLimitAspect.java    # Redis Lua 滑动窗口限流（含降级）
│       ├── config/
│       │   ├── AiConfig.java           # AI 模型 Bean 配置（qwen-turbo + qwen-vl-max）
│       │   └── SecurityConfig.java     # Spring Security + CORS + JWT
│       ├── controller/
│       │   ├── AuthController.java     # 登录 / 注册 / 用户资料 / 头像上传
│       │   ├── AvatarController.java   # 头像图片公开访问（防目录穿越）
│       │   ├── Chatcontroller.java     # 聊天 + TTS + 历史 API
│       │   ├── AsrController.java      # 语音识别 API
│       │   ├── ScreenDescribeController.java  # 屏幕截图描述 API
│       │   ├── FileAnalyzeController.java     # 文件分析 API（文本/图片）
│       │   ├── FeishuController.java          # 飞书群机器人推送 API
│       │   └── FeishuChatController.java      # 飞书自建应用回调入口
│       ├── model/
│       │   ├── User.java               # 用户实体
│       │   ├── ChatMessage.java        # 消息模型 (role/content/timestamp)
│       │   └── ChatMessageEntity.java  # 聊天消息数据库实体
│       ├── mapper/
│       │   ├── UserMapper.java         # MyBatis-Plus 用户映射
│       │   └── ChatMessageMapper.java  # 消息持久化映射
│       ├── service/
│       │   ├── Chatservice.java        # AI 对话核心 (Spring AI) + RAG + 主人身份卡
│       │   ├── ChatHistoryService.java # MySQL 聊天历史持久化
│       │   ├── AsrService.java         # WebSocket ASR 客户端
│       │   ├── TtsService.java         # 百炼 TTS（白厄复刻音色 + 多端点回退）
│       │   ├── EmbeddingService.java   # 文本向量化 (text-embedding-v3)
│       │   ├── MemoryVectorStore.java  # 本地向量记忆库（余弦相似度，阈值 0.35）
│       │   ├── FeishuBotService.java   # 飞书自建应用双向聊天
│       │   ├── FeishuService.java      # 飞书群机器人单向推送
│       │   └── FeishuWsClient.java     # 飞书长连接 WebSocket 客户端
│       ├── security/
│       │   ├── JwtUtil.java            # JWT 生成/解析/校验
│       │   ├── JwtAuthenticationFilter.java # 请求鉴权过滤器
│       │   └── SecurityUtil.java       # 获取当前用户 ID
│       ├── lipsync/
│       │   ├── Live2DLipSync.java      # Live2D 口型同步（RMS 音量驱动 ParamMouthOpenY）
│       │   └── VoicePlayer.java        # 音频播放器 + 口型绑定
│       ├── exception/
│       │   ├── ApiResponse.java        # 统一 API 响应体
│       │   └── GlobalExceptionHandler.java # 全局异常处理（13 种异常类型）
│       └── desktop/
│           └── CyberPetDesktop.java    # 备用 Java Swing 客户端（可选 --desktop 启动）
│
└── frontend/                            # Vue 3 + Electron 前端
    ├── package.json                     # NPM 依赖
    ├── vite.config.ts                   # Vite 配置
    ├── tsconfig.json                    # TypeScript 配置
    ├── index.html                       # 入口 HTML（全局加载 CubismCore SDK）
    ├── sign.cjs                         # electron-builder 空签名钩子
    ├── electron/
    │   ├── main.cjs                     # Electron 主进程（透明窗口 + 点击穿透 + 内置 JRE 启动）
    │   ├── preload.cjs                  # IPC 桥接 (contextBridge)
    │   └── tray-icon.png                # 托盘图标
    ├── public/
    │   ├── icon.png                     # 应用图标
    │   ├── audio-processor.js           # AudioWorklet 麦克风采集处理器 (16kHz 单声道)
    │   └── live2d/                      # Live2D 模型资源
    │       ├── live2dcubismcore.min.js  # Cubism 4 运行时 SDK
    │       └── baie/                    # 白厄模型目录
    │           ├── 白厄live2d.1.3.model3.json  # 模型配置入口
    │           ├── 白厄live2d.1.3.moc3         # 二进制模型
    │           ├── 白厄live2d.1.3.physics3.json # 物理参数
    │           ├── 白厄live2d.1.3.cdi3.json    # CDI 配置
    │           ├── 白厄live2d.1.3.4096/         # 4096 纹理
    │           └── *.exp3.json                  # 表情文件（12 个）
    └── src/
        ├── main.ts                      # Vue 入口 (createApp)
        ├── App.vue                      # 主组件（聊天 + 登录 + 闹钟 + 秋千 + 点击穿透）
        ├── env.d.ts                     # TypeScript 全局类型声明
        ├── components/
        │   ├── Live2DCanvas.vue         # Live2D 画布（PIXI + Cubism4 主线程渲染）
        │   ├── LoginPanel.vue           # 登录 / 注册 / 退出登录面板
        │   └── AlarmPanel.vue           # 闹钟管理面板（增删改 + 开关）
        ├── services/
        │   ├── api.ts                   # apiFetch() 封装，自动注入 JWT
        │   ├── auth.ts                  # 登录 / 注册 / 登出 / 用户资料 / 头像 / 屏幕描述 / 文件分析
        │   └── alarms.ts               # 闹钟状态 + localStorage 持久化 + 定时检查
        ├── live2d/
        │   ├── index.ts                 # Live2D 工具导出聚合
        │   ├── PixiManager.ts           # PixiJS 生命周期管理（旧版，备用）
        │   └── Live2DManager.ts         # Live2D 模型与动画控制（旧版，备用）
        ├── tts/
        │   ├── TtsQueue.ts              # TTS 队列（断句 + 预加载 + 无缝播放）
        │   ├── filter.ts                # 文本预处理（去非语言标记、emoji、乱码、断句）
        │   └── lipsync.ts               # 口型同步（Raf 采样 RMS 音量 → mouthLevel）
        └── worker/
            └── live2d-worker.ts        # Web Worker 离屏渲染方案（备用，主线程更稳定）
```

---

## 快速开始

### 前置要求

- **Java 21** 或以上
- **Node.js 20** 或以上
- **MySQL 8.x**（聊天历史与账号存储）
- **Redis**（可选，限流降级用；不装也能跑，会自动放行）
- **Maven**（项目内置 Maven Wrapper，无需手动安装）
- Windows 10/11 操作系统

### 1. 初始化数据库

```bash
# 用你的 root 密码替换 <pwd>
mysql -uroot -p<pwd> < backend/sql/init-mysql.sql
```

该脚本会创建 `cyberpet` 数据库及 `user`、`chat_message` 两张表。

### 2. 配置环境变量 / 密钥

在 `backend/src/main/resources/application.properties` 中确认以下关键配置（默认值见文件）：

```properties
# 阿里云百炼 API Key（必填，否则对话/语音/视觉/向量全部失败）
spring.ai.openai.api-key=你的_API_Key

# MySQL（按实际环境修改密码）
spring.datasource.password=${MYSQL_PASSWORD:123456}

# Redis（可选，限流用；不配也能启动）
spring.data.redis.password=${REDIS_PASSWORD:}
```

> API Key 可在 [阿里云百炼控制台](https://bailian.console.aliyun.com/) 获取。

### 3. 一键启动

双击项目根目录的 `start-all.bat`，脚本将自动完成：

1. 清理旧进程（electron / 5173 / 8910）
2. 启动后端 Spring Boot 服务（端口 `8910`，等待就绪）
3. 启动前端 Vite 开发服务器（端口 `5173`，等待就绪）
4. 启动 Electron 桌面窗口

启动后在桌面右下角即可看到悬浮的 Live2D 桌宠「白厄」。首次使用需在弹出的登录面板中**注册账号**或**登录**。

> Electron 主进程（`main.cjs`/`preload.cjs`）改动后必须**重启 Electron**（重新双击 `start-all.bat`）才会生效；仅刷新页面不会重载主进程。

### 4. 手动启动

```bash
# 终端 1：启动后端
cd backend
.\mvnw.cmd spring-boot:run -DskipTests

# 终端 2：安装并启动前端
cd frontend
npm install        # 首次运行需安装依赖
npm run dev

# 终端 3：启动 Electron
cd frontend
npx electron . --dev
```

### 5. 测试后端 API

浏览器打开 `http://localhost:8910/api/text-chat` 可以直接打开聊天测试页；
`http://localhost:8910/actuator/health` 可查看健康检查。

---

## 环境变量与配置

| 配置项 | 位置 | 说明 |
|--------|------|------|
| 后端端口 | `application.properties` `server.port` | 默认 `8910` |
| AI 对话模型 | `spring.ai.openai.chat.options.model` | 默认 `qwen-turbo` |
| AI 视觉模型 | `@Qualifier("visionChatModel")` | `qwen-vl-max`（屏幕感知 + 图片分析） |
| 向量模型 | `spring.ai.openai.embedding.model` | 默认 `text-embedding-v3` |
| 系统提示词 | `bailian.system-prompt` | 桌宠「白厄」人设描述 |
| TTS 音色 | `TtsService.java` | 优先白厄复刻音色 (qwen3-tts-vc)，备用 qwen-tts |
| JWT 密钥 | `jwt.secret` | 至少 32 字节，**生产务必替换** |
| JWT 有效期 | `jwt.expiration` | 默认 7 天（604800000 ms） |
| MySQL | `spring.datasource.*` | 库名 `cyberpet` |
| Redis | `spring.data.redis.*` | 限流用，可选 |
| 限流策略 | `RateLimitAspect.java` | 默认 60 秒内 20 次 / 每用户 |
| 重试策略 | `Chatservice.java` | Spring Retry 指数退避 3 次 (1s→2s→4s) |
| RAG 阈值 | `MemoryVectorStore.java` | 余弦相似度阈值 0.35，Top-5 召回 |
| 短期记忆数 | `Chatservice.java` | 最近 10 条历史上下文 |
| 窗口大小 | `main.cjs` `winW/winH` | 默认 600×800 |
| 模型画布 | `App.vue` | `:width/:height/:scale` |

---

## API 接口文档

所有 `/api/**` 接口（除白名单外）均需在请求头携带 `Authorization: Bearer <token>`。

### 白名单接口（无需认证）

| 方法 | 路径 | 说明 |
|------|------|------|
| `POST` | `/api/auth/login` | 用户登录 |
| `POST` | `/api/auth/register` | 用户注册 |
| `GET` | `/api/avatar/{filename}` | 公开访问头像图片 |
| `POST` | `/api/feishu/bot/webhook` | 飞书开放平台事件回调 |
| `GET` | `/actuator/health` | 健康检查 |
| `GET` | `/actuator/metrics` | 指标数据 |

---

### 认证

| 方法 | 路径 | 说明 |
|------|------|------|
| `POST` | `/api/auth/login` | 登录，返回 JWT（白名单） |
| `POST` | `/api/auth/register` | 注册并自动登录，返回 JWT（白名单） |
| `GET` | `/api/auth/profile` | 获取当前用户资料 |
| `PUT` | `/api/auth/profile` | 更新昵称 / 头像地址 |
| `POST` | `/api/auth/avatar` | 上传头像图片（5MB 限制） |

**请求体**（登录/注册）：
```json
{ "username": "alice", "password": "cyberpet123" }
```

**响应**：
```json
{
  "ok": true,
  "token": "eyJhbG...",
  "userId": 1,
  "username": "alice",
  "nickname": "Alice"
}
```

---

### 聊天相关

| 方法 | 路径 | Content-Type | 说明 |
|------|------|-------------|------|
| `POST` | `/api/text-chat` | `application/json` | 非流式聊天，返回 `{ "reply": "..." }` |
| `POST` | `/api/tts` | `application/json` | 文本转语音，返回 MP3 音频二进制 |

**请求体** (`/api/text-chat`)：
```json
{ "message": "你好，白厄！" }
```

**响应**：
```json
{ "reply": "天凉了，多加件衣裳。 [表情:星星眼]" }
```

> 注意 `reply` 字段末尾的 `[表情:xxx]` 是驱动 Live2D 表情的标记，前端会自动剥离它用于展示和朗读，对话气泡里不会显示该标记。

---

### 语音识别

| 方法 | 路径 | Content-Type | 说明 |
|------|------|-------------|------|
| `POST` | `/api/asr` | `multipart/form-data` | 上传 WAV 音频（16kHz 单声道），返回识别文本 |

**响应**：
```json
{ "text": "你好白厄" }
```

---

### 聊天历史（按当前登录用户）

| 方法 | 路径 | 说明 |
|------|------|------|
| `GET` | `/api/chat-history` | 获取当前用户聊天历史 |
| `POST` | `/api/chat-history` | 批量保存聊天历史 |
| `DELETE` | `/api/chat-history` | 清空当前用户历史（同时清空 RAG 记忆） |

---

### 屏幕感知

| 方法 | 路径 | Content-Type | 说明 |
|------|------|-------------|------|
| `POST` | `/api/screen-describe` | `application/json` | 上传截图 base64，返回视觉模型描述 |

**请求体**：
```json
{ "image": "base64_encoded_png..." }
```

**响应**：
```json
{ "description": "屏幕上有..." }
```

---

### 文件分析

| 方法 | 路径 | Content-Type | 说明 |
|------|------|-------------|------|
| `POST` | `/api/file-analyze` | `multipart/form-data` | 上传文件（txt/md/png等），AI 分析内容并返回白厄口吻描述 |

---

### 飞书相关

| 方法 | 路径 | 说明 |
|------|------|------|
| `POST` | `/api/feishu/send` | 向飞书群推送文本消息 |
| `GET` | `/api/feishu/status` | 查询飞书推送是否已启用 |
| `POST` | `/api/feishu/bot/webhook` | 飞书开放平台事件订阅回调（白名单） |

---

### 限流

`/api/text-chat` 与 `/api/asr` 受 Redis Lua 滑动窗口限流（默认 60 秒内 20 次 / 每用户）。超限返回 `429 Too Many Requests`，响应体含 `retryAfter` 字段。Redis 不可用时自动降级放行。

---

## Live2D 表情与模型

### 模型

- 资源目录：`frontend/public/live2d/baie/`
- 模型入口：`白厄live2d.1.3.model3.json`（Cubism 4）
- 画布默认 `600×800`，模型 `scale=0.1`
- 视线跟随鼠标（ParamEyeBallX/Y、ParamAngleX/Y/Z、ParamBodyAngleX）
- 口型同步（RMS 音量 → ParamMouthOpenY，指数平滑）

### 表情清单（12 个，注册于 `.model3.json`）

```
眨眼 / 卖萌 / 星星眼 / 手机 / 拿手机 / 按手机
狗狗耳朵 / 萨摩耳朵 / 金瞳 / 魅惑 / 黑化 / default
```

- 每个表情对应一个 `xxx.exp3.json`（如 `卖萌.exp3.json`、`金瞳.exp3.json`），记录具体的模型参数变形值。
- 模型回复末尾的 `[表情:xxx]` 标记驱动表情切换。**系统提示词当前只允许 5 个表情词**：`黑化 / 星星眼 / 卖萌 / 金瞳 / default`，其他表情由关键词匹配机制兜底触发。
- 播放"眨眼"表情时自动临时禁用 SDK 自动眨眼，表情结束后恢复。

### 动作系统

| 动作 | 描述 |
|------|------|
| **Nod**（点头） | 周期性 ParamAngleZ 摆动 |
| **Shake**（摇头） | 周期性 ParamAngleX 摆动 |
| **Happy**（弹性呼吸） | 周期性 ParamBodyAngleZ 弹性变形 |
| **Idle** | 每 300 帧随机触发 SDK 内置 Idle 动作 |

### 秋千物理

长按拖拽桌宠时进入秋千模式：根据拖拽速度设定初始摆角 → 松开后阻尼单摆方程自由衰减（`θ'' + γθ' + ω²θ = 0`），桌宠像荡秋千一样左右摆动并逐渐停止。

### 调整模型

| 你想改什么 | 改哪里 |
|---|---|
| 增删表情 / 表情参数效果 | `frontend/public/live2d/baie/白厄live2d.1.3.model3.json` 的 `Expressions` 数组 + 对应 `xxx.exp3.json` |
| 关键词 → 表情的触发逻辑 | `frontend/src/App.vue` 的 `pickExpression()` |
| 模型整体缩放 | `frontend/src/App.vue` 的 `:scale` |
| 口型同步灵敏度 | `frontend/src/tts/lipsync.ts` 的平滑系数 |
| 秋千物理参数 | `frontend/src/components/Live2DCanvas.vue` 的阻尼/频率参数 |

---

## 闹钟功能（前端本地）

闹钟是**纯前端**功能，不依赖后端、不与账号绑定，数据持久化在浏览器 `localStorage`（`cyberpet_alarms`），重启应用不丢失。

**使用方式**
1. 登录后，在聊天面板头部点击 **⏰** 按钮打开闹钟面板。
2. 选择时间（`<input type="time">`）、填写备注，点「添加」（或回车）即可新建。
3. 列表中可切换 **ON/OFF** 开关或删除闹钟。

**到点行为**
- Electron 渲染进程每 5 秒检查一次本地时间是否命中已启用闹钟（按「当天」去重，避免同一分钟重复响）。
- 命中时：自动打开聊天面板 → 桌宠语音播报「叮咚！现在是下午二点三十分，<备注> 啦！」→ 三声蜂鸣 → 系统通知。
- 时间文本会先转换**中文数字**（`formatTimeNatural()`）再交给 TTS，避免语音把 `14:30` 读错。

**限制**
- 闹钟依赖桌宠运行（Electron 渲染进程开着才会响），关闭应用则不响——这是桌面宠物的预期行为。
- 数据存浏览器本地，卸载 / 重装应用会清空。

---

## 开发环境

| 工具 | 说明 |
|------|------|
| IDE | IntelliJ IDEA（后端）+ VS Code（前端） |
| 后端调试 | `mvnw.cmd spring-boot:run`，日志输出到控制台（`start-all.bat` 会重定向到 `backend.log`） |
| 前端调试 | `npm run dev` + 浏览器 DevTools |
| Electron 调试 | 启动参数加 `--dev` 可打开 DevTools |
| 接口测试 | `http://localhost:8910/api/text-chat`、`/actuator/health` |
| 生产构建 | `cd frontend && npm run build`（electron-builder 打包 NSIS 安装器） |

---

## 常见问题

- **后端启动报 MySQL / Redis 连接失败？**
  确保 MySQL 已启动且 `application.properties` 中账号密码正确；Redis 为可选，缺失时会自动降级放行，不影响核心功能。
- **桌宠名字显示为「小黑」「白露」或说错自己的名字？**
  名字在 `bailian.system-prompt` 中已强制约束为「白厄」。若仍说错，是数据库/向量记忆里残留了旧消息。请在聊天面板右上角点 **🗑 清空聊天记录**（同时清掉数据库历史和 RAG 向量记忆），从干净状态开始。
- **对话返回「网络出错了」或复读旧消息？**
  多为上一次异常写入的兜底消息污染了历史。请在聊天面板右上角点 🗑 清空历史，或注册新账号使用干净的历史。
- **TTS 声音不对 / 不出声？**
  白厄复刻音色在 `TtsService.java` 中配置，失败时自动回退到 `qwen-tts`。若完全不出声，检查百炼侧 TTS 服务是否已开通。后端启动日志中有 TTS 端点选择信息。
- **TTS 播放把 emoji 或标记读出来了？**
  前端 `filter.ts` 已过滤 emoji、半角方括号标记 `[表情:xxx]`、拉丁扩展乱码字符、`*动作*`/`（状态）`/`【标记】`等非语言内容。若仍出现，刷新前端并确认后端已重启。
- **语音识别不准 / 识别出英文乱码？**
  后端 `AsrService` 已做后处理：过滤英文幻觉词、规范化标点、去重合并。若效果不佳，检查麦克风采样率是否为 16kHz。
- **桌宠遮挡/拦截了其他软件的鼠标点击？**
  透明窗口默认点击穿透到下层软件，仅悬停在桌宠/聊天面板上才接收点击。若仍被拦截，重启 Electron（重新 `start-all.bat`）即可。
- **Live2D 模型不显示？**
  确认 `public/live2d/live2dcubismcore.min.js` 已通过 `index.html` 的 `<script>` 全局加载，且模型路径 `baie/白厄live2d.1.3.model3.json` 存在。
- **退出登录后登录/注册输入框无法输入？**
  这是 Electron 无边框窗口焦点问题，已在 `LoginPanel` 挂载时主动 `window.focus()` + 聚焦输入框修复。
- **Vite / Electron 崩溃（`ERR_CONNECTION_REFUSED`）或前端改动不生效？**
  架构级改动（如组件重写、闹钟/记忆逻辑、Electron 主进程）不会热更新生效，请关闭窗口后重新双击 `start-all.bat` 全量重启。
- **飞书消息收不到 / 发不出去？**
  检查飞书开放平台应用配置（Verification Token、Encrypt Key、App ID/Secret）是否正确填入后端配置；确认 Webhook 回调地址已配置为 `http://<服务器IP>:8910/api/feishu/bot/webhook`。

---

## 未来规划

- [ ] SSE 流式对话（当前非流式因 Electron 兼容性）
- [ ] 更多 Live2D 模型切换（角色换装系统）
- [ ] 多语言支持（日文 / 英文 TTS）
- [ ] 任务日程管理（与闹钟联动）
- [ ] macOS / Linux 跨平台支持
- [ ] 插件系统（自定义技能）
- [ ] 云端同步聊天记录
