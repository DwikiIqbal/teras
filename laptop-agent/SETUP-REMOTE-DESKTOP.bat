@echo off
title Teras Remote Desktop - Setup Otomatis
set "BAT_PATH=%~f0"
set "PS_PATH=%~dp0install_laptop.ps1"

net session >nul 2>&1
if %errorlevel% equ 0 goto :is_admin

echo Meminta izin Administrator Windows...
powershell -NoProfile -Command "Start-Process -FilePath $env:BAT_PATH -Verb RunAs"
exit /b

:is_admin
powershell -NoProfile -ExecutionPolicy Bypass -Command "& $env:PS_PATH"
echo.
pause
