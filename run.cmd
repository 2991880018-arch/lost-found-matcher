@echo off
chcp 65001 >nul
setlocal

if exist "D:\Android\jdk-21\bin\java.exe" (
    set "JAVA=D:\Android\jdk-21\bin\java.exe"
) else if exist "D:\Android\jdk-17\bin\java.exe" (
    set "JAVA=D:\Android\jdk-17\bin\java.exe"
) else (
    set "JAVA=java"
)

if not exist "target\classes\com\lsh\lostfound\Main.class" (
    echo [编译] 正在使用 Maven 编译工程...
    call mvn -q compile
    if errorlevel 1 (
        echo [错误] Maven 编译失败，请检查 JDK 与 Maven 配置。
        exit /b 1
    )
)

if not exist "target\cp.txt" (
    echo [依赖] 正在生成运行期 Classpath...
    call mvn -q dependency:build-classpath "-Dmdep.outputFile=target\cp.txt"
    if errorlevel 1 (
        echo [错误] 生成 Classpath 失败。
        exit /b 1
    )
)

set /p CP=<target\cp.txt
"%JAVA%" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp "target\classes;%CP%" com.lsh.lostfound.Main %*
endlocal
