@echo off
cd /d "%~dp0"
chcp 65001 >nul
set "JAVA_CMD=java"
if exist "C:\Program Files\Java\jdk-25\bin\java.exe" set "JAVA_CMD=C:\Program Files\Java\jdk-25\bin\java.exe"
if defined JAVA_HOME set "JAVA_CMD=%JAVA_HOME%\bin\java.exe"
"%JAVA_CMD%" -cp "target/classes;target/dependency/*" Main --gui
if errorlevel 1 pause
