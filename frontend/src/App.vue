<template>
  <div
    class="cyberpet-app"
    @mousemove="onMouseMove"
    @mouseup="onDragEnd"
  >
    <!-- Live2D 桌宠 -->
    <div
      class="pet-wrapper"
      :style="petStyle"
      @mousedown.stop="onDragStart($event, 'pet')"
      @click.stop="toggleChat"
    >
      <Live2DCanvas
        ref="petRef"
        :width="300"
        :height="400"
        model-name="LLS"
        model-file="LSS/LSS.model3.json"
        :debug-canvas-bg="false"
        @loaded="onPetLoaded"
        @error="onPetError"
      />
      <!-- 透明点击层，保证整片区域都能点击 -->
      <div class="pet-click-layer" @click.stop="toggleChat"></div>
      <div class="pet-label">{{ statusText }}</div>
    </div>

    <!-- 聊天面板 -->
    <Transition name="chat-slide">
      <div
        v-if="chatVisible"
        class="chat-panel"
        :style="chatStyle"
        @click.stop
      >
        <!-- 聊天面板头部 -->
        <div
          class="chat-header"
          @mousedown.stop="onDragStart($event, 'chat')"
        >
          <span>🐱 小黑</span>
          <div class="chat-header-actions">
            <button
              class="header-btn mute-btn"
              :class="{ muted: isMuted }"
              :title="isMuted ? '取消静音' : '静音'"
              @mousedown.stop @click.prevent.stop="isMuted = !isMuted"
            >
              {{ isMuted ? '🔇' : '🔊' }}
            </button>
            <button class="chat-close" @mousedown.stop @click.prevent.stop="closeChat">✕</button>
          </div>
        </div>

        <!-- 消息列表 -->
        <div ref="chatBody" class="chat-body">
          <div
            v-for="(msg, i) in messages"
            :key="i"
            :class="['chat-bubble', msg.role]"
          >
            {{ msg.content }}
          </div>
          <div v-if="streaming" class="chat-bubble assistant streaming">
            {{ streaming }}<span class="cursor">▌</span>
          </div>
        </div>

        <!-- 输入区 -->
        <div class="chat-footer">
          <button
            class="mic-btn"
            :class="{ recording: listening }"
            :title="listening ? '停止录音' : '语音输入'"
            @click="toggleListening"
          >
            {{ listening ? '⏹' : '🎤' }}
          </button>
          <input
            ref="inputRef"
            v-model="inputText"
            class="chat-input"
            placeholder="和小黑说句话..."
            maxlength="100"
            :disabled="sending"
            @keydown.enter="sendMessage"
          />
          <button
            class="chat-send"
            :disabled="sending || !inputText.trim()"
            @click="sendMessage"
          >
            发送
          </button>
        </div>
      </div>
    </Transition>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, nextTick, onMounted } from 'vue'
import Live2DCanvas from './components/Live2DCanvas.vue'

// ========== TTS 桌宠说话 ==========
const isMuted = ref(false)

function speakText(text: string) {
  if (isMuted.value) return
  stopSpeaking()
  const u = new SpeechSynthesisUtterance(text)
  u.lang = 'zh-CN'
  u.rate = 1.0
  u.pitch = 1.1
  u.volume = 0.9
  // 尝试选一个中文女声
  const voices = speechSynthesis.getVoices()
  const zhVoice = voices.find(v => v.lang.startsWith('zh')) || voices[0]
  if (zhVoice) u.voice = zhVoice
  speechSynthesis.speak(u)
}

function stopSpeaking() {
  speechSynthesis.cancel()
}

// ========== 语音输入 ==========
const listening = ref(false)
let recognition: SpeechRecognition | null = null

function initSpeechRecognition() {
  const SR = window.SpeechRecognition || window.webkitSpeechRecognition
  if (!SR) return
  recognition = new SR()
  recognition.lang = 'zh-CN'
  recognition.interimResults = true
  recognition.continuous = true
  recognition.maxAlternatives = 1

  recognition.onresult = (e: SpeechRecognitionEvent) => {
    let final = ''
    let interim = ''
    for (let i = e.resultIndex; i < e.results.length; i++) {
      const t = e.results[i][0].transcript
      if (e.results[i].isFinal) final += t
      else interim += t
    }
    inputText.value = (final || interim).trim()
  }

  recognition.onerror = (e: SpeechRecognitionErrorEvent) => {
    console.warn('Speech error:', e.error)
    if (e.error === 'not-allowed' || e.error === 'service-not-allowed') {
      listening.value = false
    }
  }

  recognition.onend = () => {
    if (listening.value) {
      try { recognition?.start() } catch { /* ignore already-started */ }
    }
  }
}

function toggleListening() {
  if (!recognition) {
    initSpeechRecognition()
    if (!recognition) {
      alert('您的浏览器不支持语音输入（需要 Chrome）')
      return
    }
  }
  if (listening.value) {
    recognition!.stop()
    listening.value = false
  } else {
    try {
      recognition!.start()
      listening.value = true
      inputText.value = ''
    } catch {
      listening.value = false
    }
  }
}

onMounted(() => {
  // 预加载语音列表
  if ('speechSynthesis' in window) {
    speechSynthesis.getVoices()
    speechSynthesis.onvoiceschanged = () => { speechSynthesis.getVoices() }
  }
})

// ========== 桌宠状态 ==========
const statusText = ref('点击和我聊天吧~')
const petLoaded = ref(false)

function onPetLoaded(name: string) {
  petLoaded.value = true
  statusText.value = '戳我聊天~'
}

function onPetError(e: any) {
  statusText.value = '加载失败 😢'
  console.error('Pet load error:', e)
}

// ========== 拖拽 ==========
type DragTarget = 'pet' | 'chat' | null

const petPos = reactive({ x: 0, y: 0 })
const chatPos = reactive({ x: 10, y: 10 })
const dragging = ref<DragTarget>(null)
// 拖拽起点：窗口在屏幕上的位置 + 鼠标在屏幕上的位置
const dragStart = reactive({ winX: 0, winY: 0, mouseX: 0, mouseY: 0 })

const petStyle = computed(() => ({
  left: petPos.x + 'px',
  top: petPos.y + 'px',
}))

const chatStyle = computed(() => ({
  left: chatPos.x + 'px',
  top: chatPos.y + 'px',
}))

function closeChat() {
  chatVisible.value = false
  statusText.value = petLoaded.value ? '戳我聊天~' : '点击和我聊天吧~'
  resizeWindowForChat(false)
  stopSpeaking()
}

// 窗口大小自适应：对话框开/关时调整 Electron 窗口大小（紧贴内容，零透明边距）
function resizeWindowForChat(open: boolean) {
  // 记录桌宠当前在屏幕上的绝对位置（缩放前后保持一致）
  const [oldWX, oldWY] = window.electronAPI?.getWindowPosition() || [0, 0]
  const petScreenX = oldWX + petPos.x
  const petScreenY = oldWY + petPos.y

  const pw = 300, ph = 400   // pet 画布 300x400
  const cw = 380, ch = 480   // 聊天面板
  const gap = 20              // 宠和聊天面板之间的间距

  if (open) {
    petPos.x = cw + gap
    petPos.y = (ch - ph) / 2  // 宠垂直居中于聊天面板
    chatPos.x = 0
    chatPos.y = 0
    window.electronAPI?.resizePetWindow(cw + pw + gap, Math.max(ch, ph))
  } else {
    petPos.x = 0
    petPos.y = 0
    chatPos.x = 0
    chatPos.y = 0
    window.electronAPI?.resizePetWindow(pw, ph)
  }

  // 补偿窗口位置：让桌宠在屏幕上的绝对坐标不变
  window.electronAPI?.setWindowPosition(
    petScreenX - petPos.x,
    petScreenY - petPos.y
  )
}

function onDragStart(e: MouseEvent, target: DragTarget) {
  dragging.value = target
  // 记录拖拽开始时窗口在屏幕上的位置 + 鼠标在屏幕上的绝对坐标
  const [wx, wy] = window.electronAPI?.getWindowPosition() || [0, 0]
  dragStart.winX = wx
  dragStart.winY = wy
  dragStart.mouseX = e.screenX
  dragStart.mouseY = e.screenY
}

function onMouseMove(e: MouseEvent) {
  // 鼠标追踪（视线跟随）- 用当前窗口内的坐标
  if (petLoaded.value) {
    petRef.value?.live2d?.lookAt(e.clientX, e.clientY)
  }

  // 拖拽：用 screenX/screenY 屏幕绝对坐标计算，不会抖动
  if (!dragging.value) return
  const newX = dragStart.winX + (e.screenX - dragStart.mouseX)
  const newY = dragStart.winY + (e.screenY - dragStart.mouseY)
  window.electronAPI?.setWindowPosition(newX, newY)
}

function onDragEnd() {
  dragging.value = null
}

// ========== 聊天 ==========
interface ChatMessage {
  role: 'user' | 'assistant'
  content: string
}

const chatVisible = ref(false)
const messages = ref<ChatMessage[]>([])
const inputText = ref('')
const sending = ref(false)
const streaming = ref('')
const chatBody = ref<HTMLDivElement>()
const inputRef = ref<HTMLInputElement>()
const petRef = ref<InstanceType<typeof Live2DCanvas>>()

function toggleChat() {
  // 拖拽中不触发
  if (dragging.value) return
  chatVisible.value = !chatVisible.value
  if (chatVisible.value) {
    statusText.value = '聊天中...'
    resizeWindowForChat(true)
    nextTick(() => inputRef.value?.focus())
  } else {
    statusText.value = petLoaded.value ? '戳我聊天~' : '点击和我聊天吧~'
    resizeWindowForChat(false)
  }
}

function scrollToBottom() {
  nextTick(() => {
    const el = chatBody.value
    if (el) el.scrollTop = el.scrollHeight
  })
}

async function sendMessage() {
  const text = inputText.value.trim()
  if (!text || sending.value) return

  stopSpeaking()

  messages.value.push({ role: 'user', content: text })
  inputText.value = ''
  scrollToBottom()

  sending.value = true
  streaming.value = ''
  statusText.value = '小黑正在输入...'

  try {
    const resp = await fetch('http://localhost:8910/api/text-chat', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ message: text }),
    })

    if (!resp.ok || !resp.body) throw new Error(`HTTP ${resp.status}`)

    const reader = resp.body.getReader()
    const decoder = new TextDecoder()
    let buffer = ''

    while (true) {
      const { done, value } = await reader.read()
      if (done) break

      buffer += decoder.decode(value, { stream: true })
      const lines = buffer.split('\n')
      buffer = lines.pop() || ''

      for (const line of lines) {
        if (line.startsWith('data:')) {
          const data = line.slice(5).trim()
          if (data === '[DONE]') continue
          try {
            const json = JSON.parse(data)
            const content = json?.choices?.[0]?.delta?.content
            if (content) {
              streaming.value += content
              scrollToBottom()
            }
          } catch {
            streaming.value += data
            scrollToBottom()
          }
        }
      }
    }
  } catch (e: any) {
    console.error('Chat error:', e)
    streaming.value = ''
    messages.value.push({
      role: 'assistant',
      content: '呜呜，网络出错了，请稍后再试~',
    })
    scrollToBottom()
  } finally {
    if (streaming.value) {
      messages.value.push({ role: 'assistant', content: streaming.value })
      // 朗读 AI 回复
      speakText(streaming.value)
    }
    streaming.value = ''
    sending.value = false
    scrollToBottom()
    statusText.value = chatVisible.value ? '聊天中...' : '戳我聊天~'
  }
}

// ========== 初始化 ==========
// 窗口初始大小在 main.cjs 中已设为 320x450（仅宠物区域），petPos=(0,0)，无需额外调整
</script>

<style>
/* 全局重置 - Electron 无边框窗口 */
html, body {
  margin: 0;
  padding: 0;
  width: 100%;
  height: 100%;
  overflow: hidden;
  background: transparent;
  user-select: none;
  -webkit-app-region: no-drag;
}

#app {
  width: 100%;
  height: 100%;
}
</style>

<style scoped>
.cyberpet-app {
  width: 100%;
  height: 100%;
  position: relative;
}

/* ========== 桌宠 ========== */
.pet-wrapper {
  position: absolute;
  width: 300px;
  height: 400px;
  cursor: grab;
  transition: filter 0.2s;
}
.pet-wrapper:active {
  cursor: grabbing;
}
.pet-wrapper:hover {
  filter: brightness(1.08) drop-shadow(0 0 12px rgba(168, 85, 247, 0.4));
}

.pet-click-layer {
  position: absolute;
  inset: 0;
  z-index: 10;
  cursor: pointer;
}

.pet-label {
  text-align: center;
  margin-top: -30px;
  font-size: 13px;
  color: rgba(255, 255, 255, 0.85);
  text-shadow: 0 1px 4px rgba(0, 0, 0, 0.5);
  pointer-events: none;
  animation: float-label 2s ease-in-out infinite;
}

@keyframes float-label {
  0%, 100% { transform: translateY(0); }
  50% { transform: translateY(-6px); }
}

/* ========== 聊天面板 ========== */
.chat-panel {
  position: absolute;
  width: 380px;
  height: 480px;
  background: rgba(30, 30, 50, 0.95);
  backdrop-filter: blur(16px);
  border-radius: 16px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  box-shadow: 0 8px 40px rgba(0, 0, 0, 0.5);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.chat-header {
  padding: 12px 16px;
  background: rgba(168, 85, 247, 0.15);
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 14px;
  color: #e0d0ff;
  cursor: grab;
}
.chat-header:active {
  cursor: grabbing;
}

.chat-header-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}

.header-btn {
  background: none;
  border: none;
  font-size: 16px;
  cursor: pointer;
  padding: 4px 6px;
  border-radius: 6px;
  transition: all 0.2s;
}
.header-btn:hover {
  background: rgba(255, 255, 255, 0.1);
}

.mute-btn.muted {
  opacity: 0.5;
  filter: grayscale(0.8);
}

.chat-close {
  background: none;
  border: none;
  color: rgba(255, 255, 255, 0.5);
  font-size: 16px;
  cursor: pointer;
  padding: 4px 8px;
  border-radius: 6px;
  transition: all 0.2s;
}
.chat-close:hover {
  background: rgba(255, 255, 255, 0.1);
  color: #fff;
}

.chat-body {
  flex: 1;
  padding: 12px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.chat-bubble {
  max-width: 85%;
  padding: 8px 12px;
  border-radius: 12px;
  font-size: 13px;
  line-height: 1.6;
  word-break: break-word;
  white-space: pre-wrap;
}
.chat-bubble.user {
  align-self: flex-end;
  background: linear-gradient(135deg, #7c3aed, #a855f7);
  color: #fff;
  border-bottom-right-radius: 4px;
}
.chat-bubble.assistant {
  align-self: flex-start;
  background: rgba(255, 255, 255, 0.08);
  color: #ddd;
  border-bottom-left-radius: 4px;
}
.chat-bubble.assistant.streaming {
  border-left: 2px solid #a855f7;
}

.cursor {
  animation: blink 0.8s infinite;
  color: #a855f7;
}
@keyframes blink {
  0%, 100% { opacity: 1; }
  50% { opacity: 0; }
}

.chat-footer {
  padding: 10px 12px;
  border-top: 1px solid rgba(255, 255, 255, 0.08);
  display: flex;
  gap: 8px;
}

.chat-input {
  flex: 1;
  padding: 8px 12px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.06);
  color: #fff;
  font-size: 13px;
  outline: none;
  transition: border-color 0.2s;
}
.chat-input:focus {
  border-color: #a855f7;
}
.chat-input::placeholder {
  color: rgba(255, 255, 255, 0.3);
}

.mic-btn {
  padding: 8px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.06);
  color: #ccc;
  font-size: 15px;
  cursor: pointer;
  transition: all 0.2s;
  flex-shrink: 0;
}
.mic-btn:hover {
  border-color: #a855f7;
  background: rgba(168, 85, 247, 0.1);
}
.mic-btn.recording {
  border-color: #ef4444;
  background: rgba(239, 68, 68, 0.2);
  color: #ef4444;
  animation: pulse-rec 1.2s ease-in-out infinite;
}

@keyframes pulse-rec {
  0%, 100% { box-shadow: 0 0 0 0 rgba(239, 68, 68, 0.4); }
  50% { box-shadow: 0 0 0 6px rgba(239, 68, 68, 0); }
}

.chat-send {
  padding: 8px 16px;
  border: none;
  border-radius: 10px;
  background: #7c3aed;
  color: #fff;
  font-size: 13px;
  cursor: pointer;
  transition: all 0.2s;
}
.chat-send:hover:not(:disabled) {
  background: #a855f7;
}
.chat-send:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

/* ========== 动画 ========== */
.chat-slide-enter-active {
  transition: all 0.3s cubic-bezier(0.34, 1.56, 0.64, 1);
}
.chat-slide-leave-active {
  transition: all 0.2s ease-in;
}
.chat-slide-enter-from {
  opacity: 0;
  transform: scale(0.8) translateX(60px);
}
.chat-slide-leave-to {
  opacity: 0;
  transform: scale(0.9) translateX(30px);
}

/* 自定义滚动条 */
.chat-body::-webkit-scrollbar {
  width: 4px;
}
.chat-body::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.15);
  border-radius: 2px;
}
</style>
