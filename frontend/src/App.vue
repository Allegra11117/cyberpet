<template>
  <!-- ========== 设置窗口（hash=#settings） ========== -->
  <div v-if="isSettingsWindow" class="settings-window">
    <div class="settings-header">
      <span>🐱 CyberPet 设置</span>
      <button class="settings-close" @click="closeSettings">✕</button>
    </div>
    <div class="settings-body">
      <!-- 快捷键配置 -->
      <div class="settings-section">
        <div class="section-title">快捷键设置</div>
        <p class="section-desc">录制语音输入的全局快捷键</p>

        <!-- 当前快捷键 -->
        <div class="shortcut-current">
          当前快捷键<span class="key-badge">{{ currentShortcut }}</span>
        </div>

        <!-- 未捕获状态：显示设置按钮 -->
        <button
          v-if="!capturing && !capturedKey"
          class="shortcut-set-btn"
          @click="startCapture"
        >
          设置快捷键
        </button>

        <!-- 正在捕获：显示动画文字 -->
        <div v-if="capturing" class="capturing-wrapper">
          <span class="capturing-text">正在监听按键...</span>
          <button class="shortcut-cancel-btn" @click="cancelCapture">取消</button>
        </div>

        <!-- 已捕获到按键：显示新快捷键并保存 -->
        <div v-if="capturedKey && !capturing" class="captured-result">
          <div class="captured-key-display">
            新快捷键：<span class="key-badge new-key">{{ capturedKey }}</span>
          </div>
          <div class="captured-actions">
            <button class="shortcut-save-btn" @click="saveShortcut">保存</button>
            <button class="shortcut-retry-btn" @click="startCapture">重新设置</button>
          </div>
        </div>
      </div>
    </div>
  </div>

  <!-- ========== 主窗口（宠物 + 聊天） ========== -->
  <div v-else class="cyberpet-app"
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
              class="header-btn search-btn"
              :class="{ active: searchVisible }"
              title="搜索聊天记录"
              @mousedown.stop @click.prevent.stop="searchVisible = !searchVisible"
            >
              🔍
            </button>
            <button
              class="header-btn clear-btn"
              title="清空聊天记录"
              @mousedown.stop @click.prevent.stop="clearHistory"
            >
              🗑
            </button>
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

        <!-- 搜索栏 -->
        <div
          v-show="searchVisible"
          class="search-bar"
          @mousedown.stop
          @click.stop
        >
          <input
            ref="searchInput"
            v-model="searchKeyword"
            class="search-input"
            placeholder="输入关键词搜索聊天记录..."
            @focus="onSearchFocus"
            @keydown.stop
            @mousedown.stop
          />
          <span class="search-result-count" v-if="searchKeyword.trim()">
            {{ filteredCount > 0 ? '找到 ' + filteredCount + ' 条' : '无匹配结果' }}
          </span>
          <button
            class="search-close-btn"
            @mousedown.stop
            @click.prevent.stop="closeSearch"
          >✕</button>
        </div>

        <!-- 消息列表 -->
        <div ref="chatBody" class="chat-body">
          <div v-if="displayMessages.length === 0 && searchKeyword.trim()" class="search-empty">
            没有找到包含 "{{ searchKeyword }}" 的消息
          </div>
          <div
            v-for="(msg, i) in displayMessages"
            :key="i"
            :class="['chat-bubble', msg.role]"
          >
            <span v-if="msg.role === 'user'">🧑 </span>
            <span v-else>🐱 </span>
            <span v-html="highlightText(msg.content)"></span>
            <div class="msg-time">{{ formatTime(msg.timestamp) }}</div>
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
import { ref, reactive, computed, nextTick, onMounted, watch } from 'vue'
import Live2DCanvas from './components/Live2DCanvas.vue'
import { TtsQueue, SentenceProcessor } from './tts/TtsQueue'

// ========== TTS 桌宠说话（云端 CosyVoice + Web Audio 缓冲队列） ==========
const isMuted = ref(false)

const ttsQueue = new TtsQueue()
const sentenceProc = new SentenceProcessor(ttsQueue, () => isMuted.value)

// 静音按钮：立即停掉所有声音
watch(isMuted, (muted) => {
  if (muted) ttsQueue.cancel()
})

// ========== 语音输入（AudioWorkletNode + 后端阿里云 ASR） ==========
const listening = ref(false)
let mediaStream: MediaStream | null = null
let audioContext: AudioContext | null = null
let sourceNode: MediaStreamAudioSourceNode | null = null
let audioWorkletNode: AudioWorkletNode | null = null
let audioChunks: Float32Array[] = []

function writeString(view: DataView, offset: number, str: string) {
  for (let i = 0; i < str.length; i++) {
    view.setUint8(offset + i, str.charCodeAt(i))
  }
}

/** 将 Float32 单声道采样编码成 16kHz 16-bit WAV */
async function encodeWav(samples: Float32Array, originalSampleRate: number): Promise<Blob> {
  const targetRate = 16000
  let finalSamples = samples

  // 兜底重采样（AudioContext 已强制 16kHz，通常无需此步骤）
  if (originalSampleRate !== targetRate) {
    const duration = samples.length / originalSampleRate
    const targetLength = Math.floor(duration * targetRate)
    const offlineCtx = new OfflineAudioContext(1, targetLength, targetRate)
    const buffer = offlineCtx.createBuffer(1, samples.length, originalSampleRate)
    buffer.copyToChannel(new Float32Array(samples), 0)
    const source = offlineCtx.createBufferSource()
    source.buffer = buffer
    source.connect(offlineCtx.destination)
    source.start()
    const rendered = await offlineCtx.startRendering()
    finalSamples = rendered.getChannelData(0)
  }

  // Float32 → PCM 16-bit
  const numSamples = finalSamples.length
  const wav = new ArrayBuffer(44 + numSamples * 2)
  const view = new DataView(wav)
  writeString(view, 0, 'RIFF')
  view.setUint32(4, 36 + numSamples * 2, true)
  writeString(view, 8, 'WAVE')
  writeString(view, 12, 'fmt ')
  view.setUint32(16, 16, true)       // PCM
  view.setUint16(20, 1, true)        // PCM 格式
  view.setUint16(22, 1, true)        // 单声道
  view.setUint32(24, targetRate, true)
  view.setUint32(28, targetRate * 2, true) // 字节率
  view.setUint16(32, 2, true)        // 块对齐
  view.setUint16(34, 16, true)       // 位深度
  writeString(view, 36, 'data')
  view.setUint32(40, numSamples * 2, true)

  // 写入 PCM 数据
  const pcmView = new DataView(wav, 44)
  for (let i = 0; i < numSamples; i++) {
    const s = Math.max(-1, Math.min(1, finalSamples[i]))
    pcmView.setInt16(i * 2, s < 0 ? s * 0x8000 : s * 0x7FFF, true)
  }

  return new Blob([wav], { type: 'audio/wav' })
}

async function startRecording() {
  try {
    audioChunks = []
    // 请求 16kHz 单声道，减少浏览器重采样失真
    mediaStream = await navigator.mediaDevices.getUserMedia({
      audio: { sampleRate: 16000, channelCount: 1, echoCancellation: true, noiseSuppression: true }
    })
    // 强制 AudioContext 使用 16kHz，Chromium/Electron 完全支持
    audioContext = new AudioContext({ sampleRate: 16000 })
    sourceNode = audioContext.createMediaStreamSource(mediaStream)

    // AudioWorkletNode 替代已废弃的 ScriptProcessorNode
    await audioContext.audioWorklet.addModule('./audio-processor.js')
    audioWorkletNode = new AudioWorkletNode(audioContext, 'audio-capture-processor')

    audioWorkletNode.port.onmessage = (e: MessageEvent) => {
      const samples: Float32Array = e.data.samples
      if (samples && samples.length > 0) {
        audioChunks.push(new Float32Array(samples))
      }
    }

    sourceNode.connect(audioWorkletNode)
    // 无需连接 destination：AudioWorklet 不产生输出，无扬声器回声
    listening.value = true
    statusText.value = '正在听...'
  } catch (e) {
    console.error('启动录音失败:', e)
    alert('无法访问麦克风，请检查权限设置')
    listening.value = false
  }
}

async function stopRecording() {
  listening.value = false

  // 彻底断开并释放所有音频资源，避免阻塞后续键盘输入
  if (audioWorkletNode) {
    audioWorkletNode.port.onmessage = null
    audioWorkletNode.disconnect()
    audioWorkletNode = null
  }
  sourceNode?.disconnect()
  sourceNode = null
  mediaStream?.getTracks().forEach(t => t.stop())
  mediaStream = null
  // AudioContext 已强制 16kHz，无需重采样
  const sampleRate = audioContext?.sampleRate || 16000
  await audioContext?.close()
  audioContext = null

  if (audioChunks.length === 0) {
    // 恢复输入框焦点，确保键盘可用
    nextTick(() => inputRef.value?.focus())
    return
  }

  // 合并采样
  const totalLength = audioChunks.reduce((sum, c) => sum + c.length, 0)
  const merged = new Float32Array(totalLength)
  let offset = 0
  for (const chunk of audioChunks) {
    merged.set(chunk, offset)
    offset += chunk.length
  }
  audioChunks = []

  try {
    const wavBlob = await encodeWav(merged, sampleRate)
    const formData = new FormData()
    formData.append('audio', wavBlob, 'voice.wav')

    statusText.value = '识别中...'
    const resp = await fetch('http://localhost:8910/api/asr', {
      method: 'POST',
      body: formData,
    })

    if (!resp.ok) {
      throw new Error(`ASR HTTP ${resp.status}`)
    }
    const json = await resp.json()
    const text = (json.text || '').trim()
    if (text) {
      inputText.value = text
      sendMessage()
    } else {
      inputText.value = ''
      statusText.value = '没听清，再说一次吧~'
      nextTick(() => inputRef.value?.focus())
    }
  } catch (e: any) {
    console.error('ASR error:', e)
    alert('语音识别失败：' + e.message)
    inputText.value = ''
    statusText.value = '语音识别出错了'
    nextTick(() => inputRef.value?.focus())
  }
}

function toggleListening() {
  if (listening.value) {
    stopRecording()
  } else {
    startRecording()
  }
}

onMounted(() => {
  // 确保点击窗口任何位置时获取键盘焦点（Electron 无边框窗口必须有此处理）
  document.addEventListener('mousedown', () => window.focus(), { passive: true })
  
  // 加载聊天历史
  loadHistory()
  // 获取当前快捷键
  if (window.electronAPI?.getShortcut) {
    currentShortcut.value = window.electronAPI.getShortcut()
  }
  // 监听全局快捷键 → 触发语音输入
  if (window.electronAPI?.onToggleRecording) {
    window.electronAPI.onToggleRecording(() => {
      console.log('[Shortcut] 快捷键触发，切换录音状态')
      // 如果聊天面板没打开，自动打开以显示录音状态
      if (!chatVisible.value) {
        chatVisible.value = true
        nextTick(() => scrollToBottom())
      }
      toggleListening()
    })
  }
})

// ========== 时间格式化 ==========
function formatTime(ts: number): string {
  if (!ts) return ''
  const d = new Date(ts)
  const pad = (n: number) => String(n).padStart(2, '0')
  return d.getFullYear() + '年' + (d.getMonth() + 1) + '月' + d.getDate() + '日 ' +
         pad(d.getHours()) + ':' + pad(d.getMinutes())
}

// ========== 聊天历史持久化 ==========
const API_BASE = 'http://localhost:8910/api'

async function loadHistory() {
  try {
    const resp = await fetch(API_BASE + '/chat-history')
    if (resp.ok) {
      const data: ChatMessage[] = await resp.json()
      if (data && data.length > 0) {
        messages.value = data
        scrollToBottom()
      }
    }
  } catch (e) {
    console.error('加载聊天历史失败:', e)
  }
}

async function saveHistory() {
  try {
    await fetch(API_BASE + '/chat-history', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(messages.value),
    })
  } catch (e) {
    console.error('保存聊天历史失败:', e)
  }
}

async function clearHistory() {
  if (!confirm('确定要清空所有聊天记录吗？')) return
  messages.value = []
  streaming.value = ''
  try {
    await fetch(API_BASE + '/chat-history', { method: 'DELETE' })
  } catch (e) {
    console.error('清空聊天历史失败:', e)
  }
  statusText.value = '聊天空了，说点什么吧~'
  // 清空后退出搜索模式
  closeSearch()
}

// ========== 聊天记录搜索 ==========
const searchVisible = ref(false)
const searchKeyword = ref('')
const searchInput = ref<HTMLInputElement>()

// 搜索结果数量
const filteredCount = computed(() => {
  if (!searchKeyword.value.trim()) return messages.value.length
  const kw = searchKeyword.value.trim().toLowerCase()
  return messages.value.filter(m => m.content.toLowerCase().includes(kw)).length
})

// 显示的聊天消息（搜索时过滤）
const displayMessages = computed(() => {
  if (!searchKeyword.value.trim()) return messages.value
  const kw = searchKeyword.value.trim().toLowerCase()
  return messages.value.filter(m => m.content.toLowerCase().includes(kw))
})

function onSearchFocus() {
  // 搜索框获得焦点时不做额外操作
}

// 监听搜索关键词变化，更新过滤结果和滚动
watch(searchKeyword, () => {
  nextTick(() => {
    const el = chatBody.value
    if (el) el.scrollTop = 0
  })
})

function closeSearch() {
  searchVisible.value = false
  searchKeyword.value = ''
  nextTick(() => scrollToBottom())
}

// 自动聚焦搜索框
watch(searchVisible, (visible) => {
  if (visible) nextTick(() => searchInput.value?.focus())
})

// 高亮搜索关键词
function highlightText(text: string): string {
  if (!searchKeyword.value.trim()) return escapeHtml(text)
  const kw = searchKeyword.value.trim()
  const escaped = escapeHtml(text)
  const escapedKw = escapeHtml(kw)
  const regex = new RegExp('(' + escapedKw.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + ')', 'gi')
  return escaped.replace(regex, '<mark class="search-highlight">$1</mark>')
}

function escapeHtml(str: string): string {
  const div = document.createElement('div')
  div.textContent = str
  return div.innerHTML
}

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
  ttsQueue.cancel()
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
  timestamp: number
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

  sentenceProc.reset()

  messages.value.push({ role: 'user', content: text, timestamp: Date.now() })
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
          // 无论走 OpenAI JSON 还是纯文本格式，都喂给 TTS 句子处理器
          sentenceProc.feed(streaming.value)
        }
      }
    }
  } catch (e: any) {
    console.error('Chat error:', e)
    streaming.value = ''
    messages.value.push({
      role: 'assistant',
      content: '呜呜，网络出错了，请稍后再试~',
      timestamp: Date.now(),
    })
    scrollToBottom()
    saveHistory()
  } finally {
    if (streaming.value) {
      messages.value.push({ role: 'assistant', content: streaming.value, timestamp: Date.now() })
      // 流结束，提交尾部未完成文本给 TTS
      sentenceProc.flush()
    }
    streaming.value = ''
    sending.value = false
    scrollToBottom()
    statusText.value = chatVisible.value ? '聊天中...' : '戳我聊天~'
    saveHistory()
    // 恢复输入框焦点，确保键盘可用
    nextTick(() => inputRef.value?.focus())
  }
}

// ========== 设置窗口 / 快捷键 ==========
const isSettingsWindow = computed(() => window.location.hash === '#settings')
const currentShortcut = ref('Ctrl+Alt+L')
const capturing = ref(false)
const capturedKey = ref('')

// 声明 keydown handler 引用，方便注销
let keydownHandler: ((e: KeyboardEvent) => void) | null = null

/** 修饰键优先级顺序 */
const MODIFIER_ORDER = ['Ctrl', 'Alt', 'Shift', 'Meta']

function startCapture() {
  capturing.value = true
  capturedKey.value = ''

  keydownHandler = (e: KeyboardEvent) => {
    e.preventDefault()
    e.stopPropagation()

    // Escape 取消捕获
    if (e.code === 'Escape') {
      cancelCapture()
      return
    }

    // 单独按修饰键不触发
    if (['Control', 'Alt', 'Shift', 'Meta'].includes(e.key)) return

    // 构建修饰键部分
    const mods: string[] = []
    if (e.ctrlKey) mods.push('Ctrl')
    if (e.altKey) mods.push('Alt')
    if (e.shiftKey) mods.push('Shift')
    if (e.metaKey) mods.push('Meta')

    // 按优先级排序修饰键
    mods.sort((a, b) => MODIFIER_ORDER.indexOf(a) - MODIFIER_ORDER.indexOf(b))

    // 主键：取 e.code 并去掉前缀（KeyA → A, Digit1 → 1, Space → Space 等）
    let mainKey = e.code
    if (mainKey.startsWith('Key')) mainKey = mainKey.slice(3)
    else if (mainKey.startsWith('Digit')) mainKey = mainKey.slice(5)
    else if (mainKey === 'Space') mainKey = 'Space'

    // 组合键格式：Ctrl+Alt+L
    const combo = mods.length > 0 ? mods.join('+') + '+' + mainKey : mainKey

    capturedKey.value = combo
    capturing.value = false

    // 移除监听器
    if (keydownHandler) {
      window.removeEventListener('keydown', keydownHandler, true)
      keydownHandler = null
    }
  }

  window.addEventListener('keydown', keydownHandler, true)
}

function cancelCapture() {
  capturing.value = false
  capturedKey.value = ''
  if (keydownHandler) {
    window.removeEventListener('keydown', keydownHandler, true)
    keydownHandler = null
  }
}

function saveShortcut() {
  if (!capturedKey.value) return
  window.electronAPI?.setShortcut(capturedKey.value)
  currentShortcut.value = capturedKey.value
  capturedKey.value = ''
}

function closeSettings() {
  window.electronAPI?.hideSettingsWindow()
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
/* ========== 设置窗口（hash=#settings） ========== */
.settings-window {
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  background: linear-gradient(135deg, #1a1a2e 0%, #16213e 100%);
  color: #e0e0e0;
  font-family: 'Segoe UI', system-ui, sans-serif;
  user-select: auto;
  -webkit-user-select: auto;
  pointer-events: auto;
}

.settings-window * {
  user-select: auto;
  -webkit-user-select: auto;
  pointer-events: auto;
}

.settings-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 18px;
  background: rgba(0, 0, 0, 0.25);
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  font-size: 15px;
  font-weight: 600;
}

.settings-close {
  background: none;
  border: none;
  font-size: 18px;
  color: rgba(255, 255, 255, 0.5);
  cursor: pointer;
  padding: 4px 8px;
  border-radius: 6px;
  transition: all 0.2s;
}
.settings-close:hover {
  background: rgba(255, 255, 255, 0.1);
  color: #fff;
}

.settings-body {
  flex: 1;
  padding: 24px 20px;
  overflow-y: auto;
}

.settings-section {
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.06);
  border-radius: 12px;
  padding: 20px;
}

.section-title {
  font-size: 16px;
  font-weight: 600;
  margin-bottom: 4px;
}

.section-desc {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.4);
  margin-bottom: 18px;
}

/* 当前快捷键 */
.shortcut-current {
  font-size: 14px;
  margin-bottom: 16px;
  display: flex;
  align-items: center;
  gap: 10px;
}

/* key-badge 等宽字体 + 蓝色半透明底 */
.key-badge {
  display: inline-block;
  font-family: 'Consolas', 'Courier New', monospace;
  font-size: 13px;
  font-weight: 600;
  background: rgba(59, 130, 246, 0.2);
  color: #93c5fd;
  border: 1px solid rgba(59, 130, 246, 0.3);
  border-radius: 6px;
  padding: 4px 10px;
  letter-spacing: 0.5px;
}

.key-badge.new-key {
  background: rgba(34, 197, 94, 0.2);
  color: #86efac;
  border-color: rgba(34, 197, 94, 0.3);
}

/* 按钮 */
.shortcut-set-btn,
.shortcut-save-btn,
.shortcut-retry-btn {
  padding: 8px 20px;
  border: none;
  border-radius: 8px;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.2s;
}

.shortcut-set-btn {
  background: #6366f1;
  color: #fff;
}
.shortcut-set-btn:hover {
  background: #818cf8;
}

.shortcut-save-btn {
  background: #22c55e;
  color: #fff;
}
.shortcut-save-btn:hover {
  background: #4ade80;
}

.shortcut-retry-btn {
  background: rgba(255, 255, 255, 0.08);
  color: rgba(255, 255, 255, 0.6);
}
.shortcut-retry-btn:hover {
  background: rgba(255, 255, 255, 0.14);
  color: #fff;
}

.shortcut-cancel-btn {
  padding: 6px 16px;
  border: 1px solid rgba(255, 255, 255, 0.2);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.05);
  color: rgba(255, 255, 255, 0.6);
  font-size: 13px;
  cursor: pointer;
  transition: all 0.2s;
}
.shortcut-cancel-btn:hover {
  background: rgba(239, 68, 68, 0.15);
  color: #f87171;
}

/* 捕获中闪烁动画 */
.capturing-wrapper {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-top: 4px;
}

.capturing-text {
  font-size: 14px;
  color: #fbbf24;
  animation: blink-capture 1s ease-in-out infinite;
}

@keyframes blink-capture {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.3; }
}

/* 捕获结果 */
.captured-result {
  margin-top: 4px;
}

.captured-key-display {
  font-size: 14px;
  margin-bottom: 14px;
  display: flex;
  align-items: center;
  gap: 10px;
}

.captured-actions {
  display: flex;
  gap: 10px;
}

/* ========== 桌宠 ========== */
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

.clear-btn:hover {
  background: rgba(239, 68, 68, 0.2);
  color: #f87171;
}

.search-btn.active {
  background: rgba(168, 85, 247, 0.25);
  color: #c084fc;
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

/* ========== 搜索栏 ========== */
.search-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(168, 85, 247, 0.08);
}

.search-input {
  flex: 1;
  padding: 6px 10px;
  border: 1px solid rgba(255, 255, 255, 0.15);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.08);
  color: #fff;
  font-size: 13px;
  outline: none;
  transition: border-color 0.2s;
  user-select: text;
  -webkit-user-select: text;
  pointer-events: auto;
}
.search-input:focus {
  border-color: #a855f7;
}
.search-input::placeholder {
  color: rgba(255, 255, 255, 0.35);
}

.search-result-count {
  font-size: 11px;
  color: rgba(255, 255, 255, 0.5);
  white-space: nowrap;
  flex-shrink: 0;
}

.search-close-btn {
  background: none;
  border: none;
  color: rgba(255, 255, 255, 0.4);
  font-size: 14px;
  cursor: pointer;
  padding: 4px 6px;
  border-radius: 4px;
  transition: all 0.2s;
  flex-shrink: 0;
}
.search-close-btn:hover {
  background: rgba(255, 255, 255, 0.1);
  color: #fff;
}

.search-empty {
  text-align: center;
  padding: 30px 12px;
  color: rgba(255, 255, 255, 0.4);
  font-size: 13px;
}

:global(.search-highlight) {
  background: rgba(251, 191, 36, 0.45);
  color: #fff;
  border-radius: 2px;
  padding: 1px 2px;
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

.msg-time {
  font-size: 10px;
  margin-top: 4px;
  opacity: 0.55;
  text-align: right;
}
.chat-bubble.assistant .msg-time {
  text-align: left;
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
  user-select: text;
  -webkit-user-select: text;
  pointer-events: auto;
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
