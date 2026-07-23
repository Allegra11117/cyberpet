@echo off
chcp 65001 >nul
title CyberPet 启动器

cd /d "%~dp0"

echo ========================================
echo   CyberPet 一键启动器
echo   前端 Electron 桌宠 + 后端聊天服务
echo ========================================
echo.

:: 检查是否已有旧进程
taskkill /F /IM electron.exe >nul 2>&1
for /f "tokens=5" %%a in ('netstat -ano ^| findstr :5173 ^| findstr LISTENING') do taskkill /F /PID %%a >nul 2>&1
for /f "tokens=5" %%a in ('netstat -ano ^| findstr :8910 ^| findstr LISTENING') do taskkill /F /PID %%a >nul 2>&1

:: 启动后端
echo [1/3] 启动后端 Spring Boot（端口 8910）...
start "CyberPet-Backend" cmd /k "cd /d "%~dp0\backend" && call .\mvnw.cmd spring-boot:run -DskipTests"

:: 等待后端端口 8910 就绪
echo [等待] 等待后端服务就绪...
set COUNT=0
:wait_backend
timeout /t 2 /nobreak >nul
netstat -ano | findstr :8910 | findstr LISTENING >nul
if %errorlevel% equ 0 goto backend_ready
set /a COUNT+=1
if %COUNT% geq 60 (
    echo [错误] 后端启动超时（2分钟），请检查 CyberPet-Backend 窗口中的报错
    pause
    exit /b 1
)
goto wait_backend

:backend_ready
echo [就绪] 后端已启动：http://localhost:8910
echo.

:: 启动前端 Vite
echo [2/3] 启动前端 Vite 开发服务器...
start "CyberPet-Frontend-Vite" cmd /k "cd /d "%~dp0\frontend" && npm run dev"

:: 等待前端 5173 就绪
echo [等待] 等待前端 Vite 就绪...
set COUNT=0
:wait_frontend
timeout /t 1 /nobreak >nul
netstat -ano | findstr :5173 | findstr LISTENING >nul
if %errorlevel% equ 0 goto frontend_ready
set /a COUNT+=1
if %COUNT% geq 30 (
    echo [错误] 前端 Vite 启动超时，请检查 CyberPet-Frontend-Vite 窗口中的报错
    pause
    exit /b 1
)
goto wait_frontend

:frontend_ready
echo [就绪] 前端 Vite 已启动：http://localhost:5173
echo.

:: 启动 Electron
echo [3/3] 启动 Electron 桌面宠...
cd /d "%~dp0\frontend"
set NODE_ENV=dev
start "" npx electron . --dev

echo.
echo ========================================
echo   全部启动完成！桌面右下角查看桌宠~
echo   关闭此窗口不会影响已启动的程序
echo ========================================
pause
