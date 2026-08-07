import { getToken } from './auth'

const API_BASE = 'http://localhost:8910'

/**
 * 封装 fetch，自动注入 JWT Authorization 头。
 * token 不存在时也不会报错（用于 /api/auth/login 等白名单接口）。
 */
export async function apiFetch(
  path: string,
  options: RequestInit = {},
): Promise<Response> {
  const token = getToken()
  const headers: Record<string, string> = {
    ...(options.headers as Record<string, string> || {}),
  }
  if (token) {
    headers['Authorization'] = `Bearer ${token}`
  }

  return fetch(`${API_BASE}${path}`, {
    ...options,
    headers,
  })
}

export { API_BASE }
