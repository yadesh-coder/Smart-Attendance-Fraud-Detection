<#
.SYNOPSIS
  Starts all 11 Smart Attendance backend services in dependency order using
  environment-based configuration (no hardcoded credentials).

.PARAMETER Profile
  Spring profile to activate: 'tidb' (default) or 'local'.

.PARAMETER StartFrontend
  Optionally start the Vite dev server on port 3000 if not already running.

.PARAMETER DisableAutoAbsent
  Sets ABSENT_AUTO_MARKING_ENABLED=false (recommended for read-only inspection).
#>
param(
  [ValidateSet('tidb', 'local')]
  [string]$Profile = 'tidb',
  [string]$SchemaPrefix = '',
  [switch]$RequireSchemaPrefix,
  [switch]$StartFrontend,
  [switch]$DisableAutoAbsent
)

$ErrorActionPreference = 'Stop'
$RepoRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$PidFile  = Join-Path $env:TEMP 'smart-attendance-local-pids.json'
$LogDir   = Join-Path $env:TEMP 'smart-attendance-local-logs'
New-Item -ItemType Directory -Force -Path $LogDir | Out-Null

# Effective schema prefix validation (never allow accidental unprefixed fallback)
$EffectivePrefix = if ($SchemaPrefix) { $SchemaPrefix } elseif ($env:DB_SCHEMA_PREFIX) { $env:DB_SCHEMA_PREFIX } else { '' }
if ($RequireSchemaPrefix -and [string]::IsNullOrWhiteSpace($EffectivePrefix)) {
  Write-Host "ERROR: -RequireSchemaPrefix was set, but no schema prefix was provided (e.g. demo_)." -ForegroundColor Red
  exit 1
}
if (-not [string]::IsNullOrWhiteSpace($EffectivePrefix) -and $EffectivePrefix -notmatch '^[a-zA-Z][a-zA-Z0-9]*_$') {
  Write-Host "ERROR: Invalid schema prefix '$EffectivePrefix'. Must match ^[a-zA-Z][a-zA-Z0-9]*_$ (e.g. demo_)." -ForegroundColor Red
  exit 1
}

# Validate required environment variables for TiDB profile
if ($Profile -eq 'tidb') {
  $missing = @()
  foreach ($v in @('DB_HOST', 'DB_PORT', 'DB_USERNAME', 'DB_PASSWORD')) {
    if ([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($v))) {
      $missing += $v
    }
  }
  if ($missing.Count -gt 0) {
    Write-Host "ERROR: Missing required TiDB environment variable(s): $($missing -join ', ')" -ForegroundColor Red
    Write-Host "Set them securely in your current PowerShell session before running start-local.ps1."
    exit 1
  }
}

if ([string]::IsNullOrWhiteSpace($env:JWT_SECRET) -or ([System.Text.Encoding]::UTF8.GetByteCount($env:JWT_SECRET) -lt 32)) {
  Write-Host "ERROR: JWT_SECRET environment variable must be set and at least 32 bytes long." -ForegroundColor Red
  Write-Host "Generate one securely in PowerShell without printing it to logs or Git."
  exit 1
}

if ([string]::IsNullOrWhiteSpace($env:INTERNAL_SERVICE_SECRET)) {
  Write-Host "WARNING: INTERNAL_SERVICE_SECRET is not set. Internal service-to-service calls (fraud evaluation, enrollment storage, auto-absent, faculty names) will be denied." -ForegroundColor Yellow
}

if ([string]::IsNullOrWhiteSpace($env:JAVA_HOME) -and -not (Get-Command java -ErrorAction SilentlyContinue)) {
  Write-Host "ERROR: Java (JDK 21) not found on PATH." -ForegroundColor Red
  exit 1
}

$MlPython = Join-Path $RepoRoot 'backend\ml-service\.venv\Scripts\python.exe'
if (-not (Test-Path $MlPython)) {
  Write-Host "ERROR: ML Python venv not found at $MlPython" -ForegroundColor Red
  exit 1
}

# Avoid duplicate starts
$existingPids = @{}
if (Test-Path $PidFile) {
  try {
    (Get-Content $PidFile -Raw | ConvertFrom-Json).PSObject.Properties | ForEach-Object {
      $existingPids[$_.Name] = [int]$_.Value
    }
  } catch {}
}

function Test-PortOpen([int]$Port) {
  return ((Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue | Measure-Object).Count -gt 0)
}

function Wait-HttpReady([string]$Url, [int]$TimeoutSeconds = 90) {
  $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
  while ((Get-Date) -lt $deadline) {
    try {
      $resp = Invoke-WebRequest -Uri $Url -TimeoutSec 4 -UseBasicParsing
      if ($resp.StatusCode -lt 500) { return $true }
    } catch {
      $code = $_.Exception.Response.StatusCode.value__
      if ($code -in 400, 401, 403, 404, 405) { return $true }
    }
    Start-Sleep -Seconds 1.5
  }
  return $false
}

function Start-JavaService([string]$Name, [int]$Port, [string]$BaseDb) {
  if (Test-PortOpen $Port) {
    Write-Host "SKIP $Name (port $Port already listening)" -ForegroundColor Yellow
    return
  }
  $jarDir = Join-Path $RepoRoot "backend\$Name\target"
  $jar = Get-ChildItem $jarDir -Filter '*.jar' -ErrorAction SilentlyContinue | Where-Object { $_.Name -notlike '*original*' } | Select-Object -First 1
  if (-not $jar) {
    throw "Executable JAR not found for $Name in $jarDir. Run 'mvn clean package -DskipTests' first."
  }

  $prefix = if ($SchemaPrefix) { $SchemaPrefix } elseif ($env:DB_SCHEMA_PREFIX) { $env:DB_SCHEMA_PREFIX } else { '' }
  $envBackup = @{}
  $varsToSet = @{
    'SERVER_PORT' = "$Port"
    'SERVER_ADDRESS' = '127.0.0.1'
    'SPRING_PROFILES_ACTIVE' = $Profile
    'DB_SCHEMA_PREFIX' = $prefix
    'ATTENDANCE_DB_TIMEZONE' = if ($env:ATTENDANCE_DB_TIMEZONE) { $env:ATTENDANCE_DB_TIMEZONE } else { 'UTC' }
    'EUREKA_CLIENT_SERVICEURL_DEFAULTZONE' = 'http://127.0.0.1:8761/eureka/'
    'EUREKA_INSTANCE_IP_ADDRESS' = '127.0.0.1'
    'EUREKA_INSTANCE_PREFER_IP_ADDRESS' = 'true'
    'GATEWAY_SERVICE_URL' = 'http://127.0.0.1:8081'
    'FACULTY_SERVICE_INTERNAL_URL' = 'http://127.0.0.1:8083'
    'STUDENT_SERVICE_INTERNAL_URL' = 'http://127.0.0.1:8084'
    'ATTENDANCE_SERVICE_INTERNAL_URL' = 'http://127.0.0.1:8085'
    'ML_SERVICE_URL' = if ($Name -eq 'api-gateway') { 'http://127.0.0.1:8090' } else { 'http://127.0.0.1:8090/api/ml' }
    'JAVA_TOOL_OPTIONS' = '-Xmx256m'
  }
  if ($Name -ne 'api-gateway') {
    $varsToSet['AUTH_SERVICE_URL'] = 'http://127.0.0.1:8081/api/auth'
  }
  if ($DisableAutoAbsent) {
    $varsToSet['ABSENT_AUTO_MARKING_ENABLED'] = 'false'
  }
  if ($BaseDb) {
    $varsToSet['DB_NAME'] = "$prefix$BaseDb"
    if ($Profile -eq 'tidb') {
      $varsToSet['DB_SSL_MODE'] = 'VERIFY_IDENTITY'
      $varsToSet['DB_DDL_AUTO'] = 'none'
    }
  }
  foreach ($k in $varsToSet.Keys) {
    $envBackup[$k] = [Environment]::GetEnvironmentVariable($k, 'Process')
    [Environment]::SetEnvironmentVariable($k, $varsToSet[$k], 'Process')
  }
  try {
    $outLog = Join-Path $LogDir "$Name.log"
    $errLog = Join-Path $LogDir "$Name.err.log"
    $proc = Start-Process -FilePath 'java' -ArgumentList '-jar', $jar.FullName -WorkingDirectory (Join-Path $RepoRoot "backend\$Name") -RedirectStandardOutput $outLog -RedirectStandardError $errLog -PassThru -WindowStyle Hidden
    $existingPids[$Name] = $proc.Id
    Write-Host "STARTED $Name (port $Port, pid $($proc.Id))" -ForegroundColor Green
  } finally {
    foreach ($k in $envBackup.Keys) {
      [Environment]::SetEnvironmentVariable($k, $envBackup[$k], 'Process')
    }
  }
}

# 1. Start Eureka Server first and wait for readiness
Start-JavaService 'eureka-server' 8761 $null
$existingPids | ConvertTo-Json | Set-Content $PidFile -Encoding UTF8
if (-not (Wait-HttpReady 'http://127.0.0.1:8761/actuator/health' 90)) {
  Write-Host "ERROR: eureka-server failed to become ready on port 8761. Check $LogDir\eureka-server.log" -ForegroundColor Red
  exit 1
}

# 2. Start remaining 9 Java microservices
$services = @(
  @{ Name = 'api-gateway';        Port = 8081; Db = $null },
  @{ Name = 'auth-service';       Port = 8082; Db = 'attendance_auth_db' },
  @{ Name = 'faculty-service';    Port = 8083; Db = 'attendance_faculty_db' },
  @{ Name = 'student-service';    Port = 8084; Db = 'attendance_student_db' },
  @{ Name = 'attendance-service'; Port = 8085; Db = 'attendance_db' },
  @{ Name = 'face-service';       Port = 8086; Db = $null },
  @{ Name = 'device-service';     Port = 8087; Db = 'attendance_device_db' },
  @{ Name = 'location-service';   Port = 8088; Db = 'attendance_location_db' },
  @{ Name = 'fraud-service';      Port = 8089; Db = 'attendance_fraud_db' }
)
foreach ($s in $services) {
  Start-JavaService $s.Name $s.Port $s.Db
}

# 3. Start Python ML service
if (-not (Test-PortOpen 8090)) {
  $prefix = if ($SchemaPrefix) { $SchemaPrefix } elseif ($env:DB_SCHEMA_PREFIX) { $env:DB_SCHEMA_PREFIX } else { '' }
  $mlEnvBackup = @{
    'PORT' = [Environment]::GetEnvironmentVariable('PORT', 'Process')
    'DB_NAME' = [Environment]::GetEnvironmentVariable('DB_NAME', 'Process')
    'MYSQL_DATABASE' = [Environment]::GetEnvironmentVariable('MYSQL_DATABASE', 'Process')
    'MYSQL_DB_PREFIX' = [Environment]::GetEnvironmentVariable('MYSQL_DB_PREFIX', 'Process')
    'MYSQL_SSL_VERIFY_IDENTITY' = [Environment]::GetEnvironmentVariable('MYSQL_SSL_VERIFY_IDENTITY', 'Process')
    'EUREKA_SERVER' = [Environment]::GetEnvironmentVariable('EUREKA_SERVER', 'Process')
    'ATTENDANCE_DB_TIMEZONE' = [Environment]::GetEnvironmentVariable('ATTENDANCE_DB_TIMEZONE', 'Process')
  }
  $env:PORT = '8090'
  $env:DB_NAME = "${prefix}attendance_ml_db"
  $env:MYSQL_DATABASE = "${prefix}attendance_ml_db"
  $env:MYSQL_DB_PREFIX = $prefix
  $env:MYSQL_SSL_VERIFY_IDENTITY = if ($Profile -eq 'tidb') { 'true' } else { 'false' }
  $env:EUREKA_SERVER = 'http://127.0.0.1:8761/eureka/'
  $env:ATTENDANCE_DB_TIMEZONE = if ($env:ATTENDANCE_DB_TIMEZONE) { $env:ATTENDANCE_DB_TIMEZONE } else { 'UTC' }
  try {
    $mlProc = Start-Process -FilePath $MlPython -ArgumentList '-m', 'uvicorn', 'app.main:app', '--host', '127.0.0.1', '--port', '8090' -WorkingDirectory (Join-Path $RepoRoot 'backend\ml-service') -RedirectStandardOutput (Join-Path $LogDir 'ml-service.log') -RedirectStandardError (Join-Path $LogDir 'ml-service.err.log') -PassThru -WindowStyle Hidden
    $existingPids['ml-service'] = $mlProc.Id
    Write-Host "STARTED ml-service (port 8090, pid $($mlProc.Id))" -ForegroundColor Green
  } finally {
    foreach ($k in $mlEnvBackup.Keys) {
      [Environment]::SetEnvironmentVariable($k, $mlEnvBackup[$k], 'Process')
    }
  }
} else {
  Write-Host "SKIP ml-service (port 8090 already listening)" -ForegroundColor Yellow
}

# 4. Optionally start Vite frontend
if ($StartFrontend -and -not (Test-PortOpen 3000)) {
  $feProc = Start-Process -FilePath 'cmd.exe' -ArgumentList '/c', 'npm.cmd run dev' -WorkingDirectory (Join-Path $RepoRoot 'frontend') -RedirectStandardOutput (Join-Path $LogDir 'frontend.log') -RedirectStandardError (Join-Path $LogDir 'frontend.err.log') -PassThru -WindowStyle Hidden
  $existingPids['frontend'] = $feProc.Id
  Write-Host "STARTED frontend (port 3000, pid $($feProc.Id))" -ForegroundColor Green
}

$existingPids | ConvertTo-Json | Set-Content $PidFile -Encoding UTF8

Write-Host "`nWaiting for health checks..."
& (Join-Path $RepoRoot 'check-health.ps1') -WaitSeconds 90
