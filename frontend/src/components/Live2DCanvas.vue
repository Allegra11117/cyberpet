<template>
  <canvas ref="canvasRef" class="live2d-canvas" />
</template>        


<script setup lang="ts">
import { ref, onMounted, onBeforeUnmount, watch } from 'vue'
import * as PIXI from 'pixi.js'
import { Live2DModel } from 'pixi-live2d-display/cubism4'
import { mouthLevel } from '../tts/lipsync'

/**
 * Live2D 渲染组件（主线程版本）。
 *
 * 在 Electron 透明窗口的主线程中直接用 PIXI + Live2D 渲染 canvas。
 * 主线程具备完整的 window / document / requestAnimationFrame 环境，
 * PIXI 的所有系统（含 BatchRenderer）可正常初始化，
 * 比 Web Worker + OffscreenCanvas 方案稳定得多。
 * CubismCore 已由 index.html 的 <script> 标签全局加载。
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
    modelFile: 'LLS/LSS/LSS.model3.json',
    scale: 0.05,
    xMultiplier: 0.45,
    yMultiplier: 0.65,
    debugCanvasBg: false,
  },
)

const emit = defineEmits<{
  loaded: [modelName: string]
  error: [err: any]
}>()

const canvasRef = ref<HTMLCanvasElement | null>(null)

let app: PIXI.Application | null = null
let model: any = null
let initialized = false

// 视线缓动状态
let curEyeX = 0
let curEyeY = 0
let curBodyX = 0
let tgtEyeX = 0
let tgtEyeY = 0
let tgtBodyX = 0
// 张嘴状态
let mouthOpenFlag = false
let mouthTimer = 0
// 口型同步：语音播放时实时音量的平滑值（0~1）
let mouthSmooth = 0
const MOUTH_GAIN = 4.0    // 音量 → 嘴巴开合幅度系数（可调）
const MOUTH_SMOOTH = 0.5  // 平滑系数（每帧向目标插值的比例）
// 随机动作计时
let randMotionTimer = 0

// ============================================================
// 表情系统：直接驱动 Cubism 参数（与 .exp3.json 中 Add 模式等效）
// 每帧持续应用，避免被物理/动画覆盖
// ============================================================
type ExprParam = { id: string; value: number }
const EXPRESSIONS: Record<string, ExprParam[]> = {
  default:    [],                                                          // 默认（无表情）
  眨眼:      [{ id: 'ParamEyeROpen', value: -1 }],                         // 眨右眼
  卖萌:      [{ id: 'Param44', value: 1 }],                                // 卖萌
  星星眼:    [{ id: 'Param43', value: 1 }],                                // 星星眼
  手机:      [{ id: 'Param75', value: 1 }],                                // 手机
  拿手机:    [{ id: 'Param80', value: 0 }, { id: 'Param81', value: 0 }, { id: 'Param75', value: 1 }], // 拿手机
  按手机:    [{ id: 'Param76', value: 1 }],                                // 按手机
  狗狗耳朵:  [{ id: 'Param72', value: 1 }],                                // 狗狗耳朵
  萨摩耳朵:  [{ id: 'Param4', value: 1 }],                                 // 萨摩耳朵
  金瞳:      [{ id: 'Param70', value: 1 }],                                // 金瞳
  魅惑:      [{ id: 'Param42', value: 1 }],                                // 魅惑
  黑化:      [{ id: 'Param41', value: 1 }],                                // 黑化
}
// 收集所有表情参数 id（仅作为手动 setParameterValueById 的回退映射）
// 当前主路径是 model.expression()，此表仅在 cubism 加载失败时兜底
// 当前激活的表情参数列表（每帧持续应用，回退方案使用）
let activeExprParams: ExprParam[] = []

// ============================================================
// 动作系统：nod（点头）/ shake（摇头）/ happy（弹性呼吸）
// 通过参数周期性变化实现，临时持续几秒后自动停止
// ============================================================
type ActionType = 'nod' | 'shake' | 'happy' | 'none'
let actionType: ActionType = 'none'
let actionTimer = 0          // 剩余帧数
let actionPhase = 0          // 当前相位
const ACTION_DEFAULT_DURATION = 90  // 1.5 秒 @ 60fps
const ACTION_STEP = 0.2

const C_EYE = 6.0
const C_BODY = 5.0
const RAND_MOTION_INTERVAL = 300
// 秋千参数：长按拖拽控制摆角，松开后做阻尼单摆自由衰减；顶端固定不动
const SWING_OMEGA = 3.0      // 单摆角频率（rad/s），周期约 2.1s
const SWING_DAMP = 0.7       // 角速度阻尼系数
const SWING_MAX = 0.5        // 最大摆角（rad，约 ±28°）
const SWING_STOP_ANGLE = 0.004
const SWING_STOP_VEL = 0.04
// 秋千状态机：idle 静止 / drag 拖拽中由外部设角 / free 松开后自由摆动
type SwingMode = 'idle' | 'drag' | 'free'
let swingMode: SwingMode = 'idle'
let swingAngle = 0
let swingVel = 0

function clamp(v: number, lo: number, hi: number) {
  return Math.max(lo, Math.min(hi, v))
}

function trySetParam(id: string, value: number) {
  try {
    const core = model?.internalModel?.coreModel
    if (core && typeof core.setParameterValueById === 'function') {
      core.setParameterValueById(id, value)
    }
  } catch {
    /* ignore */
  }
}

// ============================================================
// 每帧更新（PIXI ticker 回调，主线程稳定驱动）
// ============================================================
function tick() {
  if (!model) return

  const dt = 1.0 / 60.0
  curEyeX += (tgtEyeX - curEyeX) * Math.min(C_EYE * dt, 1.0)
  curEyeY += (tgtEyeY - curEyeY) * Math.min(C_EYE * dt, 1.0)
  curBodyX += (tgtBodyX - curBodyX) * Math.min(C_BODY * dt, 1.0)

  trySetParam('ParamEyeBallX', curEyeX)
  trySetParam('ParamEyeBallY', curEyeY)
  trySetParam('ParamAngleX', curEyeX * 30)
  trySetParam('ParamAngleY', curEyeY * 30)
  trySetParam('ParamAngleZ', curEyeX * -30)
  trySetParam('ParamBodyAngleX', curBodyX * 10)

  // 口型同步：语音播放时按实时音量驱动嘴巴开合（音量→增益→平滑→夹取）
  const lipTarget = clamp(mouthLevel.value * MOUTH_GAIN, 0, 1)
  mouthSmooth += (lipTarget - mouthSmooth) * MOUTH_SMOOTH
  let mouthVal = mouthSmooth
  // 手动 setMouthOpen 兜底（兼容旧 API）：强制张开
  if (mouthOpenFlag) {
    mouthVal = Math.max(mouthVal, 0.8)
    mouthTimer--
    if (mouthTimer <= 0) mouthOpenFlag = false
  }
  trySetParam('ParamMouthOpenY', mouthVal)

  randMotionTimer++
  if (randMotionTimer >= RAND_MOTION_INTERVAL) {
    randMotionTimer = 0
    try {
      const m = model.internalModel?.motionManager
      if (m && typeof m.startRandomMotion === 'function') {
        m.startRandomMotion('Idle', 2)
      }
    } catch {
      /* ignore */
    }
  }

  // 秋千：顶端固定不动，绕模型顶端摆动
  // 保持 anchor(0.5,0.5)，通过平移补偿让顶端锚点在摆动时保持原位
  if (swingMode !== 'idle' && model) {
    if (swingMode === 'free') {
      // 阻尼单摆：角加速度 = -ω²·sin(θ) - γ·ω
      swingVel += (-SWING_OMEGA * SWING_OMEGA * Math.sin(swingAngle) - SWING_DAMP * swingVel) * dt
      swingAngle += swingVel * dt
      if (Math.abs(swingAngle) < SWING_STOP_ANGLE && Math.abs(swingVel) < SWING_STOP_VEL) {
        swingMode = 'idle'
        swingAngle = 0
        swingVel = 0
      }
    }
    const half = (model.height || 0) / 2
    model.rotation = swingAngle
    model.x = props.width * props.xMultiplier - Math.sin(swingAngle) * half
    model.y = props.height * props.yMultiplier + (Math.cos(swingAngle) - 1) * half
  }

  // 应用动作（周期性参数变化）
  if (actionTimer > 0 && actionType !== 'none') {
    actionTimer--
    actionPhase += ACTION_STEP
    const swing = Math.sin(actionPhase)
    switch (actionType) {
      case 'nod':    // 点头：ParamAngleY 上下摆动
        trySetParam('ParamAngleY', swing * 12)
        break
      case 'shake':  // 摇头：ParamAngleZ 左右摆动（避开 ParamAngleX 视线占用）
        trySetParam('ParamAngleZ', swing * 10)
        break
      case 'happy':  // 弹性呼吸：在 props.scale 基础上小幅周期缩放 ±4%
        // 必须以 props.scale 为基准，否则会变成原始大小（默认 scale=0.05，错设 1 会让桌宠瞬间放大 20 倍）
        model.scale.set(props.scale + swing * 0.04 * props.scale)
        break
    }
    // 动作结束复位（每个动作都要回到默认基准）
    if (actionTimer === 0) {
      if (actionType === 'happy') model.scale.set(props.scale)
      actionType = 'none'
    }
  }

  // 持续应用当前表情参数（放在最后，覆盖其他设置，确保表情生效）
  for (const p of activeExprParams) {
    trySetParam(p.id, p.value)
  }
}

function buildModelUrl(): string {
  const base = import.meta.env.BASE_URL || '/'
  return new URL(`live2d/${props.modelFile}`, new URL(base, window.location.href)).href
}

// ============================================================
// 初始化
// ============================================================
async function init() {
  const canvas = canvasRef.value
  if (!canvas) return

  const dpr = window.devicePixelRatio || 1

  try {
    app = new PIXI.Application({
      view: canvas as any,
      width: props.width,
      height: props.height,
      backgroundAlpha: props.debugCanvasBg ? 1 : 0,
      backgroundColor: props.debugCanvasBg ? 0x336699 : 0x000000,
      antialias: true,
      resolution: Math.min(dpr, 2),
      autoDensity: true,
      preserveDrawingBuffer: true,
      hello: false,
    })

    // 禁用交互事件
    app.stage.eventMode = 'none'
    app.stage.interactiveChildren = false

    app.ticker.add(tick)

    // modelUrl 已由主线程解析为绝对路径
    const modelUrl = buildModelUrl()
    // 关键：必须在这里传入 ticker！
    // Live2DModel 的自动更新（眨眼 / 呼吸 / 物理 / 表情）由内部 Automator 驱动，
    // 它只认构造时 options.ticker；不传且全局没有 window.PIXI 时，
    // model.update() 永远不会被调用，模型完全静止、表情无任何变化。
    // （Live2DModel.registerTicker 是 deprecated API，且必须在 from() 之前调用，传实例也无效）
    model = await Live2DModel.from(modelUrl, {
      ticker: app.ticker,
      autoHitTest: false,
      autoFocus: false,
    })

    model.anchor.set(0.5, 0.5)
    model.scale.set(props.scale)
    model.x = props.width * props.xMultiplier
    model.y = props.height * props.yMultiplier
    app.stage.addChild(model)

    // 诊断日志：检查 cubism ExpressionManager 是否成功加载了 .model3.json 中注册的 Expressions
    // 注意 cubism4 的 expressionManager 挂在 motionManager 上，internalModel 上没有该属性
    const exprDefs: any[] | undefined =
      model.internalModel?.motionManager?.expressionManager?.definitions
    console.log(
      '[Live2D] 模型加载完成，url=', modelUrl,
      '\n  cubism motionManager.idCount=',
      Object.keys(model.internalModel?.motionManager?.definitions ?? {}).length,
      '\n  expressionManager.definitions.length=',
      exprDefs?.length ?? 0,
      exprDefs ? `\n  表情 Name 列表: ${exprDefs.map((d: any) => d.Name).join(', ')}` : ''
    )

    initialized = true
    emit('loaded', props.modelName)
  } catch (e: any) {
    console.error('[Live2D Canvas] 初始化失败:', e)
    emit('error', e)
  }
}

// ============================================================
// 公开 API（兼容旧接口）
// ============================================================
function lookAt(screenX: number, screenY: number) {
  if (!props.width || !props.height) return
  const dx = (screenX / props.width) * 2 - 1
  const dy = (screenY / props.height) * 2 - 1
  tgtEyeX = clamp(dx, -1, 1)
  tgtEyeY = clamp(dy, -1, 1)
  tgtBodyX = clamp(dx, -1, 1)
}

function setMouthOpen(open: boolean) {
  mouthOpenFlag = open
  mouthTimer = open ? 30 : 0
}

/**
 * 设置桌宠表情。
 * @param name 表情名（见 EXPRESSIONS 表的 key），传 'default' 清空当前表情
 *
 * 优先调用 pixi-live2d-display 的 cubism ExpressionManager.expression()（自动 fade in/out，
 * 走 .exp3.json 加载的真实表情），失败时回退到手动设置参数。
 *
 * 前置条件：模型的 .model3.json 必须在 FileReferences.Expressions 中注册表情
 * （如 白厄live2d.1.3.model3.json 已注册 11 个表情到 Expressions 数组）。
 */
// SDK 自动眨眼（eyeBlink）每帧覆写 EyeBlink 组参数，会盖掉作用其上的表情
// （如「眨眼」表情的 ParamEyeROpen=-1）。播放此类表情时临时禁用，结束后恢复。
let eyeBlinkBackup: any = null

function setExpression(name: string) {
  const im: any = model?.internalModel
  // 注意 cubism4 的 expressionManager 挂在 motionManager 上，internalModel 上没有该属性
  const em: any = im?.motionManager?.expressionManager
  activeExprParams = []

  // 「眨眼」表情与自动眨眼冲突：播放期间临时禁用 eyeBlink，其他表情恢复
  if (im) {
    if (name === '眨眼' && im.eyeBlink) {
      eyeBlinkBackup = im.eyeBlink
      im.eyeBlink = null
    } else if (name !== '眨眼' && eyeBlinkBackup) {
      im.eyeBlink = eyeBlinkBackup
      eyeBlinkBackup = null
    }
  }

  // 恢复默认：入队空表情，队列中原有表情会被自动设置 fadeOut 并自然淡出，
  // 无需 stopAllExpressions（那会打断过渡）。同时复位 currentExpression，
  // 否则库会把之后相同的表情请求判定为「与当前相同」而拒绝。
  if (!name || name === 'default') {
    try {
      em?.resetExpression?.()
      if (em?.defaultExpression) em.currentExpression = em.defaultExpression
    } catch {
      /* ignore */
    }
    return
  }

  // 1. 优先走 cubism ExpressionManager（自动淡入淡出；
  //    新表情入队时库会自动给旧表情 fadeOut，无需手动停止）
  console.log('[setExpression] 请求表情:', name)
  try {
    // 若请求的就是当前表情，先复位 currentExpression，允许重新触发 fadeIn
    const idx: number = em?.getExpressionIndex?.(name) ?? -1
    if (em && idx >= 0 && em.expressions?.[idx] && em.expressions[idx] === em.currentExpression) {
      em.currentExpression = em.defaultExpression
    }
    const p = model?.expression?.(name)
    if (p && typeof (p as Promise<boolean>).then === 'function') {
      // 异步加载表情文件；失败时回退到手动参数
      ;(p as Promise<boolean>)
        .then((ok) => {
          console.log('[setExpression]', name, ok ? '成功' : '失败（未找到该表情）')
          if (!ok) activeExprParams = EXPRESSIONS[name] || []
        })
        .catch((err) => {
          console.warn('[setExpression]', name, '异常:', err, '→ 回退到手动参数')
          activeExprParams = EXPRESSIONS[name] || []
        })
      return
    }
  } catch (e) {
    console.warn('[setExpression] 调用 model.expression 异常:', e)
  }
  // 2. 回退：手动设置参数（兼容老逻辑）
  console.log('[setExpression] 回退到手动参数:', name)
  activeExprParams = EXPRESSIONS[name] || []
}

/**
 * 触发一个临时动作（持续若干秒后自动停止）。
 * @param type 动作类型：'nod' 点头 / 'shake' 摇头 / 'happy' 弹性呼吸
 * @param durationFrames 持续帧数（@ 60fps），默认 1.5 秒
 */
function triggerAction(type: ActionType, durationFrames: number = ACTION_DEFAULT_DURATION) {
  actionType = type
  actionTimer = durationFrames
  actionPhase = 0
}

function resize(w: number, h: number) {
  if (app) app.renderer.resize(w, h)
  if (model) {
    model.x = w * props.xMultiplier
    model.y = h * props.yMultiplier
  }
}

// ============================================================
// Vue 生命周期
// ============================================================
onMounted(() => {
  init()
})

onBeforeUnmount(() => {
  try {
    if (app) app.destroy(true, { children: true })
  } catch {
    /* ignore */
  }
  app = null
  model = null
})

watch(
  () => [props.width, props.height],
  ([w, h]) => {
    if (w && h && initialized) resize(w, h)
  },
)

// ===== 秋千控制 API（供 App.vue 长按拖拽调用）=====
// 拖拽中：直接设置摆角（弧度），顶端固定
function setSwingAngle(rad: number) {
  swingMode = 'drag'
  swingAngle = clamp(rad, -SWING_MAX, SWING_MAX)
  swingVel = 0
}
// 松开：以给定角速度（rad/s）进入阻尼自由摆动
function releaseSwing(initialVel: number) {
  swingMode = 'free'
  swingVel = clamp(initialVel, -8, 8)
}
// 立即停止并复位
function stopSwing() {
  swingMode = 'idle'
  swingAngle = 0
  swingVel = 0
  if (model) {
    model.rotation = 0
    model.x = props.width * props.xMultiplier
    model.y = props.height * props.yMultiplier
  }
}

defineExpose({
  get live2d() {
    return {
      lookAt,
      setMouthOpen,
      setSwingAngle,
      releaseSwing,
      stopSwing,
      setExpression,
      triggerAction,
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
