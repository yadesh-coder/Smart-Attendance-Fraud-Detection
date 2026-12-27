<#
.SYNOPSIS
  Stops ONLY the Smart Attendance processes started by start-local.ps1.
  Never terminates unrelated processes.
#>
param(
  [switch]$IncludeFrontend
)

$ErrorActionPreference = 'Continue'
$PidFile = Join-Path $env:TEMP 'smart-attendance-local-pids.json'

if (-not (Test-Path $PidFile)) {
  Write-Host "No tracked PID file found at $PidFile. Nothing stopped." -ForegroundColor Yellow
  exit 0
}

$data = Get-Content $PidFile -Raw | ConvertFrom-Json
$remaining = @{}

foreach ($prop in $data.PSObject.Properties) {
  $name = $prop.Name
  $pidVal = [int]$prop.Value
  if ($name -eq 'frontend' -and -not $IncludeFrontend) {
    $remaining[$name] = $pidVal
    Write-Host "PRESERVED $name (pid $pidVal)" -ForegroundColor Cyan
    continue
  }
  $proc = Get-Process -Id $pidVal -ErrorAction SilentlyContinue
  if ($proc) {
    & taskkill /F /T /PID $pidVal 2>$null | Out-Null
    Write-Host "STOPPED $name (pid $pidVal)" -ForegroundColor Green
  } else {
    Write-Host "ALREADY_STOPPED $name (pid $pidVal)" -ForegroundColor DarkGray
  }
}

if ($remaining.Count -gt 0) {
  $remaining | ConvertTo-Json | Set-Content $PidFile -Encoding UTF8
} else {
  Remove-Item $PidFile -Force -ErrorAction SilentlyContinue
}
