// Electron 的核心 API、文件系统和路径模块是应用的基础设施
const { app, BrowserWindow, ipcMain, globalShortcut, Tray, Menu, nativeImage, screen, desktopCapturer } = require("electron")
const fs = require("fs")
const path = require("path")
const { spawn } = require("child_process")

// 配置文件路径：用户数据目录下的 cyberpet-config.json
const configPath = path.join(app.getPath("userData"), "cyberpet-config.json")

// 读取配置文件，解析失败时返回空对象
function loadConfig() {
  try { return JSON.parse(fs.readFileSync(configPath, "utf8")) } catch { return {} }
}

// 将配置对象序列化为 JSON 并写入文件
function saveConfig(cfg) { fs.writeFileSync(configPath, JSON.stringify(cfg, null, 2)) }

// 共享对话数据存储（宠物窗口写入，设置窗口读取）
let conversation = []

// 全局窗口和组件引用：主窗口、设置窗口、托盘、当前快捷键
let mainWin = null, settingsWin = null, tray = null, currentShortcut = null

// 判断是否为开发模式：通过环境变量 NODE_ENV 或命令行参数 --dev
const isDev = process.env.NODE_ENV === "dev" || process.argv.includes("--dev")

// 后端子进程引用（生产模式下自动启动内置 JRE + JAR）
let backendProcess = null
const BACKEND_PORT = 8910

/**
 * 解析内置 JRE 和 JAR 的路径。
 *
 * 生产模式（electron-builder 打包后）：
 *   process.resourcesPath 指向 resources/ 目录
 *   extraResources 中的文件在 resources/backend/ 下
 * 开发模式：
 *   使用项目根目录的相对路径
 */
function getBackendPaths() {
  if (isDev) {
    return {
      java: "java",  // 依赖系统已安装的 Java
      jar: path.join(__dirname, "..", "..", "backend", "target", "demo-0.0.1-SNAPSHOT.jar"),
      cwd: path.join(__dirname, "..", "..", "backend")
    }
  }
  // 生产模式：extraResources 解压到 resources/
  const resourcesPath = process.resourcesPath
  const backendDir = path.join(resourcesPath, "backend")
  return {
    java: path.join(backendDir, "jre", "bin", "java.exe"),
    jar: path.join(backendDir, "app.jar"),
    cwd: backendDir
  }
}

/**
 * 启动 Spring Boot 后端（生产模式自动启动，开发模式提示手动启动）。
 *
 * 生产模式直接使用内置 JRE 运行 JAR，stdout/stderr 静默重定向。
 * 开发模式跳过启动，仅打印提示。
 */
function startBackend() {
  const { java, jar, cwd } = getBackendPaths()

  if (isDev) {
    console.log("[Backend] 开发模式 — 请手动启动后端（start-all.bat）")
    return
  }

  // 检查 JAR 和 JRE 是否存在
  if (!fs.existsSync(jar)) {
    console.error("[Backend] JAR 文件缺失:", jar)
    return
  }
  if (!fs.existsSync(java)) {
    console.error("[Backend] JRE 缺失:", java)
    return
  }

  console.log("[Backend] 启动 Spring Boot...")
  console.log("  JRE :", java)
  console.log("  JAR :", jar)

  try {
    backendProcess = spawn(java, [
      "-jar", jar,
      `--server.port=${BACKEND_PORT}`,
      "-Dserver.port=8910"
    ], {
      cwd: cwd,
      stdio: "pipe",
      detached: false,
      windowsHide: true
    })

    backendProcess.stdout.on("data", () => {
      // 生产模式静默，stdout 包含 Spring Boot banner / 日志，仅在需要时查看
    })

    backendProcess.stderr.on("data", (data) => {
      const msg = data.toString()
      if (msg.includes("ERROR") || msg.includes("Exception")) {
        console.error("[Backend]", msg.trim())
      }
    })

    backendProcess.on("error", (err) => {
      console.error("[Backend] 启动失败:", err.message)
    })

    backendProcess.on("exit", (code, signal) => {
      console.log(`[Backend] 进程退出 (code=${code}, signal=${signal})`)
      backendProcess = null
    })
  } catch (e) {
    console.error("[Backend] 启动异常:", e.message)
  }
}

/**
 * 轮询等待后端端口就绪。
 *
 * @returns {Promise<boolean>} 在超时（30s）内端口就绪返回 true，否则 false
 */
function waitForBackend() {
  return new Promise((resolve) => {
    const startTime = Date.now()
    const MAX_WAIT = 30000   // 30 秒超时
    const INTERVAL = 500

    const check = () => {
      const net = require("net")
      const sock = new net.Socket()
      sock.setTimeout(500)
      sock.connect(BACKEND_PORT, "127.0.0.1", () => {
        sock.destroy()
        console.log("[Backend] 后端已就绪 (port 8910)")
        resolve(true)
      })
      sock.on("error", () => {
        sock.destroy()
        if (Date.now() - startTime > MAX_WAIT) {
          console.error("[Backend] 启动超时，继续运行（可能需要手动刷新）")
          resolve(false)
        } else {
          setTimeout(check, INTERVAL)
        }
      })
    }
    check()
  })
}

/**
 * 清理后端子进程。
 */
function stopBackend() {
  if (backendProcess) {
    console.log("[Backend] 正在关闭...")
    try {
      backendProcess.kill("SIGTERM")
      // 如果 5 秒内未退出，强制结束
      setTimeout(() => {
        if (backendProcess) {
          try { backendProcess.kill("SIGKILL") } catch {}
        }
      }, 5000)
    } catch (e) {
      console.error("[Backend] 关闭失败:", e.message)
    }
    backendProcess = null
  }
}

// 注册全局快捷键：先注销旧快捷键，再注册新快捷键
// 触发时向主窗口发送 toggle-recording 消息
function registerShortcut(shortcut) {
  if (currentShortcut) globalShortcut.unregister(currentShortcut)
  try {
    globalShortcut.register(shortcut, () => {
      if (mainWin) mainWin.webContents.send("toggle-recording")
    })
    currentShortcut = shortcut
    console.log("Shortcut registered:", shortcut)
  } catch (e) {
    console.error("Failed to register shortcut:", shortcut, e.message)
  }
}

// 加载页面：开发模式使用本地服务器，生产模式加载打包后的文件
// hash 参数用于路由跳转（如 #settings）
function loadPage(win, hash) {
  const url = isDev ? "http://localhost:5173" : `file://${path.join(__dirname, "..", "dist", "index.html")}`
  win.loadURL(url + (hash || ""))
}

// 打开设置窗口：如果窗口已存在则显示并聚焦，否则创建新窗口
function openSettings() {
  if (settingsWin && !settingsWin.isDestroyed()) {
    settingsWin.show()
    settingsWin.focus()
    return
  }
  settingsWin = new BrowserWindow({
    width: 420, height: 580,
    frame: false,
    autoHideMenuBar: true,
    webPreferences: { preload: path.join(__dirname, "preload.cjs") }
  })
  settingsWin.setMenu(null)
  settingsWin.setBackgroundColor("#1a1a2e")
  loadPage(settingsWin, "#settings")
  // close 事件时阻止关闭，改为隐藏窗口（保持单例）
  settingsWin.on("close", (e) => {
    e.preventDefault()
    settingsWin.hide()
  })
  settingsWin.on("closed", () => {
    settingsWin = null
  })
}

// 创建系统托盘图标：加载图标、设置右键菜单、双击打开设置
function createTray() {
  const iconPath = path.join(__dirname, "tray-icon.png")
  const icon = nativeImage.createFromPath(iconPath)
  tray = new Tray(icon.resize({ width: 16, height: 16 }))
  const menu = Menu.buildFromTemplate([
    { label: "打开设置", click: openSettings },
    { type: "separator" },
    { label: "退出", click: () => { app.quit() } }
  ])
  tray.setContextMenu(menu)
  tray.setToolTip("CyberPet")
  tray.on("double-click", openSettings)
}

// 创建主窗口（宠物窗口）：透明无边框、置顶、不显示任务栏
function createWindow() {
  // 窗口紧贴内容（零透明边距），初始位置在屏幕右下角
  const display = screen.getPrimaryDisplay()
  const { width: screenW, height: screenH } = display.workAreaSize
  // 初始只显示宠物：画布 600x800 = 窗口 600x800
  const winW = 600
  const winH = 800

  mainWin = new BrowserWindow({
    x: screenW - winW, y: screenH - winH,
    width: winW, height: winH,
    transparent: true, frame: false, thickFrame: false,
    alwaysOnTop: true, resizable: false,
    skipTaskbar: true, title: "",
    focusable: true,
    acceptFirstMouse: true,
    hasShadow: false,
    backgroundColor: "#00000000",
    webPreferences: {
      preload: path.join(__dirname, "preload.cjs"),
      autoplayPolicy: "no-user-gesture-required"
    }
  })

  // 加载主页面
  loadPage(mainWin, "")

  // 开发模式打开 DevTools 方便调试
  if (isDev) mainWin.webContents.openDevTools({ mode: 'detach' })

  // 设置窗口始终置顶（screen-saver 级别最高）、多桌面可见、透明背景
  mainWin.setAlwaysOnTop(true, "screen-saver")
  mainWin.setVisibleOnAllWorkspaces(true)
  mainWin.setBackgroundColor("#00000000")
  mainWin.setMenu(null)

  // 透明区域点击穿透：默认忽略鼠标事件，避免 600x800 的透明窗口遮挡下层软件。
  // forward:true 表示忽略时仍把 mousemove 转发给渲染进程，
  // 渲染进程检测到悬停在宠物/聊天面板上时再通过 set-ignore-mouse 切回接收事件。
  mainWin.setIgnoreMouseEvents(true, { forward: true })

  // Windows 平台下窗口事件处理：保持透明背景
  mainWin.on("focus", () => {
    if (process.platform === "win32") {
      mainWin.setBackgroundColor("#00000000")
    }
  })
  mainWin.on("blur", () => {
    if (process.platform === "win32") {
      mainWin.setBackgroundColor("#00000000")
    }
  })
  mainWin.on("show", () => {
    if (process.platform === "win32") {
      mainWin.setBackgroundColor("#00000000")
    }
  })
  mainWin.on("resize", () => {
    if (process.platform === "win32") {
      mainWin.setBackgroundColor("#00000000")
    }
  })
  // 阻止页面标题更新（保持空标题）
  mainWin.on("page-title-updated", (e) => e.preventDefault())

  // 加载保存的快捷键配置，默认为 Ctrl+Alt+L
  const cfg = loadConfig()
  const sc = cfg.shortcut || "Ctrl+Alt+L"
  registerShortcut(sc)

  // 创建系统托盘
  createTray()
}

// 允许音频在非用户手势下自动播放（云端 TTS 在 fetch 回调中 play）
app.commandLine.appendSwitch('autoplay-policy', 'no-user-gesture-required')

// 应用就绪后：启动后端 → 等待就绪 → 创建主窗口
app.whenReady().then(async () => {
  startBackend()
  if (!isDev) {
    await waitForBackend()
  }
  createWindow()
  // 眼神追踪功能已被"晃腿"功能替代，不再自动启动鼠标轮询
  // startCursorTracking()
})

// IPC 事件：关闭应用
ipcMain.on("close-window", () => { globalShortcut.unregisterAll(); app.quit() })

// IPC 事件：隐藏设置窗口
ipcMain.on("hide-settings-window", () => {
  if (settingsWin && !settingsWin.isDestroyed()) {
    settingsWin.hide()
  }
})

// IPC 事件：切换鼠标穿透（渲染进程根据悬停位置动态切换）
ipcMain.on("set-ignore-mouse", (event, ignore) => {
  const win = BrowserWindow.fromWebContents(event.sender)
  if (win) win.setIgnoreMouseEvents(!!ignore, { forward: true })
})

// IPC 事件：调整宠物窗口大小
ipcMain.on("resize-pet-window", (event, w, h) => {
  const win = BrowserWindow.fromWebContents(event.sender)
  if (win) win.setBounds({ width: w, height: h })
})

// IPC 事件：获取窗口位置（同步返回 [x, y]）
ipcMain.on("get-window-position", (event) => {
  const win = BrowserWindow.fromWebContents(event.sender)
  if (win) event.returnValue = win.getPosition()
  else event.returnValue = [0, 0]
})

// IPC 事件：设置窗口绝对位置
ipcMain.on("set-window-position", (event, x, y) => {
  const win = BrowserWindow.fromWebContents(event.sender)
  if (win) win.setBounds({ x: Math.round(x), y: Math.round(y) })
})

// 快捷键相关 IPC
ipcMain.on("get-shortcut", (event) => {
  const cfg = loadConfig()
  event.returnValue = cfg.shortcut || "Ctrl+Alt+L"
})

ipcMain.on("set-shortcut", (event, newShortcut) => {
  const cfg = loadConfig()
  cfg.shortcut = newShortcut
  saveConfig(cfg)
  registerShortcut(newShortcut)
})

// 对话数据 IPC - 转发给另一个窗口（不发给发送方，避免循环）
ipcMain.on("conv-update", (event, msgs) => {
  conversation = msgs
  const sender = event.sender
  if (settingsWin && !settingsWin.isDestroyed() && settingsWin.webContents !== sender) {
    settingsWin.webContents.send("conv-update", conversation)
  }
  if (mainWin && !mainWin.isDestroyed() && mainWin.webContents !== sender) {
    mainWin.webContents.send("conv-update", conversation)
  }
})

// IPC 事件：获取对话数据（同步返回，供 sendSync 使用）
ipcMain.on("get-conversation", (event) => {
  event.returnValue = conversation
})

// IPC 事件：打开设置窗口（聊天窗口点击头像触发）
ipcMain.on("open-settings-window", () => {
  openSettings()
})

// 用户资料更新广播：在桌宠窗口与设置窗口之间同步
ipcMain.on("profile-update", (event, data) => {
  const sender = event.sender
  if (mainWin && !mainWin.isDestroyed() && mainWin.webContents !== sender) {
    mainWin.webContents.send("profile-update", data)
  }
  if (settingsWin && !settingsWin.isDestroyed() && settingsWin.webContents !== sender) {
    settingsWin.webContents.send("profile-update", data)
  }
})

// 屏幕截图：返回主屏 PNG 的 base64（不带 data: 前缀），供桌宠"看一眼屏幕"
// 注意：调用方需将结果拼成 data:image/png;base64,... 才能直接当 img src 用
ipcMain.handle("capture-screen", async () => {
  try {
    // 取主屏尺寸作为缩略图大小上限，避免传输过大图片
    const primaryDisplay = screen.getPrimaryDisplay()
    const { width, height } = primaryDisplay.size
    // 限制最大宽度 1280，等比缩放，降低视觉模型 token 消耗
    const maxW = 1280
    const thumbW = Math.min(width, maxW)
    const thumbH = Math.round((thumbW / width) * height)

    const sources = await desktopCapturer.getSources({
      types: ["screen"],
      thumbnailSize: { width: thumbW, height: thumbH },
      fetchWindowIcons: false,
    })
    if (!sources || sources.length === 0) {
      return { ok: false, error: "未找到可截取的屏幕" }
    }
    // 取第一个屏幕（通常是主屏）
    const pngBuffer = sources[0].thumbnail.toPNG()
    return { ok: true, base64: pngBuffer.toString("base64"), width: thumbW, height: thumbH }
  } catch (e) {
    console.error("[capture-screen] 截屏失败:", e)
    return { ok: false, error: String(e && e.message ? e.message : e) }
  }
})

// ============================================================
// 全局鼠标位置追踪（眼神跟随）
// ============================================================
// 注：眼神追踪功能已被"晃腿"功能替代（保留代码以备未来重新启用）
// 用 setInterval 轮询 screen.getCursorScreenPoint()，
// 把 {鼠标屏幕坐标, 桌宠主窗口当前坐标和大小} 推给渲染进程，
// 渲染进程转换为本地坐标后调用 Live2D lookAt()。
let cursorTrackingTimer = null
const CURSOR_TRACKING_INTERVAL = 33  // ~30fps，眼神平滑跟随足够

function pushCursorPos() {
  if (!mainWin || mainWin.isDestroyed()) return
  try {
    const pt = screen.getCursorScreenPoint()
    const b = mainWin.getBounds()
    mainWin.webContents.send("cursor-pos", {
      cursorX: pt.x,
      cursorY: pt.y,
      winX: b.x,
      winY: b.y,
      winW: b.width,
      winH: b.height,
    })
  } catch {
    /* ignore */
  }
}

function startCursorTracking() {
  if (cursorTrackingTimer) return
  cursorTrackingTimer = setInterval(pushCursorPos, CURSOR_TRACKING_INTERVAL)
}

function stopCursorTracking() {
  if (cursorTrackingTimer) {
    clearInterval(cursorTrackingTimer)
    cursorTrackingTimer = null
  }
}

// 渲染进程开关眼神追踪（保留 IPC 接口以备未来重新启用）
ipcMain.handle("set-cursor-tracking", (event, enabled) => {
  if (enabled) startCursorTracking()
  else stopCursorTracking()
  return !!enabled
})

// 应用退出前：注销全局快捷键 + 关闭后端子进程
app.on("will-quit", () => {
  globalShortcut.unregisterAll()
  stopBackend()
})

// 所有窗口关闭时退出应用（macOS 除外，保持后台运行）
app.on("window-all-closed", () => { if (process.platform !== "darwin") app.quit() })

// 即将退出前确保后端子进程被清理（覆盖所有退出路径）
app.on("before-quit", () => {
  stopBackend()
})