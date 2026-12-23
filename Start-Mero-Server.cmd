@echo off
powershell.exe -NoProfile -File "%~dp0Start-Mero.ps1" -Server %*
if errorlevel 1 pause
