/**
 * Live2D 渲染 Web Worker —— 基于 OffscreenCanvas 的离屏渲染。
 *
 * 将 PixiJS + Live2D 的 WebGL 渲染循环完整移出主线程，避免长驻动画阻塞 Vue 响应式更新。
 * 通过 MessageChannel 与主线程双向通信：接收指令（模型加载、视线跟随、张嘴等），回报状态。
 *
 * 关键设计：
 * - 动态加载 Cubism 4 SDK（new Function 捕获后挂载到 self）
 * - 动态 import pixi-live2d-display（依赖上述 SDK 全局对象）
 * - PIXI.Application 直接绑定 OffscreenCanvas
 */

// ============================================================
// 全局类型声明
// ============================================================
declare function importScripts(...urls: string[]): void

interface Live2DCubismCore {
  Version: { csmGetVersion(): number }
  Logging: { csmSetLogFunction(handler: ((msg: string) => void) | null): void }
}

// ============================================================
// 内部状态
// ============================================================
let app: import('pixi.js').Application | null = null
let model: import('pixi-live2d-display').Live2DModel | null = null
let modelShake: (import('pixi-live2d-display').Expression | import('pixi-live2d-display').Motion) | null = null
let canvasW = 300
let canvasH = 400

// 视线跟踪缓动状态
let curEyeX = 0, curEyeY = 0
let tgtEyeX = 0, tgtEyeY = 0
let curBodyX = 0
let tgtBodyX = 0
const C_EYE = 20.0
const C_BODY = 10.0
const C_BODY_MAX = 30.0

// 张嘴倒计时
let mouthTimer = 0
let mouthOpenFlag = false

// 随机动作定时器
let randMotionTimer = 0
const RAND_MOTION_INTERVAL = 120  // 每 2 秒 (120 ticks at ~60fps)

// ============================================================
// Cubism SDK 动态加载
// ============================================================
async function loadCubismCore(): Promise<boolean> {
  try {
    // 使用 self.location 解析相对路径（兼容 file:// / http:// 等各种协议）
    const cubismUrl = new URL('live2d/live2dcubismcore.min.js', self.location.href)
    const resp = await fetch(cubismUrl.href)
    if (!resp.ok) throw new Error(`HTTP ${resp.status}`)
    const code = await resp.text()

    // 在非严格模式下执行 SDK 代码，捕获 Live2DCubismCore 变量
    const fn = new Function(code + '\nreturn typeof Live2DCubismCore !== "undefined" ? Live2DCubismCore : undefined;')
    const core = fn()

    if (!core) {
      console.error('[Live2D Worker] SDK 加载后未找到 Live2DCubismCore')
      return false
    }

    // 挂载到 self，pixi-live2d-display 会从全局作用域查找
    ;(self as any).Live2DCubismCore = core
    console.log('[Live2D Worker] CubismCore 已就绪')
    return true
  } catch (e) {
    console.error('[Live2D Worker] CubismCore 加载失败:', e)
    return false
  }
}

// ============================================================
// PIXI Application 初始化
// ============================================================
async function initApp(canvas: OffscreenCanvas, w: number, h: number): Promise<boolean> {
  try {
    const PIXI = await import('pixi.js')
    canvasW = w
    canvasH = h

    app = new PIXI.Application({
      view: canvas,
      width: w,
      height: h,
      backgroundAlpha: 0,
      antialias: true,
      resolution: Math.min(devicePixelRatio || 2, 2),
      autoDensity: true,
      preserveDrawingBuffer: true,
    })

    // 禁用交互事件（避免 Worker 内 DOM 事件报错）
    app.stage.eventMode = 'none'
    app.stage.interactiveChildren = false

    // 注册每帧更新
    app.ticker.add(tick)

    console.log('[Live2D Worker] PIXI.Application 已初始化', w, 'x', h)
    return true
  } catch (e) {
    console.error('[Live2D Worker] PIXI 初始化失败:', e)
    return false
  }
}

// ============================================================
// 模型加载
// ============================================================
async function loadLive2DModel(
  _modelName: string,
  modelFile: string,
  scale: number,
  xMultiplier: number,
  yMultiplier: number,
): Promise<boolean> {
  if (!app) return false

  try {
    // 先卸载旧模型
    if (model) {
      app.stage.removeChild(model)
      model.destroy()
      model = null
    }

    const { Live2DModel } = await import('pixi-live2d-display/cubism4')
    Live2DModel.registerTicker(app.ticker)

    // 从 public/ 同级路径加载模型（兼容 file:// 协议）
    const modelUrl = new URL(`live2d/${modelFile}`, self.location.href)
    model = await Live2DModel.from(modelUrl.href, { autoInteract: false })

    model.anchor.set(0.5, 0.5)
    model.scale.set(scale)
    model.x = canvasW * xMultiplier
    model.y = canvasH * yMultiplier

    // 尝试空动画
    if (model.internalModel && model.internalModel.motionManager) {
      const motions = model.internalModel.motionManager.motions
      if (motions && motions.size > 0) {
        for (const [group, _] of motions) {
          if (group === 'idle' || group === 'tap_body') {
            model.motion(group)
            break
          }
        }
      }
    }

    app.stage.addChild(model)
    console.log('[Live2D Worker] 模型已加载:', modelFile)
    return true
  } catch (e) {
    console.error('[Live2D Worker] 模型加载失败:', e)
    return false
  }
}

// ============================================================
// 视线跟踪 & 身体摆动
// ============================================================
function applyLookAt(x: number, y: number) {
  // 归一化到 [-1, 1]
  tgtEyeX = 2.0 * (x / canvasW) - 1.0
  tgtEyeY = 2.0 * (canvasH - y) / canvasH - 1.0
  tgtBodyX = tgtEyeX * C_BODY_MAX
}

// ============================================================
// 张嘴控制
// ============================================================
function setMouthOpen(open: boolean) {
  mouthOpenFlag = open
  if (open) mouthTimer = 5  // 张嘴约 5 帧
}

// ============================================================
// 随机动作触发
// ============================================================
function triggerRandomMotion() {
  if (!model || !model.internalModel || !model.internalModel.motionManager) return
  const motions = model.internalModel.motionManager.motions
  if (!motions || motions.size === 0) return

  const entries = Array.from(motions.entries()).filter(
    ([group]) => group === 'idle' || group === 'tap_body'
  )
  if (entries.length === 0) return

  const [, groupMotions] = entries[Math.floor(Math.random() * entries.length)]
  model.motion(groupMotions[0][0])
}

// ============================================================
// 每帧更新 (PixiJS Ticker 回调)
// ============================================================
function tick() {
  if (!model || !modelShake) return

  // 视线缓动
  const dt = 1.0 / 60.0
  curEyeX += (tgtEyeX - curEyeX) * Math.min(C_EYE * dt, 1.0)
  curEyeY += (tgtEyeY - curEyeY) * Math.min(C_EYE * dt, 1.0)
  curBodyX += (tgtBodyX - curBodyX) * Math.min(C_BODY * dt, 1.0)

  // 应用参数（与 Live2DManager 原有逻辑一致）
  trySetParam('ParamEyeBallX', curEyeX)
  trySetParam('ParamEyeBallY', curEyeY)
  trySetParam('ParamAngleX', curEyeX * 30)
  trySetParam('ParamAngleY', curEyeY * 30)
  trySetParam('ParamAngleZ', curEyeX * -30)
  trySetParam('ParamBodyAngleX', curBodyX * 10)

  // 张嘴参数
  if (mouthOpenFlag) {
    trySetParam('ParamMouthOpenY', 0.8)
    mouthTimer--
    if (mouthTimer <= 0) mouthOpenFlag = false
  } else {
    trySetParam('ParamMouthOpenY', 0)
  }

  // 随机动作
  randMotionTimer++
  if (randMotionTimer >= RAND_MOTION_INTERVAL) {
    randMotionTimer = 0
    triggerRandomMotion()
  }
}

function trySetParam(name: string, value: number) {
  if (!model || !model.internalModel) return
  try {
    const p = model.internalModel.coreModel.getParameterValue(
      model.internalModel.coreModel.getParameterIndex(name),
    )
    if (p !== undefined) {
      (model.internalModel.coreModel as any).setParameterValue(
        model.internalModel.coreModel.getParameterIndex(name),
        value,
      )
    }
  } catch {
    // 参数不存在则静默跳过
  }
}

// ============================================================
// 消息分发器
// ============================================================
self.onmessage = async (e: MessageEvent) => {
  const { type, ...data } = e.data

  switch (type) {
    case 'init':
      await handleInit(data)
      break

    case 'loadModel':
      await handleLoadModel(data)
      break

    case 'lookAt':
      handleLookAt(data)
      break

    case 'setMouthOpen':
      handleMouthOpen(data)
      break

    case 'resize':
      handleResize(data)
      break
  }
}

async function handleInit(data: any) {
  const { canvas, width, height } = data
  const coreReady = await loadCubismCore()
  if (!coreReady) {
    postMessage({ type: 'error', message: 'CubismCore 加载失败' })
    return
  }
  const appReady = await initApp(canvas, width, height)
  if (!appReady) {
    postMessage({ type: 'error', message: 'PIXI 初始化失败' })
    return
  }
  postMessage({ type: 'ready' })
}

async function handleLoadModel(data: any) {
  const { modelName, modelFile, scale, xMultiplier, yMultiplier } = data
  const ok = await loadLive2DModel(modelName, modelFile, scale, xMultiplier, yMultiplier)
  if (ok) {
    postMessage({ type: 'loaded', modelName })
  } else {
    postMessage({ type: 'error', message: `模型加载失败: ${modelFile}` })
  }
}

function handleLookAt(data: any) {
  applyLookAt(data.x, data.y)
}

function handleMouthOpen(data: any) {
  setMouthOpen(!!data.open)
}

function handleResize(data: any) {
  const { width, height } = data
  canvasW = width
  canvasH = height
  if (app) {
    app.renderer.resize(width, height)
    // 重定位模型
    if (model) {
      model.x = width * 0.45        // 默认 xMultiplier ≈ 0.45
      model.y = height * 0.65       // 默认 yMultiplier ≈ 0.65
    }
  }
}

// 告知主线程 Worker 已就绪（等待 init 指令）
console.log('[Live2D Worker] Worker 已启动，等待 init...')
