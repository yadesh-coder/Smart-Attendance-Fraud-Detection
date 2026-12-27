<#
.SYNOPSIS
  Interactive hidden-input environment loader for isolated Smart Attendance
  demonstrations. Sets credentials ONLY in the current PowerShell process.
  Never writes secrets to disk, logs, or Git. Never prints passwords or keys.
#>
param(
  [string]$DbHost = '',
  [int]$DbPort = 4000,
  [string]$CaCertPath = '',
  [string]$SchemaPrefix = 'demo_',
  [switch]$AllowUnprefixedDatabase
)

$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($DbHost)) {
  $DbHost = Read-Host "Enter TiDB host (e.g. gateway01.<region>.prod.aws.tidbcloud.com)"
}
$DbHost = $DbHost.Trim()
if ([string]::IsNullOrWhiteSpace($DbHost)) {
  Write-Host "ERROR: TiDB host cannot be empty." -ForegroundColor Red
  exit 1
}

if (-not $AllowUnprefixedDatabase) {
  if ([string]::IsNullOrWhiteSpace($SchemaPrefix) -or $SchemaPrefix -notmatch '^[a-zA-Z][a-zA-Z0-9]*_$') {
    Write-Host "ERROR: SchemaPrefix must be a non-empty alphanumeric prefix ending in '_' (e.g. demo_)." -ForegroundColor Red
    exit 1
  }
}

function ConvertFrom-SecurePlain([Security.SecureString]$Sec) {
  $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Sec)
  try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr) }
  finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
}

if ([string]::IsNullOrWhiteSpace($CaCertPath)) {
  $CaCertPath = Read-Host "Enter absolute path to TiDB CA certificate (isrgrootx1.pem)"
}
$CaCertPath = $CaCertPath.Trim('"').Trim()
if (-not [IO.Path]::IsPathRooted($CaCertPath) -or -not (Test-Path $CaCertPath)) {
  Write-Host "ERROR: CA certificate file not found at '$CaCertPath'. Provide a valid absolute path." -ForegroundColor Red
  exit 1
}

$dbUser = Read-Host "Enter TiDB username (hidden input not required)"
if ([string]::IsNullOrWhiteSpace($dbUser)) {
  Write-Host "ERROR: TiDB username cannot be empty." -ForegroundColor Red
  exit 1
}

$dbPassSec = Read-Host "Enter TiDB password (hidden)" -AsSecureString
$dbPass = ConvertFrom-SecurePlain $dbPassSec
if ([string]::IsNullOrWhiteSpace($dbPass)) {
  Write-Host "ERROR: TiDB password cannot be empty." -ForegroundColor Red
  exit 1
}

# Generate ephemeral high-entropy session secrets if not already present in env
function New-RandomBase64([int]$Bytes) {
  $buf = New-Object byte[] $Bytes
  $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
  try { $rng.GetBytes($buf) } finally { $rng.Dispose() }
  return [Convert]::ToBase64String($buf)
}

$jwtSecret = if ([string]::IsNullOrWhiteSpace($env:JWT_SECRET)) { New-RandomBase64 48 } else { $env:JWT_SECRET }
$svcSecret = if ([string]::IsNullOrWhiteSpace($env:INTERNAL_SERVICE_SECRET)) { New-RandomBase64 32 } else { $env:INTERNAL_SERVICE_SECRET }

# Java Spring Boot environment variables
$env:DB_HOST = $DbHost
$env:DB_PORT = "$DbPort"
$env:DB_USERNAME = $dbUser
$env:DB_PASSWORD = $dbPass
$env:DB_SSL_CA = $CaCertPath
$env:DB_SSL_MODE = 'VERIFY_IDENTITY'
$env:DB_DDL_AUTO = 'none'
$env:DB_CREATE_IF_NOT_EXIST = 'false'
$env:DB_ALLOW_PUBLIC_KEY_RETRIEVAL = 'false'
$env:DB_SCHEMA_PREFIX = $SchemaPrefix

# Python ML service aliases
$env:MYSQL_HOST = $DbHost
$env:MYSQL_PORT = "$DbPort"
$env:MYSQL_USER = $dbUser
$env:MYSQL_PASSWORD = $dbPass
$env:MYSQL_SSL_CA = $CaCertPath
$env:MYSQL_SSL_VERIFY_IDENTITY = 'true'
$env:MYSQL_DB_PREFIX = $SchemaPrefix

# Shared security & timezone settings
$env:JWT_SECRET = $jwtSecret
$env:INTERNAL_SERVICE_SECRET = $svcSecret
$env:ATTENDANCE_DB_TIMEZONE = 'UTC'

# Clear plaintext helper variable
$dbPass = $null

Write-Host "Environment configured for current PowerShell process ONLY (no secrets printed or saved)." -ForegroundColor Green
Write-Host "  DB_HOST          : $DbHost`:$DbPort (TLS VERIFY_IDENTITY)"
Write-Host "  DB_SCHEMA_PREFIX : $SchemaPrefix"
Write-Host "  JWT_SECRET       : SET (>= 32 bytes)"
Write-Host "  INTERNAL_SECRET  : SET"
Write-Host "  Next step        : .\demo-start.ps1 -SchemaPrefix $SchemaPrefix -Profile tidb"
