const { contextBridge, ipcRenderer } = require('electron')

// 通过 contextBridge 安全地暴露 IPC 方法到渲染进程
contextBridge.exposeInMainWorld('electronAPI', {
  getWindowPosition: () => ipcRenderer.sendSync('get-window-position'),
  setWindowPosition: (x, y) => ipcRenderer.send('set-window-position', x, y),
  resizePetWindow: (w, h) => ipcRenderer.send('resize-pet-window', w, h),
  setIgnoreMouse: (ignore) => ipcRenderer.send('set-ignore-mouse', ignore),
  closeWindow: () => ipcRenderer.send('close-window'),
  hideSettingsWindow: () => ipcRenderer.send('hide-settings-window'),
  getShortcut: () => ipcRenderer.sendSync('get-shortcut'),
  setShortcut: (shortcut) => ipcRenderer.send('set-shortcut', shortcut),
  convUpdate: (msgs) => ipcRenderer.send('conv-update', msgs),
  getConversation: () => ipcRenderer.sendSync('get-conversation'),
  openSettingsWindow: () => ipcRenderer.send('open-settings-window'),
  profileUpdate: (data) => ipcRenderer.send('profile-update', data),
  captureScreen: () => ipcRenderer.invoke('capture-screen'),
  setCursorTracking: (enabled) => ipcRenderer.invoke('set-cursor-tracking', !!enabled),
  onCursorPos: (callback) => {
    const listener = (_event, data) => callback(data)
    ipcRenderer.on('cursor-pos', listener)
    // 返回取消订阅函数，方便组件 onBeforeUnmount 调用
    return () => ipcRenderer.removeListener('cursor-pos', listener)
  },
  onToggleRecording: (callback) => ipcRenderer.on('toggle-recording', callback),
  onConvUpdate: (callback) => ipcRenderer.on('conv-update', (_event, msgs) => callback(msgs)),
  onProfileUpdate: (callback) => ipcRenderer.on('profile-update', (_event, data) => callback(data)),
})
