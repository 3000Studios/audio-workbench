@echo off
REM 3000 Studios Audio Workbench backend — one-command start on the Legion.
cd /d %~dp0
if "%WORKBENCH_TOOLS%"=="" set WORKBENCH_TOOLS=D:\Tools
python workbench_server.py
