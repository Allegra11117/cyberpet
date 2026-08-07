/**
 * Web Audio 缓冲队列 — 无缝流式 TTS 播放。
 *
 * 核心设计：
 * 1. 维护一个句子队列和一个预解码的 AudioBuffer 队列
 * 2. 当前句子正在播放时，后台静默 fetch + decode 下一句
 * 3. 通过 onended 事件自动触发下一句播放，消除网络停顿
 *
 * 状态机：
 *   IDLE → (enqueue) → LOADING → PLAYING → (buffer ready) → PLAYING+PREFETCH →
 *   (onended) → PLAYING (next buffer) → … → IDLE
 */

import { filterNonVerbal, extractSentences, softBreakAt } from './filter'
import { getToken } from '../services/auth'
import { attachAnalyser, stopLipSync } from './lipsync'

// ============================================================
//  TtsQueue — Web Audio 缓冲播放队列
// ============================================================

export class TtsQueue {
  private audioCtx: AudioContext | null = null
  private sentenceQueue: string[] = []
  private bufferQueue: AudioBuffer[] = []
  private sourceNode: AudioBufferSourceNode | null = null
  private _muted = false
  private _playing = false
  private _preloading = false
  private readonly ttsUrl: string

  constructor(ttsUrl = 'http://localhost:8910/api/tts') {
    this.ttsUrl = ttsUrl
  }

  /** 当前是否有句子在播放或等待播放 */
  get active(): boolean {
    return this._playing || this.sentenceQueue.length > 0 || this.bufferQueue.length > 0
  }

  /** 设置静音：true 立即停止并清空队列 */
  setMuted(muted: boolean) {
    this._muted = muted
    if (muted) this.cancel()
  }

  // ── 公有 API ──────────────────────────

  /**
   * 将一句话加入播放队列。如果当前没有在播放则立即开始，否则后台预加载。
   */
  enqueue(text: string) {
    if (this._muted || !text.trim()) return
    this.sentenceQueue.push(text)
    if (!this._playing) {
      this._playing = true // 提前标记，阻止并发 processQueue
      this.processQueue()
    } else {
      this.tryPreload()
    }
  }

  /** 立即停止并清空所有队列 */
  cancel() {
    if (this.sourceNode) {
      try {
        this.sourceNode.onended = null
        this.sourceNode.stop()
      } catch (_) { /* 已经停止 */ }
      this.sourceNode.disconnect()
      this.sourceNode = null
    }
    this.sentenceQueue = []
    this.bufferQueue = []
    this._playing = false
    this._preloading = false
    stopLipSync()
  }

  // ── 私有方法 ──────────────────────────

  /** 懒初始化 AudioContext 并在需要时恢复 */
  private async getContext(): Promise<AudioContext> {
    if (!this.audioCtx) {
      this.audioCtx = new AudioContext()
    }
    if (this.audioCtx.state === 'suspended') {
      await this.audioCtx.resume()
    }
    return this.audioCtx
  }

  /** 核心调度：从 bufferQueue 或 sentenceQueue 取一个播放 */
  private async processQueue() {
    // 优先播放已预加载的 buffer
    if (this.bufferQueue.length > 0) {
      const buffer = this.bufferQueue.shift()!
      this.playBuffer(buffer)
      this.tryPreload()
      return
    }

    // 从句子队列取一条新合成
    if (this.sentenceQueue.length === 0) {
      this._playing = false
      stopLipSync() // 队列播完，嘴巴闭合
      return
    }

    const text = this.sentenceQueue.shift()!
    try {
      const buffer = await this.fetchDecode(text)
      this.playBuffer(buffer)
      this.tryPreload()
    } catch (e) {
      console.error('[TTS] 合成失败:', e)
      this._playing = false
      // 继续处理下一条，避免卡死
      setTimeout(() => { this._playing = true; this.processQueue() }, 50)
    }
  }

  /** 后台预加载下一句，不阻塞当前播放 */
  private async tryPreload() {
    if (this._preloading || this.sentenceQueue.length === 0) return
    this._preloading = true
    const text = this.sentenceQueue.shift()!
    try {
      const buffer = await this.fetchDecode(text)
      this.bufferQueue.push(buffer)
      // 如果当前音频已播完（_playing 被设为 false），自动恢复播放
      if (!this._playing && !this._muted) {
        this._playing = true
        this.processQueue()
      }
    } catch (e) {
      console.error('[TTS] 预加载失败:', e)
      this.sentenceQueue.unshift(text) // 放回等待重试
    }
    this._preloading = false
  }

  /** 通过 AudioBufferSourceNode 播放一个 buffer */
  private playBuffer(buffer: AudioBuffer) {
    if (this._muted || !this.audioCtx) return
    this.sourceNode = this.audioCtx.createBufferSource()
    this.sourceNode.buffer = buffer
    // 口型同步：source → analyser → destination（等价直连，中间多一跳 analyser 采样音量）
    attachAnalyser(this.audioCtx, this.sourceNode)
    this.sourceNode.onended = () => {
      this.sourceNode?.disconnect()
      this.sourceNode = null
      if (!this._muted) this.processQueue()
    }
    this.sourceNode.start(0)
  }

  /** 请求后端 TTS → 获取二进制 → decode 为 AudioBuffer */
  private async fetchDecode(text: string): Promise<AudioBuffer> {
    const headers: Record<string, string> = { 'Content-Type': 'application/json' }
    const token = getToken()
    if (token) headers['Authorization'] = `Bearer ${token}`
    const resp = await fetch(this.ttsUrl, {
      method: 'POST',
      headers,
      body: JSON.stringify({ text }),
    })
    if (!resp.ok) {
      throw new Error(`TTS HTTP ${resp.status}`)
    }
    const arrayBuffer = await resp.arrayBuffer()
    const ctx = await this.getContext()
    return ctx.decodeAudioData(arrayBuffer)
  }
}

// ============================================================
//  SentenceProcessor — SSE 文本流 → 句子 → TtsQueue
// ============================================================

/**
 * 句子处理器：从 SSE 流式累积文本中实时提取新句子并推送到 TTS 播放队列。
 *
 * 用法：
 *   const proc = new SentenceProcessor()
 *   proc.feed(fullStreamingText)  // 每次 SSE 推来新 token 时调用
 *   proc.flush()                  // 流结束时调用，提交末尾未完成的句子
 */
export class SentenceProcessor {
  private queue: TtsQueue
  private enqueued = new Set<string>()
  private muted: () => boolean
  private lastCleanText = ''

  constructor(queue: TtsQueue, muted: () => boolean) {
    this.queue = queue
    this.muted = muted
  }

  /** 喂入最新的完整流式文本 */
  feed(rawFullText: string) {
    if (this.muted()) return

    const clean = filterNonVerbal(rawFullText)
    this.lastCleanText = clean

    // 提取所有完整句子
    const sentences = extractSentences(clean)
    for (const s of sentences) {
      if (!this.enqueued.has(s)) {
        this.enqueued.add(s)
        this.queue.enqueue(s)
      }
    }

    // 软断句：尾部未完成文本超出阈值时按逗号切分
    if (sentences.length > 0) {
      const lastEnd = clean.lastIndexOf(sentences[sentences.length - 1])
      const tail = clean.slice(lastEnd + sentences[sentences.length - 1].length).trim()
      const { head } = softBreakAt(tail, 60)
      if (head && !this.enqueued.has(head)) {
        this.enqueued.add(head)
        this.queue.enqueue(head)
      }
    } else {
      // 没有完整句子时，整个文本都是尾部
      const { head } = softBreakAt(clean, 60)
      if (head && !this.enqueued.has(head)) {
        this.enqueued.add(head)
        this.queue.enqueue(head)
      }
    }
  }

  /** 流结束时调用，将尾部残留文本送入 TTS */
  flush() {
    if (this.muted()) return

    // 取最后一条已入队句子之后的残留
    const clean = this.lastCleanText
    const sentences = extractSentences(clean)
    let tailStart = 0
    if (sentences.length > 0) {
      tailStart = clean.lastIndexOf(sentences[sentences.length - 1]) + sentences[sentences.length - 1].length
    }
    // 也需要考虑 softBreakAt 产生的句子
    // 简化处理：取所有未入队的文本
    const pending = clean.slice(tailStart).trim()
    // 对该 pending，再看有没有 soft break
    const { head } = softBreakAt(pending, 60)
    if (head && !this.enqueued.has(head)) {
      this.enqueued.add(head)
      this.queue.enqueue(head)
    }
    // 最后残留（短的，可能无标点）：直接加入
    const final = head ? pending.slice(head.length).trim() : pending
    if (final && !this.enqueued.has(final)) {
      this.enqueued.add(final)
      this.queue.enqueue(final)
    }
  }

  /** 重置状态（新一轮对话开始时调用） */
  reset() {
    this.queue.cancel()
    this.enqueued.clear()
    this.lastCleanText = ''
  }
}
