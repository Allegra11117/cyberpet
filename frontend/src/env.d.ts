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
    closeWindow: () => void
    hideSettingsWindow: () => void
    getShortcut: () => string
    setShortcut: (shortcut: string) => void
    convUpdate: (msgs: any[]) => void
    getConversation: () => any[]
    onToggleRecording: (callback: () => void) => void
    onConvUpdate: (callback: (msgs: any[]) => void) => void
  }
}
