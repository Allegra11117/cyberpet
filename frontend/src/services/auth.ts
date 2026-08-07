export interface LoginResult {
  ok: boolean
  token: string
  userId: number
  username: string
  nickname: string
  error?: string
}

export interface UserInfo {
  userId: number
  username: string
  nickname: string
  avatarUrl?: string | null
}

/** 用户资料（头像 / 昵称） */
export interface UserProfile {
  userId: number
  username: string
  nickname: string
  avatarUrl: string
}

/** 更新本地缓存的用户信息 */
export function setUserInfo(info: UserInfo) {
  localStorage.setItem(USER_KEY, JSON.stringify(info))
}

const TOKEN_KEY = 'cyberpet_token'
const USER_KEY = 'cyberpet_user'

/** 后端 API 地址 */
export const API_BASE = 'http://localhost:8910'

/** 登录，成功后将 token 和用户信息存入 localStorage */
export async function login(username: string, password: string): Promise<LoginResult> {
  const resp = await fetch('http://localhost:8910/api/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password }),
  })
  const data: LoginResult = await resp.json()
  if (data.ok && data.token) {
    localStorage.setItem(TOKEN_KEY, data.token)
    localStorage.setItem(USER_KEY, JSON.stringify({
      userId: data.userId,
      username: data.username,
      nickname: data.nickname,
    }))
  }
  return data
}

/** 注册，成功后自动保存 token */
export async function register(
  username: string,
  password: string,
  nickname?: string,
): Promise<LoginResult> {
  const resp = await fetch('http://localhost:8910/api/auth/register', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username, password, nickname: nickname || username }),
  })
  const data: LoginResult = await resp.json()
  if (data.ok && data.token) {
    localStorage.setItem(TOKEN_KEY, data.token)
    localStorage.setItem(USER_KEY, JSON.stringify({
      userId: data.userId,
      username: data.username,
      nickname: data.nickname,
    }))
  }
  return data
}

/** 获取存储的 JWT token */
export function getToken(): string | null {
  return localStorage.getItem(TOKEN_KEY)
}

/** 获取当前用户信息 */
export function getUserInfo(): UserInfo | null {
  const raw = localStorage.getItem(USER_KEY)
  if (!raw) return null
  try {
    return JSON.parse(raw) as UserInfo
  } catch {
    return null
  }
}

/** 是否已登录（本地有 token） */
export function isLoggedIn(): boolean {
  return !!getToken()
}

/** 登出，清除本地凭证 */
export function logout() {
  localStorage.removeItem(TOKEN_KEY)
  localStorage.removeItem(USER_KEY)
}

/**
 * 将后端返回的头像地址解析为完整可访问 URL。
 * 后端保存的是相对路径（如 /api/avatar/xxx.png），需拼接 API_BASE。
 */
export function resolveAvatarUrl(url?: string | null): string {
  if (!url) return ''
  if (url.startsWith('http://') || url.startsWith('https://')) return url
  return API_BASE + url
}

/** 获取当前用户资料 */
export async function getProfile(): Promise<UserProfile> {
  const resp = await fetch(`${API_BASE}/api/auth/profile`, {
    headers: { Authorization: `Bearer ${getToken()}` },
  })
  if (!resp.ok) throw new Error('获取用户资料失败')
  return resp.json()
}

/** 更新昵称 / 头像地址 */
export async function updateProfile(data: { nickname?: string; avatarUrl?: string }): Promise<UserProfile> {
  const resp = await fetch(`${API_BASE}/api/auth/profile`, {
    method: 'PUT',
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${getToken()}`,
    },
    body: JSON.stringify(data),
  })
  if (!resp.ok) {
    const err = await resp.json().catch(() => null)
    throw new Error(err?.error || '更新用户资料失败')
  }
  return resp.json()
}

/** 上传头像图片，返回头像可访问地址 */
export async function uploadAvatar(file: File): Promise<string> {
  const form = new FormData()
  form.append('file', file)
  const resp = await fetch(`${API_BASE}/api/auth/avatar`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${getToken()}` },
    body: form,
  })
  const data = await resp.json().catch(() => null)
  if (!resp.ok || !data?.ok) {
    throw new Error(data?.error || '头像上传失败')
  }
  return data.avatarUrl
}

/**
 * 把屏幕截图发给后端，让 AI 视觉模型描述当前屏幕内容。
 * @param blob PNG 截图二进制
 * @param question 可选自定义提问，留空时后端使用内置默认提问
 */
export async function describeScreen(blob: Blob, question?: string): Promise<string> {
  const form = new FormData()
  form.append('image', blob, 'screen.png')
  if (question) form.append('question', question)
  const resp = await fetch(`${API_BASE}/api/screen-describe`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${getToken()}` },
    body: form,
  })
  const data = await resp.json().catch(() => null)
  if (!resp.ok || !data?.ok) {
    throw new Error(data?.error || '瞄一眼失败了…')
  }
  return data.description as string
}

/**
 * 上传文件给后端，让白厄简单分析介绍这个文件。
 * 文本文件 → 文本模型介绍；图片 → 视觉模型描述。
 * @param file 上传的文件
 * @param question 可选自定义提问
 */
export async function analyzeFile(file: File, question?: string): Promise<string> {
  const form = new FormData()
  form.append('file', file)
  if (question) form.append('question', question)
  const resp = await fetch(`${API_BASE}/api/file-analyze`, {
    method: 'POST',
    headers: { Authorization: `Bearer ${getToken()}` },
    body: form,
  })
  const data = await resp.json().catch(() => null)
  if (!resp.ok || !data?.ok) {
    throw new Error(data?.error || '分析文件失败了…')
  }
  return data.description as string
}
