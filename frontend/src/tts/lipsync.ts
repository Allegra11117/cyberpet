/**
 * 口型同步共享模块（主线程）。
 *
 * TtsQueue 播放时把音频源接到 AnalyserNode，这里用 requestAnimationFrame
 * 采样实时音量（RMS），写入 mouthLevel；Live2DCanvas 的渲染循环每帧读取
 * mouthLevel 驱动 ParamMouthOpenY。播放停止后 mouthLevel 归零，嘴巴自然闭合。
 * 纯实时音量驱动，不做音素对齐。
 */

let analyser: AnalyserNode | null = null
let timeData: Uint8Array | null = null
let rafId = 0

/** 实时音量（RMS，0~1）。渲染层每帧读取。 */
export const mouthLevel = { value: 0 }

/**
 * 把播放源接到 Analyser（内部同时连到 destination），开始采样音量。
 * 等价于原来的 source.connect(destination)，中间多一跳 analyser 用于采样。
 */
export function attachAnalyser(ctx: AudioContext, source: AudioBufferSourceNode) {
  if (analyser) {
    try { analyser.disconnect() } catch { /* ignore */ }
  }
  analyser = ctx.createAnalyser()
  analyser.fftSize = 512
  timeData = new Uint8Array(analyser.frequencyBinCount)
  source.connect(analyser)
  analyser.connect(ctx.destination)
  startSampling()
}

function startSampling() {
  cancelAnimationFrame(rafId)
  const loop = () => {
    if (!analyser || !timeData) return
    analyser.getByteTimeDomainData(timeData)
    // 时域数据以 128 为中心，RMS 归一化到 0~1
    let sum = 0
    for (let i = 0; i < timeData.length; i++) {
      const v = (timeData[i] - 128) / 128
      sum += v * v
    }
    mouthLevel.value = Math.sqrt(sum / timeData.length)
    rafId = requestAnimationFrame(loop)
  }
  loop()
}

/** 停止采样并归零（播放队列结束或静音/取消时调用）。 */
export function stopLipSync() {
  cancelAnimationFrame(rafId)
  rafId = 0
  mouthLevel.value = 0
  if (analyser) {
    try { analyser.disconnect() } catch { /* ignore */ }
  }
  analyser = null
  timeData = null
}
