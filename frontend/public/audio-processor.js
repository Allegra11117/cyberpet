/**
 * AudioWorklet 处理器 —— 麦克风音频采集（零延迟、无丢帧）。
 *
 * 替代已被废弃的 ScriptProcessorNode。
 * 以 AudioContext 的采样率捕获 Float32 单声道数据，通过 MessagePort 传给主线程。
 * 不做任何输出（不连接 destination），避免扬声器回声。
 */
class AudioCaptureProcessor extends AudioWorkletProcessor {
  process(inputs, _outputs, _parameters) {
    const input = inputs[0];
    if (input && input.length > 0 && input[0]) {
      // 拷贝一份：AudioWorklet 的输入 buffer 在 process 返回后会复用
      const channelData = input[0];
      const copy = new Float32Array(channelData);
      this.port.postMessage({ samples: copy });
    }
    // 返回 true 表示处理器保持存活
    return true;
  }
}

registerProcessor('audio-capture-processor', AudioCaptureProcessor);
