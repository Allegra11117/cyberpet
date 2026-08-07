@echo off
chcp 65001 >nul
title CyberPet 后端服务

cd /d "%~dp0"

echo ========================================
echo   CyberPet 后端启动脚本
echo   端口: 8910
echo ========================================
echo.

:: 关闭已有 8910 进程
for /f "tokens=5" %%a in ('netstat -ano ^| findstr :8910 ^| findstr LISTENING') do taskkill /F /PID %%a >nul 2>&1

:: 启动 Spring Boot
start "CyberPet-Backend" cmd /k "cd /d "%~dp0" && call .\mvnw.cmd spring-boot:run -DskipTests"

echo [等待] 等待后端服务就绪...
set COUNT=0
:wait_backend
timeout /t 2 /nobreak >nul
netstat -ano | findstr :8910 | findstr LISTENING >nul
if %errorlevel% equ 0 goto backend_ready
set /a COUNT+=1
if %COUNT% geq 60 (
    echo [错误] 后端启动超时，请查看 CyberPet-Backend 窗口中的报错
    pause
    exit /b 1
)
goto wait_backend

:backend_ready
echo [就绪] 后端已启动：http://localhost:8910
echo.
echo 可按回车关闭本窗口（后端窗口会保留）
pause
