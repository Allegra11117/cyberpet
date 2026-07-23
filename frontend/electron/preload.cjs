const { contextBridge, ipcRenderer } = require('electron')

// 通过 contextBridge 安全地暴露 IPC 方法到渲染进程
contextBridge.exposeInMainWorld('electronAPI', {
  getWindowPosition: () => ipcRenderer.sendSync('get-window-position'),
  setWindowPosition: (x, y) => ipcRenderer.send('set-window-position', x, y),
  resizePetWindow: (w, h) => ipcRenderer.send('resize-pet-window', w, h),
  closeWindow: () => ipcRenderer.send('close-window'),
  hideSettingsWindow: () => ipcRenderer.send('hide-settings-window'),
  getShortcut: () => ipcRenderer.sendSync('get-shortcut'),
  setShortcut: (shortcut) => ipcRenderer.send('set-shortcut', shortcut),
  convUpdate: (msgs) => ipcRenderer.send('conv-update', msgs),
  getConversation: () => ipcRenderer.sendSync('get-conversation'),
  onToggleRecording: (callback) => ipcRenderer.on('toggle-recording', callback),
  onConvUpdate: (callback) => ipcRenderer.on('conv-update', (_event, msgs) => callback(msgs)),
})
