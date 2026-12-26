<#
.SYNOPSIS
One-time setup for Teras Windows Laptop Companion (Tailscale + TightVNC Loopback Service + teras_laptop_agent).
Run in an elevated (Administrator) PowerShell once for winget + TightVNC System Service setup.
#>
param(
    [string]$LaptopSecret = "",
    [string]$VncToken = "",
    [string]$ServerUrl = "https://your-server.your-tailnet.ts.net"
)

$ErrorActionPreference = "Stop"
$AgentDir = Split-Path -Parent $MyInvocation.MyCommand.Path

Write-Host "=== 1. Install Tailscale & TightVNC via winget ==="
winget install --id Tailscale.Tailscale --exact --accept-source-agreements --accept-package-agreements --silent
winget install --id GlavSoft.TightVNC --exact --accept-source-agreements --accept-package-agreements --silent

Write-Host "=== 2. Harden TightVNC (LoopbackOnly=1, System Service for Lock Screen) ==="
$tvnReg = "HKLM:\SOFTWARE\TightVNC\Server"
New-Item -Path $tvnReg -Force | Out-Null
New-ItemProperty -Path $tvnReg -Name "LoopbackOnly" -Value 1 -PropertyType DWord -Force | Out-Null
New-ItemProperty -Path $tvnReg -Name "AllowLoopback" -Value 1 -PropertyType DWord -Force | Out-Null
New-ItemProperty -Path $tvnReg -Name "UseVncAuthentication" -Value 0 -PropertyType DWord -Force | Out-Null
New-ItemProperty -Path $tvnReg -Name "AcceptRfbConnections" -Value 1 -PropertyType DWord -Force | Out-Null
New-ItemProperty -Path $tvnReg -Name "RfbPort" -Value 5900 -PropertyType DWord -Force | Out-Null
Restart-Service -Name "tvnserver" -ErrorAction SilentlyContinue

Write-Host "=== 3. Create Python venv & install aiohttp ==="
$py = (Get-Command py -ErrorAction SilentlyContinue).Source
if (-not $py) { $py = (Get-Command python -ErrorAction SilentlyContinue).Source }
if (-not $py) { throw "Python 3.11+ not found in PATH. Install Python first." }
if (-not (Test-Path "$AgentDir\.venv")) { & $py -m venv "$AgentDir\.venv" }
& "$AgentDir\.venv\Scripts\pip.exe" install -q aiohttp

Write-Host "=== 4. Ensure local .env exists (never commit) ==="
if ($LaptopSecret -and $VncToken) {
    @(
        "TERAS_SERVER_URL=$ServerUrl"
        "PP_LAPTOP_AGENT_SECRET=$LaptopSecret"
        "PP_LAPTOP_VNC_TOKEN=$VncToken"
        "TERAS_VNC_WS_HOST=127.0.0.1"
        "TERAS_VNC_WS_PORT=8790"
    ) | Set-Content -Path "$AgentDir\.env" -Encoding UTF8
} elseif (-not (Test-Path "$AgentDir\.env")) {
    throw "laptop-agent\.env not found; pass -LaptopSecret and -VncToken"
}

Write-Host "=== 5. Register auto-start Scheduled Task (user logon) ==="
$action = New-ScheduledTaskAction -Execute "$AgentDir\.venv\Scripts\pythonw.exe" -Argument "`"$AgentDir\teras_laptop_agent.py`"" -WorkingDirectory $AgentDir
$trigger = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME
$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -RestartCount 999 -RestartInterval (New-TimeSpan -Minutes 1)
Register-ScheduledTask -TaskName "TerasLaptopAgent" -Action $action -Trigger $trigger -Settings $settings -Force | Out-Null
Start-ScheduledTask -TaskName "TerasLaptopAgent"

Write-Host ""
Write-Host "=== NEXT STEP (1x Tailscale Login & Serve) ==="
Write-Host "1. Login Tailscale di tray icon kanan bawah."
Write-Host "2. Setelah connected, jalankan:"
Write-Host '   & "C:\Program Files\Tailscale\tailscale.exe" serve --bg --https=8790 http://127.0.0.1:8790'
