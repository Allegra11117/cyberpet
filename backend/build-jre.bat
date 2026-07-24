@echo off
chcp 65001 >nul
title 构建最小化 JRE 21 —— CyberPet 嵌入式运行时
setlocal enabledelayedexpansion

cd /d "%~dp0"
echo =============================================
echo   构建最小化 JRE 21 （jlink 裁剪）
echo =============================================
echo.

:: ======== 1. 查找 JDK 21 ========
set "JDK_BIN="

if defined JAVA_HOME (
    if exist "%JAVA_HOME%\bin\jlink.exe" (
        set "JDK_BIN=%JAVA_HOME%\bin"
    )
)

if not defined JDK_BIN (
    for /f "usebackq tokens=*" %%i in (`where jlink 2^>nul`) do (
        set "JDK_BIN=%%~dpi"
        goto :found_jdk
    )
)

:found_jdk
if defined JDK_BIN (
    echo [检测] JDK 路径: !JDK_BIN!
) else (
    echo [错误] 未找到 jlink.exe！
    echo   请确保已安装 JDK 21 并将 JAVA_HOME 指向 JDK 目录^（而非 JRE）。
    echo   或确保 jlink 在 PATH 中。
    pause
    exit /b 1
)

:: 检查版本
"!JDK_BIN!\java.exe" -version 2>&1 | findstr /C:"21." >nul
if errorlevel 1 (
    echo [警告] 当前 JDK 可能不是 Java 21，请检查版本。
    "!JDK_BIN!\java.exe" -version 2>&1
)

:: ======== 2. 检测目标 JAR 文件 ========
set "JAR_FILE=target\demo-0.0.1-SNAPSHOT.jar"
if not exist "%JAR_FILE%" (
    echo [错误] 未找到 Spring Boot JAR: %JAR_FILE%
    echo   请先在 backend 目录下执行 mvn package -DskipTests
    pause
    exit /b 1
)

echo [OK] 目标 JAR: %JAR_FILE%
echo.

:: ======== 3. 使用 jdeps 分析模块依赖 ========
set "JRE_OUTPUT=jre-minimal"
set "TEMP_DIR=%TEMP%\cyberpet-jdeps-%RANDOM%"

echo [步骤 1/2] jdeps 分析模块依赖...

:: 提取 JAR 以便 jdeps 读取 BOOT-INF 中的类
mkdir "%TEMP_DIR%" 2>nul
cd "%TEMP_DIR%"
"!JDK_BIN!\jar.exe" xf "%~dp0%JAR_FILE%" 2>nul
if not exist "BOOT-INF" (
    echo [错误] JAR 解压失败
    rmdir /s /q "%TEMP_DIR%" 2>nul
    pause
    exit /b 1
)

:: 构建 classpath：BOOT-INF/classes + BOOT-INF/lib/*.jar
set "CP=BOOT-INF\classes"
if exist "BOOT-INF\lib" (
    for %%f in (BOOT-INF\lib\*.jar) do set "CP=!CP!;%%f"
)

:: 运行 jdeps 分析
set "MODULE_DEPS="
for /f "usebackq delims=" %%m in (`"!JDK_BIN!\jdeps.exe" --ignore-missing-deps --multi-release 21 --print-module-deps --class-path "!CP!" BOOT-INF\classes 2^>nul`) do (
    set "MODULE_DEPS=%%m"
)

:: 加回 Spring Boot 必需的模块（jdeps 可能漏掉）
set "MODULE_DEPS=!MODULE_DEPS!,java.instrument"

cd /d "%~dp0"
rmdir /s /q "%TEMP_DIR%" 2>nul

if "!MODULE_DEPS!"=="" (
    echo [警告] jdeps 未能检测到模块依赖，使用预定义模块列表
    set "MODULE_DEPS=java.base,java.instrument,java.logging,java.management,java.naming,java.net.http,java.security.jgss,java.sql,java.xml,jdk.crypto.ec,jdk.unsupported"
)

echo [结果] 需要模块: !MODULE_DEPS!
echo.

:: ======== 4. 运行 jlink 裁剪 JRE ========
echo [步骤 2/2] jlink 裁剪 JRE...

if exist "%JRE_OUTPUT%" (
    echo [清理] 删除旧的 JRE 目录...
    rmdir /s /q "%JRE_OUTPUT%" 2>nul
)

"!JDK_BIN!\jlink.exe" ^
    --no-header-files ^
    --no-man-pages ^
    --strip-debug ^
    --compress=2 ^
    --add-modules !MODULE_DEPS! ^
    --output "%JRE_OUTPUT%"

if errorlevel 1 (
    echo [错误] jlink 裁剪失败！
    pause
    exit /b 1
)

echo.
echo =============================================
echo   构建完成！
echo   JRE 路径: %CD%\%JRE_OUTPUT%
echo =============================================

:: 显示裁剪后大小
for /f "usebackq" %%s in (`powershell -Command "('{0:N2} MB' -f ((Get-ChildItem -Path '%JRE_OUTPUT%' -Recurse | Measure-Object -Property Length -Sum).Sum / 1MB))"`) do (
    echo   大小: %%s
)

echo.
echo 现在可运行 electron-builder 打包，内置 JRE 将自动包含。
pause
