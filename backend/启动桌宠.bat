@echo off
chcp 65001 >nul
cd /d "%~dp0"
echo ========================================
echo   🖥️ 启动后端服务（端口 8910）...
echo ========================================
echo.
echo 正在编译并启动 Spring Boot 后端...
echo.
call .\mvnw.cmd spring-boot:run -DskipTests
pause
