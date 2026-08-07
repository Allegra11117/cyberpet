/// <reference types="vite/client" />

declare module '*.vue' {
  import type { DefineComponent } from 'vue'
  const component: DefineComponent<{}, {}, any>
  export default component
}

// Web Speech API 类型声明
interface SpeechRecognition extends EventTarget {
  lang: string
  interimResults: boolean
  continuous: boolean
  maxAlternatives: number
  start(): void
  stop(): void
  abort(): void
  onresult: ((e: SpeechRecognitionEvent) => void) | null
  onerror: ((e: SpeechRecognitionErrorEvent) => void) | null
  onend: (() => void) | null
}

interface SpeechRecognitionErrorEvent extends Event {
  error: string
  message: string
}

interface SpeechRecognitionEvent extends Event {
  readonly resultIndex: number
  readonly results: SpeechRecognitionResultList
}

interface Window {
  SpeechRecognition?: { new(): SpeechRecognition }
  webkitSpeechRecognition?: { new(): SpeechRecognition }
  electronAPI: {
    getWindowPosition: () => [number, number]
    setWindowPosition: (x: number, y: number) => void
    resizePetWindow: (w: number, h: number) => void
    /** 切换透明窗口鼠标穿透（true=忽略鼠标事件，点击穿透到下层软件） */
    setIgnoreMouse: (ignore: boolean) => void
    closeWindow: () => void
    hideSettingsWindow: () => void
    getShortcut: () => string
    setShortcut: (shortcut: string) => void
    convUpdate: (msgs: any[]) => void
    getConversation: () => any[]
    openSettingsWindow: () => void
    profileUpdate: (data: { nickname: string; avatarUrl: string }) => void
    /** 截取主屏，返回 base64 PNG 字符串（不含 data: 前缀） */
    captureScreen: () => Promise<{ ok: boolean; base64?: string; width?: number; height?: number; error?: string }>
    /** 开启/关闭全局鼠标追踪（主进程轮询并推送 cursor-pos 事件） */
    setCursorTracking: (enabled: boolean) => Promise<boolean>
    /** 订阅全局鼠标位置事件，返回取消订阅函数 */
    onCursorPos: (callback: (data: {
      cursorX: number
      cursorY: number
      winX: number
      winY: number
      winW: number
      winH: number
    }) => void) => () => void
    onToggleRecording: (callback: () => void) => void
    onConvUpdate: (callback: (msgs: any[]) => void) => void
    onProfileUpdate: (callback: (data: { nickname: string; avatarUrl: string }) => void) => void
  }
}
