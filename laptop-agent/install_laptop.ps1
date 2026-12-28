<#
.SYNOPSIS
One-click setup for Teras Windows Laptop Remote Desktop (Tailscale + TightVNC Loopback + teras_laptop_agent).
Works both interactively (double-click SETUP-REMOTE-DESKTOP.bat) and via CLI parameters.
#>
param(
    [string]$LaptopSecret = "",
    [string]$VncToken = "",
    [string]$ServerUrl = "",
    [switch]$NoPause
)

$ErrorActionPreference = "Stop"

# Auto-elevate to Administrator cleanly using -EncodedCommand (safe with spaces and parentheses like "(1)")
$isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) {
    Write-Host "Meminta izin Administrator Windows..." -ForegroundColor Yellow
    $self = $MyInvocation.MyCommand.Path.Replace("'", "''")
    $elevated = "try { & '$self' -NoPause } catch { Write-Host `$_.Exception.Message -ForegroundColor Red }; Write-Host ''; Read-Host 'Tekan ENTER untuk menutup jendela ini'"
    $enc = [Convert]::ToBase64String([Text.Encoding]::Unicode.GetBytes($elevated))
    Start-Process powershell.exe -Verb RunAs -ArgumentList '-NoProfile','-ExecutionPolicy','Bypass','-EncodedCommand',$enc
    exit 0
}

$AgentDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$EnvPath = Join-Path $AgentDir ".env"

Write-Host ""
Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host "  TERAS REMOTE DESKTOP - SETUP OTOMATIS WINDOWS (v1.1.0)  " -ForegroundColor Cyan
Write-Host "==========================================================" -ForegroundColor Cyan
Write-Host ""

# Read existing token if re-running after Tailscale login
if (-not $VncToken -and (Test-Path $EnvPath)) {
    foreach ($line in Get-Content $EnvPath) {
        if ($line -match '^PP_LAPTOP_VNC_TOKEN=(.+)$') { $VncToken = $Matches[1].Trim() }
    }
}

if (-not $VncToken) {
    Write-Host "Buat kata sandi / VNC Token rahasia untuk remote laptop ini." -ForegroundColor Yellow
    Write-Host "(Ketik bebas minimal 8 karakter, atau tekan ENTER untuk dibuatkan otomatis)" -ForegroundColor Gray
    $inputTok = Read-Host "VNC Token"
    if ([string]::IsNullOrWhiteSpace($inputTok)) {
        $bytes = New-Object byte[] 16
        [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
        $VncToken = [Convert]::ToBase64String($bytes).Replace('+','').Replace('/','').Replace('=','')
        Write-Host "Token otomatis dibuat: $VncToken" -ForegroundColor Green
    } else {
        $VncToken = $inputTok.Trim()
    }
}

Write-Host ""
Write-Host "[1/5] Memasang Tailscale & TightVNC (via winget)..." -ForegroundColor Cyan
winget install --id Tailscale.Tailscale --exact --accept-source-agreements --accept-package-agreements --silent | Out-Null
winget install --id GlavSoft.TightVNC --exact --accept-source-agreements --accept-package-agreements --silent | Out-Null

Write-Host "[2/5] Mengamankan TightVNC (Loopback 127.0.0.1 saja, aman dari publik)..." -ForegroundColor Cyan
$tvnReg = "HKLM:\SOFTWARE\TightVNC\Server"
New-Item -Path $tvnReg -Force | Out-Null
New-ItemProperty -Path $tvnReg -Name "LoopbackOnly" -Value 1 -PropertyType DWord -Force | Out-Null
New-ItemProperty -Path $tvnReg -Name "AllowLoopback" -Value 1 -PropertyType DWord -Force | Out-Null
New-ItemProperty -Path $tvnReg -Name "UseVncAuthentication" -Value 0 -PropertyType DWord -Force | Out-Null
New-ItemProperty -Path $tvnReg -Name "AcceptRfbConnections" -Value 1 -PropertyType DWord -Force | Out-Null
New-ItemProperty -Path $tvnReg -Name "RfbPort" -Value 5900 -PropertyType DWord -Force | Out-Null
New-ItemProperty -Path $tvnReg -Name "RemoveWallpaper" -Value 0 -PropertyType DWord -Force | Out-Null
Restart-Service -Name "tvnserver" -ErrorAction SilentlyContinue

Write-Host "[3/5] Menyiapkan Python & paket aiohttp..." -ForegroundColor Cyan
$py = (Get-Command py -ErrorAction SilentlyContinue).Source
if (-not $py) { $py = (Get-Command python -ErrorAction SilentlyContinue).Source }
if (-not $py) {
    Write-Host "Python belum terpasang, memasang Python 3.12 otomatis..." -ForegroundColor Yellow
    winget install --id Python.Python.3.12 --exact --accept-source-agreements --accept-package-agreements --silent | Out-Null
    $env:Path = [System.Environment]::GetEnvironmentVariable("Path","Machine") + ";" + [System.Environment]::GetEnvironmentVariable("Path","User")
    $py = (Get-Command py -ErrorAction SilentlyContinue).Source
    if (-not $py) { $py = (Get-Command python -ErrorAction SilentlyContinue).Source }
}
if (-not $py) { throw "Python belum terdeteksi. Tutup jendela ini lalu double-click SETUP-REMOTE-DESKTOP.bat sekali lagi." }
if (-not (Test-Path "$AgentDir\.venv")) { & $py -m venv "$AgentDir\.venv" }
& "$AgentDir\.venv\Scripts\pip.exe" install -q aiohttp

Write-Host "[4/5] Menyimpan konfigurasi lokal (.env)..." -ForegroundColor Cyan
@(
    "TERAS_SERVER_URL=$ServerUrl"
    "PP_LAPTOP_AGENT_SECRET=$LaptopSecret"
    "PP_LAPTOP_VNC_TOKEN=$VncToken"
    "TERAS_VNC_WS_HOST=127.0.0.1"
    "TERAS_VNC_WS_PORT=8790"
) | Set-Content -Path $EnvPath -Encoding UTF8

Write-Host "[5/5] Mendaftarkan layanan otomatis saat Windows menyala..." -ForegroundColor Cyan
$action = New-ScheduledTaskAction -Execute "$AgentDir\.venv\Scripts\pythonw.exe" -Argument "`"$AgentDir\teras_laptop_agent.py`"" -WorkingDirectory $AgentDir
$trigger = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME
$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -RestartCount 999 -RestartInterval (New-TimeSpan -Minutes 1)
Register-ScheduledTask -TaskName "TerasLaptopAgent" -Action $action -Trigger $trigger -Settings $settings -Force | Out-Null
Start-ScheduledTask -TaskName "TerasLaptopAgent"

# Check if Tailscale is already logged in; if yes, expose HTTPS 8790 visibly (so first-time Serve activation URL is shown!)
$tsExe = "C:\Program Files\Tailscale\tailscale.exe"
$dnsName = ""
if (Test-Path $tsExe) {
    try {
        $statusJson = & $tsExe status --json 2>$null | ConvertFrom-Json
        if ($statusJson -and $statusJson.BackendState -eq "Running" -and $statusJson.Self.DNSName) {
            $dnsName = $statusJson.Self.DNSName.TrimEnd('.')
            Write-Host ""
            Write-Host "[6/6] Mengaktifkan jalur HTTPS privat (Tailscale Serve)..." -ForegroundColor Cyan
            Write-Host "(Jika muncul link https://login.tailscale.com/f/serve?... di bawah, buka di browser lalu klik Enable — script akan lanjut otomatis)" -ForegroundColor Yellow
            & $tsExe serve --bg --https=8790 http://127.0.0.1:8790
        }
    } catch { }
}

Write-Host ""
Write-Host "==========================================================" -ForegroundColor Green
if ($dnsName) {
    Write-Host "  SELESAI! REMOTE DESKTOP LAPTOP SUDAH SIAP DIGUNAKAN!    " -ForegroundColor Green
    Write-Host "==========================================================" -ForegroundColor Green
    Write-Host ""
    Write-Host "Buka Teras di HP -> Pengaturan -> Remote Desktop Laptop (Langsung)" -ForegroundColor White
    Write-Host "Lalu masukkan 2 data berikut:" -ForegroundColor White
    Write-Host ""
    Write-Host "  URL WebSocket : wss://$dnsName`:8790/vnc" -ForegroundColor Yellow
    Write-Host "  VNC Token     : $VncToken" -ForegroundColor Yellow
    Write-Host ""
    Write-Host "(Simpan info ini; juga tersimpan di file .env di folder ini)" -ForegroundColor Gray
} else {
    Write-Host "  HAMPIR SELESAI! TINGGAL 1 LANGKAH LOGIN TAILSCALE       " -ForegroundColor Yellow
    Write-Host "==========================================================" -ForegroundColor Yellow
    Write-Host ""
    Write-Host "1. Buka aplikasi Tailscale di pojok kanan bawah (System Tray) lalu Login." -ForegroundColor White
    Write-Host "2. Setelah Tailscale tersambung, double-click SETUP-REMOTE-DESKTOP.bat" -ForegroundColor White
    Write-Host "   sekali lagi agar alamat wss:// otomatis muncul di sini!" -ForegroundColor White
    Write-Host ""
    Write-Host "  VNC Token kamu : $VncToken" -ForegroundColor Yellow
}
Write-Host "==========================================================" -ForegroundColor Green
Write-Host ""
if (-not $NoPause) {
    Read-Host "Tekan ENTER untuk menutup jendela ini"
}
