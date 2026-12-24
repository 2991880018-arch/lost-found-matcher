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

set "MVN_ARGS=-q"
if exist "D:\tools\maven-settings.xml" (
    set "MVN_ARGS=-q -s D:\tools\maven-settings.xml"
)

if not exist "target\classes\com\lsh\lostfound\Main.class" (
    echo [BUILD] Compiling project with Maven...
    call mvn %MVN_ARGS% compile
    if errorlevel 1 (
        echo [ERROR] Maven compile failed.
        exit /b 1
    )
)

if not exist "target\cp.txt" (
    echo [DEPS] Building runtime classpath...
    call mvn %MVN_ARGS% dependency:build-classpath "-Dmdep.outputFile=target\cp.txt"
    if errorlevel 1 (
        echo [ERROR] Failed to build classpath.
        exit /b 1
    )
)

set /p CP=<target\cp.txt
"%JAVA%" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp "target\classes;%CP%" com.lsh.lostfound.Main %*
endlocal
