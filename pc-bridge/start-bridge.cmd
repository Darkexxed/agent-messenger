@echo off
setlocal
cd /d "%~dp0"
set AGENTMESSENGER_PORT=8766
node server.mjs
pause
