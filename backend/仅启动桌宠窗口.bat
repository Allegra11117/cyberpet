@echo off
chcp 65001 >nul
cd /d "%~dp0"
echo 正在编译...
call .\mvnw.cmd compile -q -DskipTests
if %errorlevel% neq 0 (
    echo 编译失败！
    pause
    exit /b
)
echo 正在启动桌宠窗口（仅前端UI）...
echo.
echo 注意：聊天功能需要后端运行。请先运行"启动桌宠.bat"启动后端。
echo.
call .\mvnw.cmd exec:java -Dexec.mainClass=com.cyberpet.desktop.CyberPetDesktop -DskipTests
pause
