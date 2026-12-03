@echo off
rem pokeserver: update mods + datapack from GitHub, then start the server.
cd /d "%~dp0"
set PACK=https://raw.githubusercontent.com/leonwater/cobblemon-server/main/pack/pack.toml
for /d %%d in (jdk*) do set JAVA=%%d\bin\java.exe
for %%f in (fabric-server-*.jar) do set SERVER=%%f
if not defined JAVA (echo [ERROR] jdk folder not found. See README. & pause & exit /b 1)
if not defined SERVER (echo [ERROR] fabric-server jar not found. See README. & pause & exit /b 1)
rem Safe default: only this PC can connect. Edit server.properties later to invite friends.
if not exist server.properties echo server-ip=127.0.0.1> server.properties
"%JAVA%" -jar packwiz-installer-bootstrap.jar -g -s server %PACK%
if errorlevel 1 (echo [ERROR] Update failed. Server not started. & pause & exit /b 1)
rem Keep this PC awake while the server runs (idle sleep stopped the server and playit, kicking everyone). Screen may still turn off.
start "" /min powershell -NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -Command "$k=Add-Type -Name P -Namespace W -PassThru -MemberDefinition '[DllImport(\"kernel32.dll\")] public static extern uint SetThreadExecutionState(uint f);'; $k::SetThreadExecutionState(0x80000001) | Out-Null; Start-Sleep 90; while (Get-CimInstance Win32_Process -Filter \"Name='java.exe'\" | Where-Object { $_.CommandLine -like '*fabric-server*' }) { Start-Sleep 30 }"
"%JAVA%" -Xmx8G -jar "%SERVER%" nogui
rem /reset (full wipe) leaves this file: start again right away with a new world
if exist pokeserver-wipe.txt "%~f0"
pause
