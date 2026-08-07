<template>
  <div class="login-overlay">
    <div class="login-card">
      <!-- Logo -->
      <div class="login-logo">🗡️</div>
      <h1 class="login-title">CyberPet</h1>
      <p class="login-subtitle">{{ mode === 'login' ? '欢迎回来，来陪白厄聊天吧~' : '创建账号，领养你的专属桌宠！' }}</p>

      <!-- 错误提示 -->
      <div v-if="errorMsg" class="login-error">{{ errorMsg }}</div>

      <!-- 表单 -->
      <form @submit.prevent="handleSubmit" class="login-form">
        <div class="input-group">
          <label>用户名</label>
        <input
          ref="usernameInput"
          v-model="username"
          type="text"
          placeholder="至少 3 个字符"
          minlength="3"
          maxlength="64"
          required
          autocomplete="username"
        />
        </div>

        <div class="input-group">
          <label>密码</label>
          <input
            v-model="password"
            type="password"
            placeholder="至少 6 位"
            minlength="6"
            required
            autocomplete="current-password"
          />
        </div>

        <div v-if="mode === 'register'" class="input-group">
          <label>昵称（选填）</label>
          <input
            v-model="nickname"
            type="text"
            placeholder="你的桌宠会这样喊你~"
            maxlength="32"
          />
        </div>

        <button type="submit" class="login-btn" :disabled="loading">
          {{ loading ? '请稍候...' : (mode === 'login' ? '登 录' : '注 册') }}
        </button>
      </form>

      <!-- 切换登录 / 注册 -->
      <p class="login-switch">
        {{ mode === 'login' ? '还没有账号？' : '已有账号？' }}
        <a href="#" @click.prevent="toggleMode">
          {{ mode === 'login' ? '去注册' : '去登录' }}
        </a>
      </p>

      <!-- 底部提示 -->
      <p class="login-tip">启动后端服务后即可登录</p>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted, nextTick } from 'vue'
import { login, register } from '../services/auth'

const emit = defineEmits<{
  (e: 'loggedIn'): void
}>()

const mode = ref<'login' | 'register'>('login')
const username = ref('')
const password = ref('')
const nickname = ref('')
const loading = ref(false)
const errorMsg = ref('')
const usernameInput = ref<HTMLInputElement>()

// 登录面板挂载时恢复窗口焦点并聚焦用户名输入框
// 修复：退出账号后 confirm() 同步对话框可能导致窗口失焦，输入框无法输入
onMounted(() => {
  window.focus()
  nextTick(() => usernameInput.value?.focus())
})

function toggleMode() {
  mode.value = mode.value === 'login' ? 'register' : 'login'
  errorMsg.value = ''
}

async function handleSubmit() {
  errorMsg.value = ''
  loading.value = true

  try {
    const fn = mode.value === 'login' ? login : register
    const result = await fn(
      username.value.trim(),
      password.value,
      nickname.value.trim() || undefined,
    )

    if (result.ok) {
      emit('loggedIn')
    } else {
      errorMsg.value = result.error || '操作失败，请重试'
    }
  } catch (e: any) {
    errorMsg.value = '网络出错，请确认后端已启动 (localhost:8910)'
  } finally {
    loading.value = false
  }
}
</script>

<style scoped>
.login-overlay {
  position: fixed;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #1a1a2e, #16213e, #0f3460);
  z-index: 9999;
}

.login-card {
  background: rgba(255, 255, 255, 0.06);
  backdrop-filter: blur(20px);
  border: 1px solid rgba(255, 255, 255, 0.12);
  border-radius: 20px;
  padding: 40px 36px 32px;
  width: 360px;
  text-align: center;
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.4);
}

.login-logo {
  font-size: 56px;
  margin-bottom: 8px;
}

.login-title {
  font-size: 26px;
  font-weight: 700;
  color: #fff;
  margin: 0 0 4px;
  letter-spacing: 1px;
}

.login-subtitle {
  font-size: 14px;
  color: rgba(255, 255, 255, 0.55);
  margin: 0 0 24px;
}

.login-error {
  background: rgba(255, 77, 79, 0.18);
  border: 1px solid rgba(255, 77, 79, 0.35);
  color: #ff6b6b;
  border-radius: 8px;
  padding: 10px 14px;
  font-size: 13px;
  margin-bottom: 16px;
}

.login-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.input-group {
  text-align: left;
}

.input-group label {
  display: block;
  font-size: 12px;
  color: rgba(255, 255, 255, 0.5);
  margin-bottom: 4px;
}

.input-group input {
  width: 100%;
  padding: 10px 14px;
  border-radius: 10px;
  border: 1px solid rgba(255, 255, 255, 0.15);
  background: rgba(255, 255, 255, 0.06);
  color: #fff;
  font-size: 14px;
  outline: none;
  box-sizing: border-box;
  transition: border-color 0.2s;
}

.input-group input:focus {
  border-color: rgba(100, 180, 255, 0.6);
}

.input-group input::placeholder {
  color: rgba(255, 255, 255, 0.25);
}

.login-btn {
  margin-top: 6px;
  padding: 12px;
  border: none;
  border-radius: 10px;
  background: linear-gradient(135deg, #667eea, #764ba2);
  color: #fff;
  font-size: 15px;
  font-weight: 600;
  cursor: pointer;
  transition: opacity 0.2s, transform 0.1s;
}

.login-btn:hover {
  opacity: 0.9;
}

.login-btn:active {
  transform: scale(0.97);
}

.login-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.login-switch {
  margin-top: 18px;
  font-size: 13px;
  color: rgba(255, 255, 255, 0.45);
}

.login-switch a {
  color: #7ba4ff;
  text-decoration: none;
  margin-left: 2px;
}

.login-switch a:hover {
  text-decoration: underline;
}

.login-tip {
  margin-top: 14px;
  font-size: 11px;
  color: rgba(255, 255, 255, 0.2);
}
</style>
