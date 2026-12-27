<#
.SYNOPSIS
  Checks readiness and connectivity across all 11 backend services, Eureka
  registrations, ML readiness, and the Vite frontend on port 3000.
#>
param(
  [int]$WaitSeconds = 0
)

$targets = @(
  @{ Name = 'eureka-server';      Port = 8761; Url = 'http://127.0.0.1:8761/actuator/health' },
  @{ Name = 'api-gateway';        Port = 8081; Url = 'http://127.0.0.1:8081/actuator/health' },
  @{ Name = 'auth-service';       Port = 8082; Url = 'http://127.0.0.1:8082/actuator/health' },
  @{ Name = 'faculty-service';    Port = 8083; Url = 'http://127.0.0.1:8083/actuator/health' },
  @{ Name = 'student-service';    Port = 8084; Url = 'http://127.0.0.1:8084/actuator/health' },
  @{ Name = 'attendance-service'; Port = 8085; Url = 'http://127.0.0.1:8085/actuator/health' },
  @{ Name = 'face-service';       Port = 8086; Url = 'http://127.0.0.1:8086/actuator/health' },
  @{ Name = 'device-service';     Port = 8087; Url = 'http://127.0.0.1:8087/actuator/health' },
  @{ Name = 'location-service';   Port = 8088; Url = 'http://127.0.0.1:8088/actuator/health' },
  @{ Name = 'fraud-service';      Port = 8089; Url = 'http://127.0.0.1:8089/actuator/health' },
  @{ Name = 'ml-service';         Port = 8090; Url = 'http://127.0.0.1:8090/api/ml/health' },
  @{ Name = 'ml-ready';           Port = 8090; Url = 'http://127.0.0.1:8090/api/ml/ready' },
  @{ Name = 'frontend';           Port = 3000; Url = 'http://127.0.0.1:3000/' }
)

function Probe-Url([string]$Url) {
  try {
    $r = Invoke-WebRequest -Uri $Url -TimeoutSec 3 -UseBasicParsing
    return @{ Ok = ($r.StatusCode -lt 500); Code = $r.StatusCode }
  } catch {
    $resp = $_.Exception.Response
    if ($resp) {
      $c = [int]$resp.StatusCode.value__
      return @{ Ok = ($c -in 400, 401, 403, 404, 405); Code = $c }
    }
    return @{ Ok = $false; Code = 'ERR' }
  }
}

$deadline = (Get-Date).AddSeconds($WaitSeconds)
do {
  $results = @()
  $downCount = 0
  foreach ($t in $targets) {
    $listening = ((Get-NetTCPConnection -LocalPort $t.Port -State Listen -ErrorAction SilentlyContinue | Measure-Object).Count -gt 0)
    $probe = if ($listening) { Probe-Url $t.Url } else { @{ Ok = $false; Code = 'CLOSED' } }
    if (-not $probe.Ok -and $t.Name -ne 'ml-ready' -and $t.Name -ne 'frontend') { $downCount++ }
    $results += [PSCustomObject]@{
      Service   = $t.Name
      Port      = $t.Port
      Listening = $listening
      HttpCode  = $probe.Code
      Status    = if ($probe.Ok) { 'UP' } else { 'DOWN' }
    }
  }
  if ($downCount -eq 0 -or (Get-Date) -ge $deadline) { break }
  Start-Sleep -Seconds 3
} while ($true)

$results | Format-Table -AutoSize

# Eureka registered apps
try {
  $appsXml = (Invoke-WebRequest -Uri 'http://127.0.0.1:8761/eureka/apps' -TimeoutSec 3 -UseBasicParsing).Content
  $apps = ([regex]::Matches($appsXml, '<app>([^<]+)</app>') | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique)
  Write-Host "Eureka Registered Apps ($($apps.Count)): $($apps -join ', ')"
} catch {
  Write-Host "Eureka Registered Apps: UNAVAILABLE" -ForegroundColor Yellow
}
