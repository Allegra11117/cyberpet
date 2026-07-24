<template>
  <canvas ref="canvasRef" class="live2d-canvas" />
</template>

<script setup lang="ts">
import { ref, onMounted, onBeforeUnmount, watch, shallowRef } from 'vue'

/**
 * Live2D 渲染组件（OffscreenCanvas / Web Worker 版本）。
 *
 * 将 PixiJS + Live2D 渲染循环移入 Web Worker，主线程仅负责：
 * 1. 创建 canvas → transferControlToOffscreen → 传递给 Worker
 * 2. 接收用户交互事件 → postMessage 到 Worker
 * 3. 展示 Worker 渲染的帧（OffscreenCanvas 自动绘制到 DOM canvas）
 */
const props = withDefaults(
  defineProps<{
    width?: number
    height?: number
    modelName?: string
    modelFile?: string
    scale?: number
    xMultiplier?: number
    yMultiplier?: number
    debugCanvasBg?: boolean
  }>(),
  {
    width: 300,
    height: 400,
    modelName: 'LLS',
    modelFile: 'LSS/LSS.model3.json',
    scale: 0.18,
    xMultiplier: 0.45,
    yMultiplier: 0.65,
    debugCanvasBg: false,
  },
)

const emit = defineEmits<{
  loaded: [modelName: string]
  error: [err: any]
}>()

const canvasRef = ref<HTMLCanvasElement>()
const worker = shallowRef<Worker | null>(null)
const initialized = ref(false)

// ============================================================
// Worker 创建 & 初始化
// ============================================================
async function initWorker() {
  const canvas = canvasRef.value
  if (!canvas) return

  canvas.width = props.width
  canvas.height = props.height

  // Electron 环境下 OffscreenCanvas 完全可用 (Chromium 124+)
  const offscreen =
    'OffscreenCanvas' in window
      ? canvas.transferControlToOffscreen()
      : null

  if (!offscreen) {
    emit('error', new Error('当前环境不支持 OffscreenCanvas'))
    return
  }

  // 创建模块 Worker（支持 import/export）
  const w = new Worker(
    new URL('../worker/live2d-worker.ts', import.meta.url),
    { type: 'module' },
  )

  w.onmessage = (e: MessageEvent) => {
    const { type, ...data } = e.data
    switch (type) {
      case 'ready':
        // Worker 环境就绪，开始加载模型
        initialized.value = true
        loadModelInWorker()
        break
      case 'loaded':
        emit('loaded', data.modelName || props.modelName)
        break
      case 'error':
        console.error('[Live2D Canvas] Worker 报错:', data.message)
        emit('error', new Error(data.message))
        break
    }
  }

  w.onerror = (e) => {
    console.error('[Live2D Canvas] Worker 异常:', e)
    emit('error', e)
  }

  worker.value = w

  // 发送 OffscreenCanvas 给 Worker（Transferable 零拷贝传输）
  w.postMessage(
    { type: 'init', canvas: offscreen, width: props.width, height: props.height },
    [offscreen],
  )
}

function loadModelInWorker() {
  const w = worker.value
  if (!w) return
  w.postMessage({
    type: 'loadModel',
    modelName: props.modelName,
    modelFile: props.modelFile,
    scale: props.scale,
    xMultiplier: props.xMultiplier,
    yMultiplier: props.yMultiplier,
  })
}

// ============================================================
// 公开 API（兼容旧接口，路由到 Worker）
// ============================================================
function lookAt(screenX: number, screenY: number) {
  worker.value?.postMessage({ type: 'lookAt', x: screenX, y: screenY })
}

function setMouthOpen(open: boolean) {
  worker.value?.postMessage({ type: 'setMouthOpen', open })
}

function resize(w: number, h: number) {
  worker.value?.postMessage({ type: 'resize', width: w, height: h })
}

// ============================================================
// Vue 生命周期
// ============================================================
onMounted(() => {
  initWorker()
})

onBeforeUnmount(() => {
  worker.value?.terminate()
  worker.value = null
})

// HMR 兼容：模型名变更时重新加载
watch(() => props.modelName, () => {
  if (initialized.value) loadModelInWorker()
})

watch(() => [props.width, props.height], ([w, h]) => {
  if (w && h && initialized.value) resize(w, h)
})

defineExpose({
  get live2d() {
    return {
      lookAt,
      setMouthOpen,
    }
  },
  resize,
})
</script>

<style scoped>
.live2d-canvas {
  width: 100%;
  height: 100%;
  display: block;
  pointer-events: none;
}
</style>
