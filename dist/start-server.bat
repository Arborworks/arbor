@echo off
rem Starts the official Minecraft server with the Arbor agent. Put this file, arbor-agent.jar and
rem arbor-bridge.jar in your server folder next to server.jar (the official one from minecraft.net).
rem Environment: JAVA_HOME (a Java 25), ARBOR_MEMORY (default 2G), ARBOR_MODS_DIR (default .\mods).
rem The Minecraft EULA is yours to read and accept: the game writes eula.txt on first start and
rem stops; open it, read https://aka.ms/MinecraftEULA and set eula=true yourself. This script never does.
setlocal
cd /d "%~dp0"
set "DIR=%~dp0"
if "%DIR:~-1%"=="\" set "DIR=%DIR:~0,-1%"

set "JAVA=java"
if defined JAVA_HOME set "JAVA=%JAVA_HOME%\bin\java.exe"
"%JAVA%" -version 2>"%TEMP%\arbor-java-version.txt"
if errorlevel 1 (
  echo Java was not found. Minecraft 26.x needs Java 25: install it from https://adoptium.net
  echo or set JAVA_HOME to it, then run this file again.
  pause
  exit /b 1
)
set "JVER="
for /f "tokens=3" %%v in ('findstr /i "version" "%TEMP%\arbor-java-version.txt"') do if not defined JVER set "JVER=%%~v"
del "%TEMP%\arbor-java-version.txt" >nul 2>nul
set "JMAJ="
for /f "delims=." %%m in ("%JVER%") do set "JMAJ=%%m"
if not defined JMAJ (
  echo Could not read the Java version.
  pause
  exit /b 1
)
if %JMAJ% LSS 25 (
  echo This is Java %JVER%. Arbor and Minecraft 26.x need Java 25 or newer.
  echo Install Java 25 from https://adoptium.net or point JAVA_HOME at it, then run this file again.
  pause
  exit /b 1
)

set "SERVER_JAR=%DIR%\server.jar"
if defined MC_SERVER_JAR set "SERVER_JAR=%MC_SERVER_JAR%"
set "MODS=%DIR%\mods"
if defined ARBOR_MODS_DIR set "MODS=%ARBOR_MODS_DIR%"
set "MEM=2G"
if defined ARBOR_MEMORY set "MEM=%ARBOR_MEMORY%"
if not exist "%DIR%\arbor-agent.jar" (
  echo Missing arbor-agent.jar: keep arbor-agent.jar and arbor-bridge.jar next to this file.
  pause
  exit /b 1
)
if not exist "%DIR%\arbor-bridge.jar" (
  echo Missing arbor-bridge.jar: keep arbor-agent.jar and arbor-bridge.jar next to this file.
  pause
  exit /b 1
)
if not exist "%SERVER_JAR%" (
  echo No server.jar at %SERVER_JAR%. Download the Minecraft 26.3 server jar from minecraft.net and put it
  echo next to this file. Arbor never ships or downloads game files.
  pause
  exit /b 1
)
if not exist "%MODS%" mkdir "%MODS%"
findstr /b /c:"eula=true" eula.txt >nul 2>nul
if errorlevel 1 (
  echo Note: eula.txt does not say eula=true yet. The first start will stop with a message;
  echo read https://aka.ms/MinecraftEULA, edit eula.txt yourself, then start again.
)

"%JAVA%" -Xmx%MEM% "-javaagent:%DIR%\arbor-agent.jar=%MODS%" -jar "%SERVER_JAR%" nogui %*
echo.
echo The server has stopped.
pause
