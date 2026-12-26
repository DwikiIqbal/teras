@echo off
title Teras Remote Desktop - Setup Otomatis
:: Auto-request Administrator privileges if double-clicked normally
net session >nul 2>&1
if %errorlevel% neq 0 (
    echo Meminta izin Administrator Windows...
    powershell -NoProfile -Command "Start-Process -FilePath '%~f0' -Verb RunAs"
    exit /b
)

powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0install_laptop.ps1"
echo.
pause
