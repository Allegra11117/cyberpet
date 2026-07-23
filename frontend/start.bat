@echo off
chcp 65001 >nul
title 启动桌宠

echo ========================================
echo   CyberPet 桌宠启动中...
echo ========================================
echo.

:: ---- 进入 .bat 所在目录 ----
cd /d "%~dp0"

:: ---- 检查 npm 和依赖 ----
where npm >nul 2>&1
if %errorlevel% neq 0 (
    echo [错误] 找不到 npm，请确认 Node.js 已安装并添加到 PATH
    pause
    exit /b 1
)

if not exist "node_modules" (
    echo [安装] 检测到缺少 node_modules，正在执行 npm install...
    call npm install
    if %errorlevel% neq 0 (
        echo [错误] npm install 失败
        pause
        exit /b 1
    )
)

:: ---- 清理残留进程 ----
echo [清理] 关闭残留进程...
taskkill /F /IM electron.exe >nul 2>&1
for /f "tokens=5" %%a in ('netstat -ano ^| findstr :5173 ^| findstr LISTENING') do (
    echo [清理] 关闭端口 5173 进程 PID=%%a
    taskkill /F /PID %%a >nul 2>&1
)
echo.

:: ---- 启动 Vite 开发服务器（可见窗口，方便看报错） ----
echo [1/2] 启动 Vite 前端服务器...
start "Vite-Dev" cmd /k "cd /d "%~dp0" && npm run dev"

:: 等待 Vite 就绪（轮询端口 5173，最多等 30 秒）
echo [等待] 等待 Vite 就绪...
set COUNT=0
:wait_loop
timeout /t 1 /nobreak >nul
netstat -ano | findstr :5173 | findstr LISTENING >nul
if %errorlevel% equ 0 goto vite_ready
set /a COUNT+=1
if %COUNT% geq 30 (
    echo.
    echo [错误] Vite 启动超时（30秒）。
    echo        请检查上方弹出的 Vite-Dev 窗口里的红色报错信息。
    pause
    exit /b 1
)
goto wait_loop

:vite_ready
echo [就绪] Vite 已启动：http://localhost:5173
echo.

:: ---- 启动 Electron 桌宠 ----
echo [2/2] 启动 Electron 桌宠窗口...
set NODE_ENV=dev
npx electron . --dev

echo.
echo [已退出] Electron 已关闭。按任意键关闭此窗口...
pause >nul
