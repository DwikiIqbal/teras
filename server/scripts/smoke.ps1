param(
    [Parameter(Mandatory = $true)][string]$BaseUrl,
    [Parameter(Mandatory = $true)][string]$Token
)

$url = $BaseUrl.TrimEnd('/') + '/v1/health'
try {
    $r = Invoke-RestMethod -Uri $url -Headers @{ Authorization = "Bearer $Token" } -TimeoutSec 20
} catch {
    Write-Host "GAGAL: $($_.Exception.Message)"
    exit 1
}
if ($r.status -eq 'ok') {
    Write-Host "OK: server versi $($r.version)"
    exit 0
}
Write-Host "GAGAL: status = $($r.status)"
exit 1
