@echo off
powershell.exe -NoProfile -File "%~dp0Start-Mero.ps1" %*
if errorlevel 1 pause
