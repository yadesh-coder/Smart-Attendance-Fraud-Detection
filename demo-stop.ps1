<#
.SYNOPSIS
  Stops ONLY the Smart Attendance demonstration proxy and Cloudflare Quick Tunnel
  started by demo-start.ps1. Pass -IncludeBackend to also stop the 11 local services.
#>
param(
  [switch]$IncludeBackend,
  [switch]$IncludeFrontend
)

$ErrorActionPreference = 'Continue'
$RepoRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$TempDir  = Join-Path $env:TEMP 'smart-attendance-demo'
$PidFile  = Join-Path $TempDir 'demo-pids.json'
$GateFile = Join-Path $TempDir 'demo-gate-passcode.txt'
$UrlFile  = Join-Path $TempDir 'demo-url.txt'

if (Test-Path $PidFile) {
  $data = Get-Content $PidFile -Raw | ConvertFrom-Json
  foreach ($prop in $data.PSObject.Properties) {
    $pidVal = [int]$prop.Value
    $proc = Get-Process -Id $pidVal -ErrorAction SilentlyContinue
    if ($proc) {
      & taskkill /F /T /PID $pidVal 2>$null | Out-Null
      Write-Host "STOPPED $($prop.Name) (pid $pidVal)" -ForegroundColor Green
    } else {
      Write-Host "ALREADY_STOPPED $($prop.Name) (pid $pidVal)" -ForegroundColor DarkGray
    }
  }
  Remove-Item $PidFile -Force -ErrorAction SilentlyContinue
} else {
  Write-Host "No active demo PID file found at $PidFile." -ForegroundColor Yellow
}

# Remove ephemeral gate passcode and tunnel URL files
Remove-Item $GateFile, $UrlFile -Force -ErrorAction SilentlyContinue

if ($IncludeBackend) {
  if ($IncludeFrontend) {
    & (Join-Path $RepoRoot 'stop-local.ps1') -IncludeFrontend
  } else {
    & (Join-Path $RepoRoot 'stop-local.ps1')
  }
}
