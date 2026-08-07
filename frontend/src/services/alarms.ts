import { ref } from 'vue'

/**
 * 闹钟服务 —— 桌宠端定时提醒。
 *
 * 设计：
 * - 闹钟列表存于 localStorage（cyberpet_alarms），重启不丢失。
 * - 检查器每 5 秒比对当前 HH:MM 与已启用闹钟；命中且当天未响过则触发回调。
 * - 「当天未响过」通过 lastFired（id -> YYYY-MM-DD）去重，避免同一分钟内重复响铃。
 *
 * 注意：闹钟依赖 Electron 渲染进程运行（桌宠开着才会响）。
 */

export interface Alarm {
  id: string
  time: string      // "HH:MM"（24 小时制）
  label: string     // 备注，如「起床」
  enabled: boolean  // 是否启用
}

const STORAGE_KEY = 'cyberpet_alarms'

/** 全局闹钟列表（单例，跨组件共享） */
export const alarms = ref<Alarm[]>([])

/** 记录每个闹钟今天是否已响过：id -> "YYYY-MM-DD" */
const lastFired = new Map<string, string>()

let checkerTimer: number | null = null

// ==================== 持久化 ====================

export function loadAlarms() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (raw) {
      const parsed = JSON.parse(raw)
      if (Array.isArray(parsed)) alarms.value = parsed
    }
  } catch {
    /* ignore */
  }
}

function saveAlarms() {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(alarms.value))
  } catch {
    /* ignore */
  }
}

// ==================== CRUD ====================

function genId(): string {
  return Date.now().toString(36) + Math.random().toString(36).slice(2, 6)
}

/** 新增闹钟。time 为 "HH:MM"，label 为空时默认「闹钟」。 */
export function addAlarm(time: string, label: string) {
  if (!time) return
  alarms.value.push({
    id: genId(),
    time,
    label: (label || '').trim() || '闹钟',
    enabled: true,
  })
  saveAlarms()
}

export function removeAlarm(id: string) {
  alarms.value = alarms.value.filter(a => a.id !== id)
  lastFired.delete(id)
  saveAlarms()
}

export function toggleAlarm(id: string) {
  const a = alarms.value.find(x => x.id === id)
  if (a) {
    a.enabled = !a.enabled
    // 重新启用时清除今日已响标记，允许今天再次响铃
    if (a.enabled) lastFired.delete(id)
    saveAlarms()
  }
}

/**
 * 将 "HH:MM" 转为自然中文时间，便于 TTS 正确朗读。
 * 关键：数字一律用中文数字（二、三十…），避免 CosyVoice 把阿拉伯数字
 *   "2"/"30" 读错。冒号也去除。
 *
 * 例：
 *   14:30 → "下午二点三十分"
 *   08:00 → "早上八点"
 *   00:30 → "凌晨零点三十分"
 *   12:00 → "中午十二点"
 *   21:05 → "晚上九点五分"
 */
/** 0-59 转中文数字（仅供 TTS 朗读使用） */
function toChineseNumber(n: number): string {
  if (n === 0) return '零'
  const d = ['零', '一', '二', '三', '四', '五', '六', '七', '八', '九']
  if (n < 10) return d[n]
  if (n < 20) return n === 10 ? '十' : '十' + d[n % 10]
  const tens = Math.floor(n / 10)
  const ones = n % 10
  return d[tens] + '十' + (ones > 0 ? d[ones] : '')
}

export function formatTimeNatural(time: string): string {
  const parts = time.split(':')
  if (parts.length !== 2) return time
  const h = Number.parseInt(parts[0], 10)
  const m = Number.parseInt(parts[1], 10)
  if (Number.isNaN(h) || Number.isNaN(m)) return time

  let period: string
  if (h === 0) period = '凌晨'
  else if (h < 6) period = '凌晨'
  else if (h < 9) period = '早上'
  else if (h < 12) period = '上午'
  else if (h === 12) period = '中午'
  else if (h < 18) period = '下午'
  else period = '晚上'

  // 12 小时制小时数；0 点保留 0，避免「凌晨十二点」的歧义
  const h12 = h === 0 ? 0 : (h % 12 === 0 ? 12 : h % 12)

  let result = `${period}${toChineseNumber(h12)}点`
  if (m > 0) result += `${toChineseNumber(m)}分`
  return result
}

// ==================== 检查器 ====================

/**
 * 启动闹钟检查器。
 *
 * @param onFire 命中闹钟时的回调（如让桌宠说话、弹通知）
 * @returns 停止函数
 */
export function startAlarmChecker(onFire: (alarm: Alarm) => void): () => void {
  loadAlarms()
  if (checkerTimer != null) return () => stopAlarmChecker()

  const tick = () => {
    const now = new Date()
    const hh = String(now.getHours()).padStart(2, '0')
    const mm = String(now.getMinutes()).padStart(2, '0')
    const cur = `${hh}:${mm}`
    const today = now.toISOString().slice(0, 10)

    for (const a of alarms.value) {
      if (!a.enabled) continue
      if (a.time !== cur) continue
      if (lastFired.get(a.id) === today) continue
      lastFired.set(a.id, today)
      try {
        onFire(a)
      } catch (e) {
        console.error('[Alarm] 触发回调失败:', e)
      }
    }
  }

  // 5 秒粒度足够覆盖 60 秒的分钟窗口，且开销极小
  checkerTimer = window.setInterval(tick, 5000)
  tick()
  return () => stopAlarmChecker()
}

export function stopAlarmChecker() {
  if (checkerTimer != null) {
    clearInterval(checkerTimer)
    checkerTimer = null
  }
}
