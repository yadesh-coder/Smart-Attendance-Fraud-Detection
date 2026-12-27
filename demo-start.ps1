<#
.SYNOPSIS
  Starts a protected, isolated Smart Attendance live demonstration using:
    1) Read-only isolated schema preflight (NEVER falls back to original TiDB)
    2) Existing 11-service local backend (loopback-only 127.0.0.1)
    3) Local same-origin production frontend build (never mutates public config)
    4) Passcode-gated reverse proxy (scripts/demo-proxy.mjs, biometric OFF by default)
    5) Ephemeral Cloudflare Quick Tunnel (trycloudflare.com, no account or card required)

  Secrets and gate passcodes are NEVER printed to console output or saved inside Git.
#>
param(
  [string]$SchemaPrefix = 'demo_',
  [ValidateSet('tidb', 'local')]
  [string]$Profile = 'tidb',
  [int]$ProxyPort = 4173,
  [switch]$AllowBiometric,
  [switch]$SkipBackendStart,
  [switch]$SkipSchemaCheck,
  [switch]$AllowUnprefixedDatabase
)

$ErrorActionPreference = 'Stop'
$RepoRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$TempDir  = Join-Path $env:TEMP 'smart-attendance-demo'
$DistDir  = Join-Path $TempDir 'dist'
$PidFile  = Join-Path $TempDir 'demo-pids.json'
$GateFile = Join-Path $TempDir 'demo-gate-passcode.txt'
$UrlFile  = Join-Path $TempDir 'demo-url.txt'
$CfLog    = Join-Path $TempDir 'cloudflared.log'
New-Item -ItemType Directory -Force -Path $TempDir | Out-Null

# 1. Safety guard: enforce isolated schema prefix (never fall back to original DB)
if (-not $AllowUnprefixedDatabase) {
  if ([string]::IsNullOrWhiteSpace($SchemaPrefix) -or $SchemaPrefix -notmatch '^[a-zA-Z][a-zA-Z0-9]*_$') {
    Write-Host "ERROR: Refusing unsafe or empty -SchemaPrefix '$SchemaPrefix'." -ForegroundColor Red
    Write-Host "Provide an isolated prefix ending in '_' (e.g. demo_). Never falls back to original TiDB schemas."
    exit 1
  }
}

# 2. Repeated startup protection & stale PID cleanup
if (Test-Path $PidFile) {
  $active = @()
  try {
    $old = Get-Content $PidFile -Raw | ConvertFrom-Json
    foreach ($p in $old.PSObject.Properties) {
      if (Get-Process -Id ([int]$p.Value) -ErrorAction SilentlyContinue) {
        $active += "$($p.Name) (pid $($p.Value))"
      }
    }
  } catch {}
  if ($active.Count -gt 0) {
    Write-Host "ERROR: A demonstration session is already running: $($active -join ', ')." -ForegroundColor Red
    Write-Host "Run '.\demo-stop.ps1' first before starting a new demonstration."
    exit 1
  }
  Remove-Item $PidFile -Force -ErrorAction SilentlyContinue
}
$portBusy = (Get-NetTCPConnection -LocalPort $ProxyPort -State Listen -ErrorAction SilentlyContinue | Measure-Object).Count -gt 0
if ($portBusy) {
  Write-Host "ERROR: Proxy port $ProxyPort is already in use. Stop the existing process or pass -ProxyPort." -ForegroundColor Red
  exit 1
}

# 3. Prerequisite checks (no hardcoded user paths)
foreach ($cmd in @('java', 'node', 'npm')) {
  if (-not (Get-Command $cmd -ErrorAction SilentlyContinue)) {
    Write-Host "ERROR: Required tool '$cmd' not found on PATH." -ForegroundColor Red
    exit 1
  }
}

$CloudflaredExe = $null
if ($env:CLOUDFLARED_PATH -and (Test-Path $env:CLOUDFLARED_PATH)) {
  $CloudflaredExe = $env:CLOUDFLARED_PATH
} else {
  $cmdCf = Get-Command cloudflared -ErrorAction SilentlyContinue
  if ($cmdCf) {
    $CloudflaredExe = $cmdCf.Source
  } else {
    $wingetLinks = Join-Path $env:LOCALAPPDATA 'Microsoft\WinGet\Links\cloudflared.exe'
    $wingetPkgs  = Get-ChildItem -Path (Join-Path $env:LOCALAPPDATA 'Microsoft\WinGet\Packages') -Filter 'cloudflared.exe' -Recurse -ErrorAction SilentlyContinue | Select-Object -First 1 -ExpandProperty FullName
    foreach ($candidate in @(
      $wingetLinks,
      $wingetPkgs,
      (Join-Path $env:LOCALAPPDATA 'cloudflared\cloudflared.exe'),
      (Join-Path $env:ProgramFiles 'cloudflared\cloudflared.exe'),
      (Join-Path ${env:ProgramFiles(x86)} 'cloudflared\cloudflared.exe'),
      (Join-Path $env:ProgramFiles 'Cloudflare\cloudflared\cloudflared.exe')
    )) {
      if ($candidate -and (Test-Path $candidate)) { $CloudflaredExe = $candidate; break }
    }
  }
}
if (-not $CloudflaredExe) {
  Write-Host "ERROR: cloudflared executable not found. Install via 'winget install Cloudflare.cloudflared' or set `$env:CLOUDFLARED_PATH." -ForegroundColor Red
  exit 1
}

# 4. Read-only isolated schema preflight BEFORE launching any backend services
if ($Profile -eq 'tidb' -and -not $SkipBackendStart -and -not $SkipSchemaCheck) {
  $MlPython = Join-Path $RepoRoot 'backend\ml-service\.venv\Scripts\python.exe'
  if (-not (Test-Path $MlPython)) {
    Write-Host "ERROR: ML Python venv not found at $MlPython" -ForegroundColor Red
    exit 1
  }
  Write-Host "Checking isolated TiDB schemas ($SchemaPrefix*)..." -ForegroundColor Cyan
  & $MlPython (Join-Path $RepoRoot 'scripts\demo-provision.py') --prefix $SchemaPrefix --check-only
  if ($LASTEXITCODE -ne 0) {
    Write-Host "ERROR: Isolated schema preflight failed. Refusing to start backend." -ForegroundColor Red
    exit 1
  }
}

# 5. Start local 11-service backend (unless skipped)
if (-not $SkipBackendStart) {
  $startArgs = @{ Profile = $Profile; SchemaPrefix = $SchemaPrefix }
  if (-not $AllowUnprefixedDatabase) { $startArgs['RequireSchemaPrefix'] = $true }
  & (Join-Path $RepoRoot 'start-local.ps1') @startArgs
  if ($LASTEXITCODE -ne 0) {
    Write-Host "ERROR: Backend startup failed." -ForegroundColor Red
    exit $LASTEXITCODE
  }
}

# 6. Build local same-origin frontend bundle outside Git (public Cloudflare Pages config untouched)
Write-Host "`nBuilding local same-origin demonstration frontend..." -ForegroundColor Cyan
$prevApi = $env:VITE_API_BASE_URL
$prevMode = $env:VITE_BACKEND_MODE
$prevDemo = $env:VITE_DEMO_MODE
try {
  $env:VITE_API_BASE_URL = '/'
  $env:VITE_BACKEND_MODE = 'demo_proxy'
  $env:VITE_DEMO_MODE = 'false'
  Push-Location (Join-Path $RepoRoot 'frontend')
  & npx.cmd vite build --outDir $DistDir --emptyOutDir
  if ($LASTEXITCODE -ne 0) { throw "Vite demo build failed." }
} finally {
  Pop-Location
  $env:VITE_API_BASE_URL = $prevApi
  $env:VITE_BACKEND_MODE = $prevMode
  $env:VITE_DEMO_MODE = $prevDemo
}

# 7. Generate ephemeral gate passcode if not provided (saved outside Git, never printed)
$gatePasscode = $env:DEMO_GATE_PASSCODE
if ([string]::IsNullOrWhiteSpace($gatePasscode)) {
  $bytes = New-Object byte[] 12
  $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
  try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
  $gatePasscode = ([Convert]::ToBase64String($bytes) -replace '[+/=]', '').Substring(0, 14)
}
Set-Content -Path $GateFile -Value $gatePasscode -Encoding UTF8 -NoNewline

# 8. Start protected reverse proxy + Cloudflare Quick Tunnel with interrupted-startup cleanup
$proxyProc = $null
$cfProc = $null
try {
  $prevPass = $env:DEMO_GATE_PASSCODE
  $prevPort = $env:DEMO_PROXY_PORT
  $prevDist = $env:DEMO_DIST_DIR
  $prevBio  = $env:DEMO_ALLOW_BIOMETRIC
  $env:DEMO_GATE_PASSCODE = $gatePasscode
  $env:DEMO_PROXY_PORT = "$ProxyPort"
  $env:DEMO_DIST_DIR = $DistDir
  $env:DEMO_ALLOW_BIOMETRIC = if ($AllowBiometric) { 'true' } else { 'false' }
  try {
    $proxyProc = Start-Process -FilePath 'node' -ArgumentList (Join-Path $RepoRoot 'scripts\demo-proxy.mjs') -WorkingDirectory $RepoRoot -RedirectStandardOutput (Join-Path $TempDir 'proxy.log') -RedirectStandardError (Join-Path $TempDir 'proxy.err.log') -PassThru -WindowStyle Hidden
  } finally {
    $env:DEMO_GATE_PASSCODE = $prevPass
    $env:DEMO_PROXY_PORT = $prevPort
    $env:DEMO_DIST_DIR = $prevDist
    $env:DEMO_ALLOW_BIOMETRIC = $prevBio
  }

  Start-Sleep -Milliseconds 600
  if ($proxyProc.HasExited) {
    throw "Reverse proxy exited unexpectedly. Check $TempDir\proxy.err.log"
  }

  Remove-Item $CfLog, $UrlFile -Force -ErrorAction SilentlyContinue
  $cfProc = Start-Process -FilePath $CloudflaredExe -ArgumentList 'tunnel', '--url', "http://127.0.0.1:$ProxyPort", '--no-autoupdate', '--logfile', $CfLog -PassThru -WindowStyle Hidden

  @{
    proxy = $proxyProc.Id
    cloudflared = $cfProc.Id
  } | ConvertTo-Json | Set-Content $PidFile -Encoding UTF8

  # Wait up to 45s for trycloudflare.com URL
  $tunnelUrl = $null
  $deadline = (Get-Date).AddSeconds(45)
  while ((Get-Date) -lt $deadline) {
    if ($cfProc.HasExited) {
      throw "cloudflared exited unexpectedly. Check $CfLog"
    }
    if (Test-Path $CfLog) {
      $content = Get-Content $CfLog -Raw -ErrorAction SilentlyContinue
      if ($content -match 'https://[a-z0-9-]+\.trycloudflare\.com') {
        $tunnelUrl = $matches[0]
        break
      }
    }
    Start-Sleep -Seconds 1
  }

  if (-not $tunnelUrl) {
    throw "Timed out waiting for Cloudflare Quick Tunnel URL. Check $CfLog"
  }

  # Wait up to 60s (bounded retries, no keep-alive loop) for DNS resolution and HTTPS gate 200
  $tunnelHost = ([Uri]$tunnelUrl).Host
  $readyDeadline = (Get-Date).AddSeconds(60)
  $dnsResolved = $false
  $gateReady = $false
  Write-Host "Waiting for Cloudflare DNS resolution ($tunnelHost)..." -ForegroundColor Cyan
  while ((Get-Date) -lt $readyDeadline) {
    if ($cfProc.HasExited) {
      throw "cloudflared exited while waiting for DNS/HTTPS readiness. Check $CfLog"
    }
    if (-not $dnsResolved) {
      try {
        $addrs = [System.Net.Dns]::GetHostAddresses($tunnelHost)
        if ($addrs -and $addrs.Count -gt 0) {
          $dnsResolved = $true
          Write-Host "DNS resolved ($tunnelHost). Verifying protected HTTPS gate..." -ForegroundColor Cyan
        }
      } catch {}
    }
    if ($dnsResolved) {
      try {
        $resp = Invoke-WebRequest -Uri "$tunnelUrl/" -TimeoutSec 8 -UseBasicParsing
        if ([int]$resp.StatusCode -eq 200 -and $resp.Content -match 'Protected Live Demonstration') {
          $gateReady = $true
          Write-Host "Protected HTTPS gate verified (HTTP 200)." -ForegroundColor Green
          break
        }
      } catch {}
    }
    Start-Sleep -Seconds 2
  }
  if (-not $gateReady) {
    Write-Host "WARNING: Tunnel URL was assigned, but HTTPS gate did not return HTTP 200 within 60s (DNS may still be propagating)." -ForegroundColor Yellow
  }

  Set-Content -Path $UrlFile -Value "$tunnelUrl/login" -Encoding UTF8 -NoNewline

  Write-Host "`n=== SMART ATTENDANCE LIVE DEMONSTRATION READY ===" -ForegroundColor Green
  Write-Host "HTTPS Demo URL  : $tunnelUrl/login"
  Write-Host "Schema Prefix   : $(if ($SchemaPrefix) { $SchemaPrefix } else { '(none - original DB)' })"
  Write-Host "Biometric Proxy : $(if ($AllowBiometric) { 'ENABLED (opt-in)' } else { 'DISABLED (default private)' })"
  Write-Host "Gate Passcode   : Saved locally (NOT printed). Retrieve with:"
  Write-Host "  Get-Content `"$GateFile`"" -ForegroundColor Yellow
  Write-Host "Stop demo safely: .\demo-stop.ps1 -IncludeBackend"
} catch {
  Write-Host "ERROR: Interrupted demo startup - cleaning up partial processes..." -ForegroundColor Red
  if ($cfProc -and -not $cfProc.HasExited) { & taskkill /F /T /PID $cfProc.Id 2>$null | Out-Null }
  if ($proxyProc -and -not $proxyProc.HasExited) { & taskkill /F /T /PID $proxyProc.Id 2>$null | Out-Null }
  Remove-Item $PidFile, $GateFile, $UrlFile -Force -ErrorAction SilentlyContinue
  Write-Host $_.Exception.Message -ForegroundColor Red
  exit 1
}
