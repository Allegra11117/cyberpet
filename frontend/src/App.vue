<template>
  <!-- ========== 登录面板（未登录时全屏覆盖） ========== -->
  <LoginPanel v-if="!loggedIn" @logged-in="onLoggedIn" />

  <!-- ========== 设置窗口（hash=#settings） ========== -->
  <div v-if="isSettingsWindow" class="settings-window">
    <div class="settings-header">
      <span>🐱 CyberPet 设置</span>
      <button class="settings-close" @click="closeSettings">✕</button>
    </div>
    <div class="settings-body">
      <!-- 个人信息（已登录时显示） -->
      <div v-if="isLoggedIn()" class="settings-section profile-section">
        <div class="section-title">个人信息</div>
        <p class="section-desc">设置你的头像与昵称，让白厄更懂你</p>

        <div class="profile-row">
          <div class="profile-avatar-wrap">
            <img v-if="resolveAvatar(profile.avatarUrl)" :src="resolveAvatar(profile.avatarUrl)" class="profile-avatar" alt="头像" />
            <div v-else class="profile-avatar profile-initial">{{ initialOf(profile.nickname || profile.username) }}</div>
            <button
              class="avatar-edit-btn"
              title="更换头像"
              :disabled="profileUploading"
              @mousedown.stop @click.prevent.stop="triggerAvatarUpload"
            >{{ profileUploading ? '…' : '📷' }}</button>
            <input
              ref="avatarInput"
              type="file"
              accept="image/png,image/jpeg,image/gif,image/webp"
              style="display: none"
              @change="onAvatarChange"
            />
          </div>

          <div class="profile-fields">
            <label class="field-label">昵称</label>
            <input
              v-model="nicknameDraft"
              class="text-input"
              maxlength="64"
              placeholder="给自己起个昵称吧"
              @mousedown.stop
            />
            <button
              class="save-profile-btn"
              :disabled="profileSaving"
              @mousedown.stop @click.prevent.stop="saveProfile"
            >{{ profileSaving ? '保存中…' : '保存' }}</button>
          </div>
        </div>

        <p v-if="profileError" class="form-error">{{ profileError }}</p>
        <p v-if="profileMsg" class="form-ok">{{ profileMsg }}</p>
      </div>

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
  <div v-else-if="loggedIn" class="cyberpet-app"
    @mousemove="onMouseMove"
    @mouseup="onDragEnd"
  >
    <!-- Live2D 桌宠 -->
    <div
      class="pet-wrapper"
      :style="petStyle"
      @mousedown.stop="onPetMouseDown"
      @click.stop="toggleChat"
    >
      <Live2DCanvas
        ref="petRef"
        :width="600"
        :height="800"
        :scale="0.1"
        model-name="白厄"
        model-file="baie/白厄live2d.1.3.model3.json"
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
          <div class="header-left">
            <button
              class="user-chip"
              :title="`${(profile.nickname || profile.username || '我')} · 点击设置头像与昵称`"
              @mousedown.stop @click.prevent.stop="openProfileSettings"
            >
              <img v-if="resolveAvatar(profile.avatarUrl) && userAvatarOk" :src="resolveAvatar(profile.avatarUrl)" class="user-chip-avatar" alt="头像" @error="userAvatarOk = false" />
              <span v-else class="user-chip-avatar user-chip-initial">{{ initialOf(profile.nickname || profile.username) }}</span>
            </button>
            <span class="chat-pet-name">🗡️ 白厄</span>
          </div>
          <div class="chat-header-actions">
            <button
              class="header-btn eye-btn"
              :class="{ busy: screenDescribing }"
              :disabled="screenDescribing"
              :title="screenDescribing ? '白厄正在瞄屏幕…' : '让白厄看一眼屏幕'"
              @mousedown.stop @click.prevent.stop="describeScreen"
            >
              {{ screenDescribing ? '⏳' : '👁' }}
            </button>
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
            <button
              class="header-btn alarm-btn"
              :class="{ active: alarmVisible }"
              title="闹钟"
              @mousedown.stop @click.prevent.stop="toggleAlarmPanel"
            >
              ⏰
            </button>
            <button
              class="header-btn logout-btn"
              title="退出账号"
              @mousedown.stop @click.prevent.stop="handleLogout"
            >
              🚪
            </button>
            <button class="chat-close" @mousedown.stop @click.prevent.stop="closeChat">✕</button>
          </div>
        </div>

        <!-- 闹钟视图 -->
        <AlarmPanel v-if="alarmVisible" />

        <!-- 聊天视图 -->
        <template v-else>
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
            <div v-if="msg.role === 'user'" class="bubble-avatar user-avatar">
              <img v-if="resolveAvatar(profile.avatarUrl) && userAvatarOk" :src="resolveAvatar(profile.avatarUrl)" alt="我" @error="userAvatarOk = false" />
              <span v-else>{{ initialOf(profile.nickname || profile.username) }}</span>
            </div>
            <div v-else class="bubble-avatar pet-avatar">🗡️</div>
            <div class="bubble-content">
              <span v-html="highlightText(msg.content)"></span>
              <div class="msg-time">{{ formatTime(msg.timestamp) }}</div>
            </div>
          </div>
          <div v-if="streaming" class="chat-bubble assistant streaming">
            <div class="bubble-avatar pet-avatar">🗡️</div>
            <div class="bubble-content">{{ streaming }}<span class="cursor">▌</span></div>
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
          <button
            class="file-btn"
            :disabled="fileAnalyzing || sending"
            :title="fileAnalyzing ? '白厄正在看文件…' : '上传文件让白厄看看'"
            @mousedown.stop @click.prevent.stop="triggerFileUpload"
          >
            {{ fileAnalyzing ? '⏳' : '📎' }}
          </button>
          <input
            ref="fileInput"
            type="file"
            style="display: none"
            accept=".txt,.md,.markdown,.json,.csv,.log,.xml,.yaml,.yml,.html,.htm,.css,.js,.ts,.jsx,.tsx,.java,.py,.c,.h,.cpp,.go,.rs,.sql,.sh,.bat,.ini,.properties,.vue,.toml,.png,.jpg,.jpeg,.gif,.webp,.bmp"
            @change="onFileChange"
          />
          <input
            ref="inputRef"
            v-model="inputText"
            class="chat-input"
            placeholder="和白厄说句话..."
            maxlength="100"
            :disabled="sending"
            @keydown.enter="handleInputEnter"
          />
          <button
            class="chat-send"
            :disabled="sending || !inputText.trim()"
            @click="sendMessage"
          >
            发送
          </button>
        </div>
        </template>
      </div>
    </Transition>
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, computed, nextTick, onMounted, onBeforeUnmount, watch } from 'vue'
import Live2DCanvas from './components/Live2DCanvas.vue'
import LoginPanel from './components/LoginPanel.vue'
import AlarmPanel from './components/AlarmPanel.vue'
import { TtsQueue, SentenceProcessor } from './tts/TtsQueue'
import { isLoggedIn, logout, getProfile, updateProfile, uploadAvatar, getUserInfo, setUserInfo, resolveAvatarUrl, describeScreen as describeScreenApi, analyzeFile as analyzeFileApi } from './services/auth'
import { apiFetch } from './services/api'
import { startAlarmChecker, stopAlarmChecker, formatTimeNatural, type Alarm } from './services/alarms'

// ========== TTS 桌宠说话（云端 CosyVoice + Web Audio 缓冲队列） ==========
const isMuted = ref(false)

const ttsQueue = new TtsQueue()
const sentenceProc = new SentenceProcessor(ttsQueue, () => isMuted.value)

// 静音按钮：立即停掉所有声音
watch(isMuted, (muted) => {
  if (muted) ttsQueue.cancel()
})

// ========== 登录态 ==========
const loggedIn = ref(isLoggedIn())

function onLoggedIn() {
  loggedIn.value = true
  // 登录成功后自动加载聊天历史 + 用户资料
  nextTick(() => loadHistory())
  loadProfile()
}

// ========== 用户资料（头像 / 昵称） ==========
const profile = reactive({ userId: 0, username: '', nickname: '', avatarUrl: '' })
const nicknameDraft = ref('')
const profileSaving = ref(false)
const profileUploading = ref(false)
const profileError = ref('')
const profileMsg = ref('')
const avatarInput = ref<HTMLInputElement | null>(null)
// 头像图片加载失败时降级为字母首字头像
const userAvatarOk = ref(true)

/** 解析头像为完整 URL（相对路径拼接后端地址） */
function resolveAvatar(url?: string | null): string {
  return resolveAvatarUrl(url)
}

/** 取昵称 / 用户名首字符作为兜底头像 */
function initialOf(name: string): string {
  const n = (name || '?').trim()
  return n ? n.charAt(0).toUpperCase() : '?'
}

/** 加载当前用户资料，并同步到 localStorage 缓存 */
async function loadProfile() {
  if (!isLoggedIn()) return
  try {
    const p = await getProfile()
    profile.userId = p.userId
    profile.username = p.username
    profile.nickname = p.nickname
    profile.avatarUrl = p.avatarUrl || ''
    nicknameDraft.value = p.nickname || ''
    const info = getUserInfo()
    if (info) {
      setUserInfo({ ...info, nickname: p.nickname, avatarUrl: p.avatarUrl || null })
    }
  } catch (e) {
    console.error('加载用户资料失败:', e)
  }
}

/** 点击头像打开设置窗口（编辑资料） */
function openProfileSettings() {
  window.electronAPI?.openSettingsWindow?.()
}

/** 触发文件选择 */
function triggerAvatarUpload() {
  avatarInput.value?.click()
}

/** 上传选中的头像文件 */
async function onAvatarChange(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  try {
    profileUploading.value = true
    profileError.value = ''
    profileMsg.value = ''
    const url = await uploadAvatar(file)
    profile.avatarUrl = url
    userAvatarOk.value = true  // 新头像重新尝试加载
    nicknameDraft.value = profile.nickname
    const info = getUserInfo()
    if (info) setUserInfo({ ...info, avatarUrl: url })
    profileMsg.value = '头像已更新'
    // 同步到桌宠窗口
    window.electronAPI?.profileUpdate?.({ nickname: profile.nickname, avatarUrl: url })
  } catch (err: any) {
    profileError.value = err?.message || '头像上传失败'
  } finally {
    profileUploading.value = false
    if (input) input.value = ''
  }
}

/** 保存昵称 */
async function saveProfile() {
  try {
    profileSaving.value = true
    profileError.value = ''
    profileMsg.value = ''
    const p = await updateProfile({ nickname: nicknameDraft.value.trim() })
    profile.nickname = p.nickname
    nicknameDraft.value = p.nickname
    const info = getUserInfo()
    if (info) setUserInfo({ ...info, nickname: p.nickname })
    profileMsg.value = '资料已保存'
    window.electronAPI?.profileUpdate?.({ nickname: p.nickname, avatarUrl: profile.avatarUrl })
  } catch (err: any) {
    profileError.value = err?.message || '保存失败'
  } finally {
    profileSaving.value = false
  }
}

// ========== 退出账号 ==========
function handleLogout() {
  // 停止可能正在进行的录音（仅释放资源，不触发 ASR）并复位发送状态
  if (listening.value) stopRecording(true)
  sending.value = false
  logout()                    // 清除本地 token 与用户信息
  ttsQueue.cancel()           // 停掉正在播放的语音
  messages.value = []
  streaming.value = ''
  searchKeyword.value = ''
  if (chatVisible.value) closeChat()
  loggedIn.value = false      // 显示登录面板
  statusText.value = '点击和我聊天吧~'
  // 重要：此处不能用同步 confirm()。原生对话框关闭后不会把键盘焦点交还给
  // Electron 无边框/透明/skipTaskbar 窗口的 webContents，window.focus() 也无法
  // 可靠恢复，会导致随后登录面板的输入框无法输入。退出为无损操作（重新登录会
  // 自动恢复历史），因此直接退出即可。
  window.focus()
}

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

async function stopRecording(force = false) {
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

  // force=true：仅释放麦克风资源、丢弃已录音频，不触发 ASR 识别与发送（用于退出账号）
  if (force) {
    audioChunks = []
    nextTick(() => inputRef.value?.focus())
    return
  }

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
    const resp = await apiFetch('/api/asr', {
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
  // 点击穿透初始化：未登录时登录面板需要完整交互，不穿透；
  // 已登录则保持穿透（首次悬停宠物时由 mousemove 切回）
  setMouseIgnored(loggedIn.value)
  // 鼠标直接移出窗口（不经过透明区域）时恢复穿透，避免残留遮挡
  document.addEventListener('mouseleave', onDocMouseLeave)

  // 点击窗口非输入区域时获取键盘焦点（Electron 无边框窗口必须有此处理）
  // 点击输入框/文本域时跳过 window.focus()，避免与输入框获焦冲突导致无法输入
  document.addEventListener('mousedown', (e: Event) => {
    const t = e.target as HTMLElement | null
    if (t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.isContentEditable)) return
    window.focus()
  }, { passive: true })

  // 录制状态下按回车：停止录音并发送（无论焦点是否在输入框）
  window.addEventListener('keydown', (e: KeyboardEvent) => {
    if (e.key === 'Enter' && listening.value) {
      e.preventDefault()
      stopRecording()
    }
  }, true)
  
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

  // 启动闹钟检查器（桌宠运行期间每 5 秒检查一次）
  startAlarmChecker(triggerAlarm)

  // 已登录则加载用户资料（头像 / 昵称）
  loadProfile()

  // 接收其他窗口（如设置窗口）的资料变更，实时同步
  if (window.electronAPI?.onProfileUpdate) {
    window.electronAPI.onProfileUpdate((data: { nickname: string; avatarUrl: string }) => {
      if (data.nickname) {
        profile.nickname = data.nickname
        nicknameDraft.value = data.nickname
      }
      if (data.avatarUrl !== undefined) {
        profile.avatarUrl = data.avatarUrl
        // 新头像地址：重置加载状态让 <img> 重新尝试
        if (data.avatarUrl) userAvatarOk.value = true
      }
    })
  }
})

/** 鼠标移出整个窗口文档时恢复穿透（仅登录后的桌宠视图需要） */
function onDocMouseLeave() {
  if (loggedIn.value) setMouseIgnored(true)
}

// 登录态切换时同步穿透模式：登录页不穿透，桌宠视图穿透
watch(loggedIn, (v) => setMouseIgnored(v))

onBeforeUnmount(() => {
  document.removeEventListener('mouseleave', onDocMouseLeave)
  stopAlarmChecker()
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
async function loadHistory() {
  try {
    const resp = await apiFetch('/api/chat-history')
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
    await apiFetch('/api/chat-history', {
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
    await apiFetch('/api/chat-history', { method: 'DELETE' })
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

  const pw = 600, ph = 800   // pet 画布 600x800
  const cw = 380, ch = 480   // 聊天面板
  const gap = 20              // 宠和聊天面板之间的间距
  const winH = Math.max(ch, ph)

  if (open) {
    petPos.x = cw + gap
    // 在窗口内垂直居中（不能再用 (ch-ph)/2：宠物比面板高时会是负值，顶部被裁掉）
    petPos.y = (winH - ph) / 2
    chatPos.x = 0
    chatPos.y = (winH - ch) / 2
    window.electronAPI?.resizePetWindow(cw + pw + gap, winH)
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

// ========== 透明窗口点击穿透 ==========
// 窗口默认忽略鼠标（透明区域点击穿透到下层软件，见 main.cjs setIgnoreMouseEvents）。
// 悬停在宠物/聊天面板上时才切回接收事件；离开窗口或进入透明区域时恢复穿透。
// 注意初始值与 main.cjs 的启动状态（忽略）保持一致。
let mouseIgnored = true
function setMouseIgnored(ignore: boolean) {
  if (mouseIgnored === ignore) return
  mouseIgnored = ignore
  window.electronAPI?.setIgnoreMouse(ignore)
}

/** mousemove 中调用：根据悬停目标动态切换穿透（拖拽/秋千期间不切换，避免中断手势） */
function updatePassThrough(e: MouseEvent) {
  if (dragging.value || swingDragging || swingPending) return
  const t = e.target as HTMLElement | null
  const overInteractive = !!t?.closest?.('.pet-wrapper, .chat-panel')
  setMouseIgnored(!overInteractive)
}

// ========== 秋千（长按拖拽荡）==========
let swingTimer: number | undefined
let swingPending = false       // 长按等待中
let swingDragging = false      // 已进入秋千拖拽
let swingStartClientX = 0
let swingLastAngle = 0
let swingLastT = 0
let swingCurVel = 0
let suppressClickFlag = false  // 秋千/拖拽后抑制一次 click，避免误开聊天
const SWING_LONGPRESS_MS = 400
const SWING_MOVE_THRESHOLD = 5

// 长按桌宠：400ms 内不松开且未移动 → 进入秋千拖拽；移动超阈值 → 转普通拖拽移动窗口
function onPetMouseDown(e: MouseEvent) {
  swingStartClientX = e.clientX
  swingLastAngle = 0
  swingLastT = 0
  swingCurVel = 0
  swingPending = true
  swingDragging = false
  // 预记录窗口与鼠标屏幕坐标，供「长按失败转普通拖拽移动」使用
  const [wx, wy] = window.electronAPI?.getWindowPosition() || [0, 0]
  dragStart.winX = wx
  dragStart.winY = wy
  dragStart.mouseX = e.screenX
  dragStart.mouseY = e.screenY
  swingTimer = window.setTimeout(() => {
    if (!swingPending) return
    swingPending = false
    swingDragging = true
    petRef.value?.live2d?.setSwingAngle(0)
  }, SWING_LONGPRESS_MS)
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
  // 透明区域点击穿透：按悬停目标切换是否接收鼠标事件
  updatePassThrough(e)

  // 鼠标追踪（视线跟随）- 用当前窗口内的坐标
  if (petLoaded.value) {
    petRef.value?.live2d?.lookAt(e.clientX, e.clientY)
  }

  // 秋千拖拽中：用鼠标水平位移控制摆角，顶端固定
  if (swingDragging) {
    const dx = e.clientX - swingStartClientX
    const ang = Math.max(-0.5, Math.min(0.5, -dx * 0.01))
    const now = performance.now()
    if (swingLastT > 0) {
      const dts = (now - swingLastT) / 1000
      if (dts > 0) swingCurVel = (ang - swingLastAngle) / dts
    }
    swingLastAngle = ang
    swingLastT = now
    petRef.value?.live2d?.setSwingAngle(ang)
    return
  }

  // 长按等待中：若移动超过阈值，则取消长按、转为普通拖拽移动窗口
  if (swingPending) {
    const moved = Math.hypot(e.screenX - dragStart.mouseX, e.screenY - dragStart.mouseY)
    if (moved > SWING_MOVE_THRESHOLD) {
      if (swingTimer) clearTimeout(swingTimer)
      swingPending = false
      dragging.value = 'pet'
    } else {
      return
    }
  }

  // 普通拖拽：用 screenX/screenY 屏幕绝对坐标计算，不会抖动
  if (!dragging.value) return
  const newX = dragStart.winX + (e.screenX - dragStart.mouseX)
  const newY = dragStart.winY + (e.screenY - dragStart.mouseY)
  window.electronAPI?.setWindowPosition(newX, newY)
}

function onDragEnd() {
  if (swingDragging) {
    swingDragging = false
    petRef.value?.live2d?.releaseSwing(Math.max(-8, Math.min(8, swingCurVel)))
    suppressClickFlag = true
  }
  if (swingPending) {
    if (swingTimer) clearTimeout(swingTimer)
    swingPending = false
  }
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
// "瞄一眼屏幕"功能：截图上传后端 → 视觉模型描述 → 作为助手消息插入对话
const screenDescribing = ref(false)

function toggleChat() {
  // 秋千/拖拽后抑制一次 click，避免误开聊天
  if (suppressClickFlag) {
    suppressClickFlag = false
    return
  }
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

// 输入框回车：录制状态下转为「停止录音并发送」，否则正常发送
function handleInputEnter() {
  if (listening.value) {
    stopRecording()
    return
  }
  sendMessage()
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
  statusText.value = '白厄正在输入...'

  try {
    const resp = await apiFetch('/api/text-chat', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ message: text }),
    })

    if (!resp.ok) throw new Error(`HTTP ${resp.status}`)

    const data = await resp.json()
    const reply = (data.reply || '').trim()
    if (reply) {
      // 解析 AI 回复末尾的 [表情:xxx] 标记（来自后端 system prompt 要求）
      // 例："天凉了，多加件衣裳。 [表情:星星眼]"
      const exprMatch = reply.match(/\[表情[:：]([^\]\s]+)\]/)
      const exprFromTag = exprMatch ? exprMatch[1].trim() : ''
      // 移除所有半角方括号标记（含乱码变体如 [è¡¨æƒ…:sad]）和拉丁扩展乱码字符，
      // 得到纯对白（用户看到的对话不含标记）
      const cleanReply = reply
        .replace(/\s*\[表情[:：][^\]]+\]\s*$/g, '')
        .replace(/\[[^\]\n]{0,30}\]/g, '')
        .replace(/[\u0080-\u024F]/g, '')
        .trim()
      messages.value.push({ role: 'assistant', content: cleanReply, timestamp: Date.now() })
      // 表情：优先使用 AI 输出的表情标记，但必须在合法列表内
      // （AI 偶发输出 sad 等列表外名字甚至乱码标记，校验失败回退到关键词匹配）
      const VALID_EXPR = ['眨眼', '卖萌', '星星眼', '手机', '拿手机', '按手机', '狗狗耳朵', '萨摩耳朵', '金瞳', '魅惑', '黑化', 'default']
      const expr = VALID_EXPR.includes(exprFromTag) ? exprFromTag : pickExpression(text, reply)
      // 动作：仍用关键词匹配（AI 没在 prompt 里要求输出动作标记）
      const act = pickAction(text, reply)
      console.log('[petExpr] user:', text.slice(0, 20), '| reply:', cleanReply.slice(0, 20), '→', expr, act)
      if (petLoaded.value) {
        petRef.value?.live2d?.setExpression(expr)
        if (act !== 'none') petRef.value?.live2d?.triggerAction(act)
        // 5 秒后表情自然过渡回默认（动作会在 1.5 秒后自动停止）。
        // 必须先清掉上一轮的定时器：连续对话时，旧的 timeout 会在新表情
        // 刚播出 1~2 秒时就触发 default，表现为「表情没生效 / 闪一下就消失」。
        if (exprResetTimer) clearTimeout(exprResetTimer)
        exprResetTimer = setTimeout(() => {
          exprResetTimer = null
          petRef.value?.live2d?.setExpression('default')
        }, 5000)
      }
      // 喂给 TTS 句子处理器（用纯对白，不含表情标记）
      sentenceProc.feed(cleanReply)
      sentenceProc.flush()
      scrollToBottom()
    }
  } catch (e: any) {
    console.error('Chat error:', e)
    messages.value.push({
      role: 'assistant',
      content: '呜呜，网络出错了，请稍后再试~',
      timestamp: Date.now(),
    })
    scrollToBottom()
  } finally {
    streaming.value = ''
    sending.value = false
    scrollToBottom()
    statusText.value = chatVisible.value ? '聊天中...' : '戳我聊天~'
    saveHistory()
    // 恢复输入框焦点，确保键盘可用
    nextTick(() => inputRef.value?.focus())
  }
}

/**
 * "让白厄看一眼屏幕"功能：
 *  1. 通过 Electron 主进程 desktopCapturer 截取主屏
 *  2. 把 base64 转 Blob 上传后端 /api/screen-describe
 *  3. 把描述作为助手消息插入对话，并喂给 TTS
 */
async function describeScreen() {
  if (screenDescribing.value || sending.value) return
  // 0. 环境检查：必须有 electronAPI.captureScreen
  if (!window.electronAPI?.captureScreen) {
    messages.value.push({
      role: 'assistant',
      content: '喵~ 当前环境不支持屏幕截图，需要桌面版才能瞄一眼哦。',
      timestamp: Date.now(),
    })
    scrollToBottom()
    return
  }

  screenDescribing.value = true
  statusText.value = '白厄正在瞄屏幕...'
  // 让按钮立刻显示 busy 态，给用户反馈
  await nextTick()

  try {
    // 1. 截图：返回 { ok, base64, width, height }
    const shot = await window.electronAPI.captureScreen()
    if (!shot?.ok || !shot?.base64) {
      throw new Error(shot?.error || '截不到屏')
    }

    // 2. base64 → Blob
    const byteString = atob(shot.base64)
    const ab = new ArrayBuffer(byteString.length)
    const u8 = new Uint8Array(ab)
    for (let i = 0; i < byteString.length; i++) u8[i] = byteString.charCodeAt(i)
    const blob = new Blob([u8], { type: 'image/png' })

    // 3. 上传后端拿描述
    const description = await describeScreenApi(blob)

    // 4. 把描述作为对话消息插入：先一条用户提示，再一条助手回复
    messages.value.push({
      role: 'user',
      content: '白厄你瞄一眼我现在屏幕上有啥？',
      timestamp: Date.now(),
    })
    messages.value.push({
      role: 'assistant',
      content: description,
      timestamp: Date.now(),
    })
    scrollToBottom()

    // 5. 喂给 TTS（受静音开关控制）
    if (!isMuted.value) {
      sentenceProc.feed(description)
      sentenceProc.flush()
    }
  } catch (e: any) {
    console.error('[describeScreen] 失败:', e)
    messages.value.push({
      role: 'assistant',
      content: '瞄一眼失败了…' + (e?.message ? ('（' + e.message + '）') : '') + '稍后再试~',
      timestamp: Date.now(),
    })
    scrollToBottom()
  } finally {
    screenDescribing.value = false
    statusText.value = chatVisible.value ? '聊天中...' : '戳我聊天~'
    saveHistory()
  }
}

// ==================== 上传文件分析 ====================
const fileInput = ref<HTMLInputElement>()
const fileAnalyzing = ref(false)

/** 触发文件选择 */
function triggerFileUpload() {
  if (fileAnalyzing.value || sending.value) return
  fileInput.value?.click()
}

/** 选中文件后上传给后端分析，把介绍插入对话并喂 TTS */
async function onFileChange(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input?.files?.[0]
  if (!file) return
  fileAnalyzing.value = true
  statusText.value = '白厄正在看文件...'
  await nextTick()
  try {
    const desc = await analyzeFileApi(file)
    messages.value.push({ role: 'user', content: `我上传了文件「${file.name}」，帮我看看~`, timestamp: Date.now() })
    messages.value.push({ role: 'assistant', content: desc, timestamp: Date.now() })
    scrollToBottom()
    if (!isMuted.value) {
      sentenceProc.feed(desc)
      sentenceProc.flush()
    }
  } catch (err: any) {
    console.error('[fileAnalyze] 失败:', err)
    messages.value.push({
      role: 'assistant',
      content: '看文件失败了…' + (err?.message ? ('（' + err.message + '）') : '') + '稍后再试~',
      timestamp: Date.now(),
    })
    scrollToBottom()
  } finally {
    fileAnalyzing.value = false
    statusText.value = chatVisible.value ? '聊天中...' : '戳我聊天~'
    saveHistory()
    if (input) input.value = '' // 清空以便重复选同一文件
  }
}

/**
 * 根据用户消息 + 助手回复合并识别情境，挑选一个匹配的表情。
 * 关键修复：合并判断避免助手回复不含关键词时漏触发（如用户说"我喜欢你"，
 * 但助手回复是"啊啊！！你居然..."——只检查 reply 会漏掉"喜欢"）。
 *
 * 返回中文表情名（与 .model3.json 注册的 Expressions.Name + Live2DCanvas EXPRESSIONS 表一致）：
 *   眨眼、卖萌、星星眼、魅惑、黑化、金瞳、狗狗耳朵、萨摩耳朵、手机、拿手机、按手机
 */
/** 表情恢复默认的定时器（连续对话时需先取消上一轮，避免新表情被提前清掉） */
let exprResetTimer: ReturnType<typeof setTimeout> | null = null

function pickExpression(userText: string, replyText: string): string {
  const t = ((userText || '') + ' ' + (replyText || '')).toLowerCase()
  // 关键词一律用双字以上词组，避免单字误判
  // （如单字「色」会把「金色的光芒」误判为魅惑；单字「心」会把「开心/心情」误判为卖萌）
  // 极端/特殊情绪（优先级高，先匹配）
  if (/(黑化|黑暗|生气|愤怒|恨意|杀气|destroy|evil|angry)/.test(t)) return '黑化'
  if (/(魅惑|诱惑|撩人|性感|sexy|勾引|妩媚)/.test(t)) return '魅惑'
  if (/(金瞳|金光|金色瞳孔|神圣|圣光|gold)/.test(t)) return '金瞳'
  if (/(萨摩|萨摩耶|萨摩犬)/.test(t)) return '萨摩耳朵'
  if (/(狗狗|狗子|汪星人|小狗|萌犬|狗耳)/.test(t)) return '狗狗耳朵'
  // 中性情境
  if (/(星星眼|眼冒金星|闪闪|发亮|惊喜|惊叹|厉害|太棒|amazing|wow|棒极了)/.test(t)) return '星星眼'
  if (/(卖萌|好萌|可爱|撒娇|么么|蹭蹭|喜欢|爱你|心动|爱心)/.test(t)) return '卖萌'
  if (/(眨眼|wink|biu|调皮|略略)/.test(t)) return '眨眼'
  // 手机相关（最具体，放最后）
  if (/(拿手机|拿起手机|举手机)/.test(t)) return '拿手机'
  if (/(按手机|点击屏幕|tap)/.test(t)) return '按手机'
  if (/(手机|电话|wechat|微信|消息|call|phone)/.test(t)) return '手机'
  return 'default'
}

/**
 * 根据用户消息 + 助手回复合并识别情境，挑选一个匹配的动作。
 * 返回 'none' 表示不触发动作。
 * 动作类型：nod（点头）、shake（摇头）、happy（弹性呼吸）
 */
function pickAction(userText: string, replyText: string): 'nod' | 'shake' | 'happy' | 'none' {
  const t = ((userText || '') + ' ' + (replyText || '')).toLowerCase()
  // 否定/拒绝类 → 摇头（去掉单字「不」，避免「你是不是」「不错」误判）
  if (/(不行|不能|不可以|不要|不对|错了|拒绝|没办法|no\b)/.test(t)) return 'shake'
  // 开心类 → 弹性呼吸
  if (/(开心|高兴|快乐|哈哈|嘿嘿|嘻嘻|笑容|大笑|happy|joy)/.test(t)) return 'happy'
  // 肯定/同意/问候类 → 点头
  if (/(好的|对的|是的|嗯嗯|可以|没问题|okay|ok\b|你好|嗨|早安|晚安|谢谢)/.test(t)) return 'nod'
  return 'none'
}

// ========== 闹钟 ==========
const alarmVisible = ref(false)

function toggleAlarmPanel() {
  alarmVisible.value = !alarmVisible.value
  if (alarmVisible.value) searchVisible.value = false
}

// 打开搜索时关闭闹钟面板（互斥）
watch(searchVisible, (v) => { if (v) alarmVisible.value = false })

/** 闹钟到点：打开聊天面板 + 桌宠语音播报 + 蜂鸣 + 系统通知 */
function triggerAlarm(alarm: Alarm) {
  // 打开聊天面板让用户看到桌宠
  if (!chatVisible.value) {
    chatVisible.value = true
    resizeWindowForChat(true)
  }
  alarmVisible.value = false
  statusText.value = `⏰ ${alarm.label}`
  // 用自然中文时间朗读，避免 TTS 把 "HH:MM" 冒号/数字读错
  const timeText = formatTimeNatural(alarm.time)
  const spoken = `叮咚！现在是${timeText}，${alarm.label}啦！`
  // 诊断日志：确认送入 TTS 的文本（DevTools 控制台可见）
  console.log('[Alarm] 朗读文本:', spoken, '| 原始时间:', alarm.time)
  // 桌宠语音播报（受静音开关控制）
  ttsQueue.enqueue(spoken)
  // 蜂鸣提醒（不受静音影响）
  playBeep()
  // 系统通知
  showNotification(`⏰ ${alarm.label}`, `现在是 ${timeText}，${alarm.label}啦！`)
}

/** 播放三声蜂鸣（独立 AudioContext，不依赖 TTS） */
function playBeep() {
  try {
    const ctx = new AudioContext()
    const beep = (freq: number, start: number, dur: number) => {
      const osc = ctx.createOscillator()
      const gain = ctx.createGain()
      osc.type = 'sine'
      osc.frequency.value = freq
      const t0 = ctx.currentTime + start
      gain.gain.setValueAtTime(0.0001, t0)
      gain.gain.exponentialRampToValueAtTime(0.3, t0 + 0.02)
      gain.gain.exponentialRampToValueAtTime(0.0001, t0 + dur)
      osc.connect(gain).connect(ctx.destination)
      osc.start(t0)
      osc.stop(t0 + dur + 0.02)
    }
    beep(880, 0, 0.2)
    beep(880, 0.3, 0.2)
    beep(1175, 0.6, 0.3)
    setTimeout(() => ctx.close(), 1500)
  } catch (e) {
    console.error('[Alarm] 蜂鸣失败:', e)
  }
}

/** 弹出系统通知（Electron 自动授权） */
function showNotification(title: string, body: string) {
  try {
    if (!('Notification' in window)) return
    const fire = () => new Notification(title, { body })
    if (Notification.permission === 'granted') {
      fire()
    } else if (Notification.permission !== 'denied') {
      Notification.requestPermission().then((p) => {
        if (p === 'granted') fire()
      })
    }
  } catch {
    /* ignore */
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

/* ========== 个人信息（头像 / 昵称） ========== */
.profile-section {
  border-color: rgba(168, 85, 247, 0.25);
  background: rgba(168, 85, 247, 0.06);
}
.profile-row {
  display: flex;
  gap: 20px;
  align-items: center;
}
.profile-avatar-wrap {
  position: relative;
  width: 72px;
  height: 72px;
  flex-shrink: 0;
}
.profile-avatar {
  width: 72px;
  height: 72px;
  border-radius: 50%;
  border: 2px solid rgba(255, 255, 255, 0.2);
  background: rgba(168, 85, 247, 0.25);
  object-fit: cover;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 28px;
  font-weight: 600;
  color: #fff;
  overflow: hidden;
}
.profile-initial {
  background: linear-gradient(135deg, #7c3aed, #a855f7);
}
.avatar-edit-btn {
  position: absolute;
  right: -4px;
  bottom: -4px;
  width: 26px;
  height: 26px;
  border-radius: 50%;
  border: 2px solid rgba(30, 30, 50, 0.95);
  background: #a855f7;
  color: #fff;
  font-size: 12px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background 0.2s;
}
.avatar-edit-btn:hover:not(:disabled) {
  background: #c084fc;
}
.avatar-edit-btn:disabled {
  opacity: 0.6;
  cursor: default;
}
.profile-fields {
  flex: 1;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.field-label {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.6);
}
.text-input {
  background: rgba(0, 0, 0, 0.25);
  border: 1px solid rgba(255, 255, 255, 0.12);
  border-radius: 8px;
  padding: 10px 12px;
  color: #fff;
  font-size: 14px;
  outline: none;
  transition: border-color 0.2s;
}
.text-input:focus {
  border-color: #a855f7;
}
.save-profile-btn {
  align-self: flex-start;
  background: linear-gradient(135deg, #7c3aed, #a855f7);
  color: #fff;
  border: none;
  border-radius: 8px;
  padding: 9px 22px;
  font-size: 14px;
  cursor: pointer;
  transition: opacity 0.2s, transform 0.15s;
}
.save-profile-btn:hover:not(:disabled) {
  transform: translateY(-1px);
}
.save-profile-btn:disabled {
  opacity: 0.6;
  cursor: default;
}
.form-error {
  color: #f87171;
  font-size: 12px;
  margin-top: 12px;
}
.form-ok {
  color: #4ade80;
  font-size: 12px;
  margin-top: 12px;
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
  width: 600px;
  height: 800px;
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

.header-btn.eye-btn {
  background: rgba(99, 102, 241, 0.18);
  color: #c7d2fe;
}
.header-btn.eye-btn:hover:not(:disabled) {
  background: rgba(99, 102, 241, 0.35);
  color: #fff;
}
.header-btn.eye-btn.busy,
.header-btn.eye-btn:disabled {
  cursor: wait;
  opacity: 0.7;
  animation: eye-busy 1s ease-in-out infinite;
}
@keyframes eye-busy {
  0%, 100% { opacity: 0.5; }
  50% { opacity: 0.95; }
}

.header-left {
  display: flex;
  align-items: center;
  gap: 8px;
}
.chat-pet-name {
  font-size: 14px;
  color: #e0d0ff;
  font-weight: 600;
}
.user-chip {
  width: 32px;
  height: 32px;
  min-width: 32px;
  min-height: 32px;
  border-radius: 50%;
  border: 1px solid rgba(255, 255, 255, 0.18);
  background: rgba(168, 85, 247, 0.25);
  padding: 0;
  cursor: pointer;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: transform 0.15s, box-shadow 0.15s;
  box-sizing: border-box;
}
.user-chip:hover {
  transform: scale(1.08);
  box-shadow: 0 0 0 2px rgba(168, 85, 247, 0.5);
}
.user-chip-avatar {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 14px;
  font-weight: 600;
  color: #fff;
  object-fit: cover;
  object-position: center;
}
.user-chip-avatar:not(img) {
  background: linear-gradient(135deg, #7c3aed, #a855f7);
  line-height: 1;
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

.alarm-btn.active {
  background: rgba(251, 191, 36, 0.25);
  color: #fbbf24;
}

.logout-btn:hover {
  background: rgba(239, 68, 68, 0.2);
  color: #f87171;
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
  display: flex;
  gap: 8px;
  align-items: flex-end;
  font-size: 13px;
  line-height: 1.6;
  word-break: break-word;
  white-space: pre-wrap;
}
.chat-bubble.user {
  align-self: flex-end;
  flex-direction: row-reverse;
}
.chat-bubble.assistant {
  align-self: flex-start;
  flex-direction: row;
}
.bubble-content {
  padding: 8px 12px;
  border-radius: 12px;
  max-width: 100%;
}
.chat-bubble.user .bubble-content {
  background: linear-gradient(135deg, #7c3aed, #a855f7);
  color: #fff;
  border-bottom-right-radius: 4px;
}
.chat-bubble.assistant .bubble-content {
  background: rgba(255, 255, 255, 0.08);
  color: #ddd;
  border-bottom-left-radius: 4px;
}
.bubble-avatar {
  width: 32px;
  height: 32px;
  min-width: 32px;
  min-height: 32px;
  border-radius: 50%;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  font-weight: 600;
  line-height: 1;
  overflow: hidden;
  position: relative;
  box-sizing: border-box;
}
.bubble-avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: center;
  display: block;
}
.bubble-avatar span {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  height: 100%;
  line-height: 1;
}
.user-avatar {
  background: linear-gradient(135deg, #7c3aed, #a855f7);
  color: #fff;
}
.pet-avatar {
  background: rgba(255, 255, 255, 0.1);
}
.chat-bubble.assistant.streaming .bubble-content {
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

.file-btn {
  padding: 8px;
  border: 1px solid rgba(255, 255, 255, 0.12);
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.06);
  cursor: pointer;
  transition: all 0.2s;
  flex-shrink: 0;
  font-size: 15px;
  line-height: 1;
}
.file-btn:hover:not(:disabled) {
  border-color: #a855f7;
  background: rgba(168, 85, 247, 0.1);
}
.file-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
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
