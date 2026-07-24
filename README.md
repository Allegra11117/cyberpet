# 🐱 CyberPet — AI 桌面宠物

> **一款基于 AI 大模型的桌面宠物应用，支持语音/文字对话、Live2D 角色展示和桌面悬浮交互。**

---

## 目录

- [项目简介](#项目简介)
- [核心功能](#核心功能)
- [技术架构](#技术架构)
- [系统架构图](#系统架构图)
- [数据流说明](#数据流说明)
- [项目结构](#项目结构)
- [快速开始](#快速开始)
- [API 接口文档](#api-接口文档)
- [配置说明](#配置说明)
- [开发环境](#开发环境)

---

## 项目简介

CyberPet 是一个基于 **Spring Boot 3 + Vue 3 + Electron** 的全栈桌面应用。用户可以通过**文字**或**语音**与一个 Live2D 虚拟宠物进行实时对话。应用集成了**阿里云百炼大模型（通义千问）**、**Paraformer 实时语音识别**以及**CosyVoice 语音合成**，实现了类 GPT-4o 的多模态交互体验。

宠物以透明无边框窗口悬浮在桌面上，支持拖拽移动、视线跟随鼠标、聊天记忆等功能。

---

## 核心功能

| 功能 | 描述 |
|------|------|
| 🤖 **AI 对话** | 基于通义千问 qwen-turbo 大模型，支持流式 SSE 逐字输出，带聊天历史上下文记忆 |
| 🎤 **语音输入** | 前端 WAV 编码 + 后端 Paraformer 实时语音识别，支持全局快捷键触发 |
| 🔊 **语音合成** | 浏览器内置 SpeechSynthesis API 流式朗读，支持逐句断句 |
| 🎭 **Live2D 桌宠** | 支持 Cubism 4 模型渲染，视线跟随鼠标平滑追踪，点击互动 |
| 🪟 **桌面悬浮** | Electron 透明无边框窗口，始终置顶，可拖拽移动 |
| 💾 **聊天记忆** | JSON 文件持久化聊天记录，上下文窗口 10 条消息 |
| ⌨️ **全局快捷键** | 可自定义快捷键触发语音输入，支持持久化配置 |
| 🔍 **历史搜索** | 支持关键词搜索聊天记录并高亮显示 |
| 🖥️ **设置面板** | 系统托盘 + 独立设置窗口，可视化修改快捷键 |

---

## 技术架构

```
┌─────────────────────────────────────────────────────────────┐
│                    Electron Desktop Shell                    │
│                                                              │
│  ┌───────────────────────────┐  ┌─────────────────────────┐ │
│  │     Vue 3 渲染进程          │  │    设置窗口 (#settings)   │ │
│  │                           │  │    - 全局快捷键配置       │ │
│  │  ┌─────────────────────┐  │  └─────────────────────────┘ │
│  │  │  Live2D Model       │  │                              │
│  │  │  (PixiJS 渲染)      │  │                              │
│  │  │  - 视线追踪          │  │                              │
│  │  │  - 拖拽移动          │  │                              │
│  │  └─────────────────────┘  │                              │
│  │                           │                              │
│  │  ┌─────────────────────┐  │                              │
│  │  │  聊天面板             │  │                              │
│  │  │  - 文字/语音输入      │  │                              │
│  │  │  - SSE 流式显示      │  │                              │
│  │  │  - TTS 语音朗读      │  │                              │
│  │  │  - 搜索 / 清空历史   │  │                              │
│  │  └─────────────────────┘  │                              │
│  └───────────┬───────────────┘                              │
│              │  HTTP REST + SSE (localhost:8910)             │
└──────────────┼──────────────────────────────────────────────┘
               │
┌──────────────┼──────────────────────────────────────────────┐
│              ▼         Spring Boot 3 后端服务                 │
│                                                              │
│  ┌──────────────────┐  ┌──────────────┐  ┌───────────────┐ │
│  │  ChatController  │  │ AsrController│  │ ChatHistory   │ │
│  │  /api/text-chat  │  │ /api/asr     │  │ Service        │ │
│  │  /api/tts         │  │              │  │ (JSON 文件)   │ │
│  └───┬──────┬───────┘  └──────┬───────┘  └───────────────┘ │
│      │      │                 │                              │
│      ▼      ▼                 ▼                              │
│  ChatService  TtsService   AsrService                       │
│  (Spring AI)  (HTTP)       (WebSocket)                      │
│      │          │              │                              │
└──────┼──────────┼──────────────┼──────────────────────────────┘
       │          │              │
       ▼          ▼              ▼
┌──────────────────────────────────────────────────────────────┐
│                  阿里云百炼 API 平台                           │
│                                                              │
│  qwen-turbo (对话)  │  cosyvoice-v1 (TTS)  │  paraformer     │
│                     │                       │  -realtime-v2  │
│  OpenAI 兼容协议    │  HTTP POST            │  WebSocket     │
└──────────────────────────────────────────────────────────────┘
```

### 技术栈

| 层级 | 技术 | 版本 |
|------|------|------|
| **后端框架** | Spring Boot | 3.4.7 |
| **AI 客户端** | Spring AI (OpenAI 兼容) | 1.1.4 |
| **大语言模型** | 阿里云百炼 · 通义千问 Turbo | qwen-turbo |
| **语音识别** | 阿里云百炼 · Paraformer 实时 | v2 |
| **语音合成** | 阿里云百炼 · CosyVoice | v1 |
| **WebSocket** | Java-WebSocket | 1.5.6 |
| **前端框架** | Vue 3 (Composition API) | 3.4 |
| **语言** | TypeScript | 5.4 |
| **构建工具** | Vite | 5.2 |
| **桌面框架** | Electron | 30 |
| **Live2D 渲染** | PixiJS + pixi-live2d-display | 7.3 / 0.5.0 |
| **运行时** | Java | 21 |
| **构建工具** | Maven Wrapper | 3.x |

---

## 数据流说明

### 1. 文字聊天（SSE 流式）

```
用户输入文字
  → App.vue → POST /api/text-chat
    → ChatController 加载最近 10 条历史上下文
    → ChatService → Spring AI ChatClient → 阿里云百炼 qwen-turbo
    → Flux<String> 逐 token 流式返回
  → SseEmitter 逐块推送
→ 前端 ReadableStream 接收
  → 消息实时渲染 + SpeechSynthesis 逐句 TTS 朗读
→ 完成后 ChatHistoryService 持久化到 chat-history.json
```

### 2. 语音输入（WAV + ASR）

```
按下全局快捷键 / 点击麦克风按钮
  → getUserMedia 获取麦克风
  → ScriptProcessorNode 采样 (Float32, 16000Hz)
  → encodeWav() 编码为 WAV Blob
  → POST /api/asr (multipart/form-data)
    → AsrService WebSocket 连接阿里云 paraformer-realtime-v2
    → 分块发送音频 → 实时收集识别结果
    → 后处理去重合并 ("你 你好" → "你好")
→ 返回 JSON { text: "识别文本" }
→ 自动填入输入框 → 自动 sendMessage()
```

### 3. Live2D 渲染管线

```
Live2DCanvas.vue
  → PixiManager.ts (PixiJS Application, 2x DPR)
    → Live2DManager.ts
      → Cubism 4 Runtime → .model3.json 加载
      → ticker 驱动：视线追踪（鼠标位置平滑插值）
      → 参数控制：ParamAngleX/Y/Z, ParamEyeBallX/Y, ParamBodyAngleZ
      → 点击触发 Motion 动画序列
```

---

## 项目结构

```
cyberpet/
├── start-all.bat                        # 一键启动脚本
│
├── backend/                             # Spring Boot 后端
│   ├── pom.xml                          # Maven 依赖配置
│   ├── mvnw.cmd                         # Maven Wrapper (Windows)
│   ├── chat-history.json                # 聊天历史文件
│   └── src/main/java/com/cyberpet/
│       ├── CyberpetApplication.java     # 应用入口
│       ├── config/
│       │   └── AiConfig.java            # Spring AI Bean 配置
│       ├── controller/
│       │   ├── Chatcontroller.java      # 聊天 + TTS + 历史 API
│       │   └── AsrController.java       # 语音识别 API
│       ├── model/
│       │   └── ChatMessage.java         # 消息模型 (role/content/timestamp)
│       ├── service/
│       │   ├── Chatservice.java         # AI 对话核心 (Spring AI)
│       │   ├── AsrService.java          # WebSocket ASR 客户端
│       │   ├── TtsService.java          # HTTP TTS 客户端
│       │   └── ChatHistoryService.java  # JSON 文件持久化
│       └── desktop/
│           └── CyberPetDesktop.java     # 备用 Java Swing 客户端
│
└── frontend/                            # Vue 3 + Electron 前端
    ├── package.json                     # NPM 依赖
    ├── vite.config.ts                   # Vite 配置
    ├── index.html                       # 入口 HTML
    ├── electron/
    │   ├── main.cjs                     # Electron 主进程
    │   ├── preload.cjs                  # IPC 桥接 (contextBridge)
    │   └── tray-icon.png                # 托盘图标
    ├── public/live2d/                   # Live2D 模型资源
    │   ├── live2dcubismcore.min.js      # Cubism 4 运行时
    │   └── LLS/                         # 角色模型目录
    └── src/
        ├── main.ts                      # Vue 入口 (createApp)
        ├── App.vue                      # 主组件 (~1450 行)
        ├── components/
        │   └── Live2DCanvas.vue         # Live2D 画布封装
        └── live2d/
            ├── PixiManager.ts           # PixiJS 生命周期管理
            └── Live2DManager.ts         # Live2D 模型与动画控制
```

---

## 快速开始

### 前置要求

- **Java 21** 或以上
- **Node.js 20** 或以上
- **Maven**（项目内置 Maven Wrapper，无需手动安装）
- Windows 10/11 操作系统

### 环境变量配置

在 `backend/src/main/resources/application.properties` 中配置阿里云百炼 API Key：

```properties
spring.ai.openai.api-key=你的阿里云百炼 API Key
```

> API Key 可在 [阿里云百炼控制台](https://bailian.console.aliyun.com/) 获取。

### 一键启动

双击项目根目录的 `start-all.bat`，脚本将自动完成：

1. 清理旧进程
2. 启动后端 Spring Boot 服务（端口 `8910`）
3. 启动前端 Vite 开发服务器（端口 `5173`）
4. 启动 Electron 桌面窗口

### 手动启动

```bash
# 终端 1：启动后端
cd backend
.\mvnw.cmd spring-boot:run

# 终端 2：启动前端
cd frontend
npm install        # 首次运行需安装依赖
npm run dev

# 终端 3：启动 Electron
cd frontend
npx electron . --dev
```

### 测试后端 API

浏览器打开 `http://localhost:8910/test-chat.html` 可以直接测试 AI 对话功能。

---

## API 接口文档

### 聊天相关

| 方法 | 路径 | Content-Type | 说明 |
|------|------|-------------|------|
| `POST` | `/api/text-chat` | `application/json` | SSE 流式聊天（支持上下文） |
| `POST` | `/api/tts` | `application/json` | 文本转语音合成 |

**请求体** (`/api/text-chat`)：
```json
{ "message": "你好，小黑！" }
```

**响应** (`text/event-stream`)：
```
data: 你好
data: 呀！
data: [DONE]
```

### 语音识别

| 方法 | 路径 | Content-Type | 说明 |
|------|------|-------------|------|
| `POST` | `/api/asr` | `multipart/form-data` | 上传 WAV 音频，返回识别文本 |

**响应**：
```json
{ "text": "你好小黑" }
```

### 聊天历史

| 方法 | 路径 | 说明 |
|------|------|------|
| `GET` | `/api/chat-history` | 获取全部聊天历史 |
| `POST` | `/api/chat-history` | 保存聊天历史 |
| `DELETE` | `/api/chat-history` | 清空聊天历史 |

---

## 配置说明

| 配置项 | 位置 | 说明 |
|--------|------|------|
| 后端端口 | `application.properties` `server.port` | 默认 `8910` |
| AI 模型 | `application.properties` `spring.ai.openai.chat.options.model` | 默认 `qwen-turbo` |
| 系统提示词 | `application.properties` `bailian.system-prompt` | 桌宠人设描述 |
| 窗口大小 | `frontend/electron/main.cjs` `winW/winH` | 默认 300×400 |
| 快捷键 | 通过设置窗口可视化修改，持久化到 `cyberpet-config.json` | 默认 `Ctrl+Alt+L` |

---

## 开发环境

| 工具 | 说明 |
|------|------|
| IDE | IntelliJ IDEA (后端) + VS Code (前端) |
| 后端调试 | `mvnw.cmd spring-boot:run`，日志输出到控制台 |
| 前端调试 | `npm run dev` + 浏览器 DevTools |
| Electron Debug | 启动参数加 `--dev` 可打开 DevTools |
| API 测试 | 浏览器访问 `http://localhost:8910/test-chat.html` |

---

## 未来规划

- [ ] 多角色模型切换（Live2D 换装）
- [ ] 情感识别与表情联动
- [ ] 桌面提醒与闹钟功能
- [ ] 多语言支持
- [ ] 打包为独立安装程序（electron-builder）

---

## 开发者

本项目为课程设计作品，综合运用了 Spring Boot、Vue 3、Electron、Live2D Cubism SDK 以及阿里云百炼 AI 平台等技术栈。

---

*Built with Spring Boot 3 · Vue 3 · Electron 30 · Alibaba Cloud Model Studio*
