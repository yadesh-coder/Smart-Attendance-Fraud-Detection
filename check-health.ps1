<#
.SYNOPSIS
  Checks readiness across all 11 Smart Attendance backend services, Eureka
  registrations, ML health/readiness, and the optional Vite frontend.

  Accurately distinguishes:
    - UP                         : Verified by a real HTTP health/readiness endpoint (200)
    - STARTING                   : Port open, warming up or not yet registered UP in Eureka
    - REGISTERED BUT UNVERIFIED  : Listening and registered UP in Eureka, no Actuator health endpoint
    - DOWN                       : Port closed or health probe failed
#>
param(
  [int]$WaitSeconds = 0
)

function Test-PortOpen([int]$Port) {
  return ((Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue | Measure-Object).Count -gt 0)
}

function Probe-JsonHealth([string]$Url) {
  try {
    $r = Invoke-WebRequest -Uri $Url -TimeoutSec 3 -UseBasicParsing
    $code = [int]$r.StatusCode
    if ($code -eq 200) {
      return @{ Ok = $true; Code = $code; Body = $r.Content }
    }
    return @{ Ok = $false; Code = $code; Body = $r.Content }
  } catch {
    $resp = $_.Exception.Response
    if ($resp) {
      return @{ Ok = $false; Code = [int]$resp.StatusCode.value__; Body = '' }
    }
    return @{ Ok = $false; Code = 'ERR'; Body = '' }
  }
}

function Get-EurekaStatuses {
  $map = @{}
  try {
    $xmlText = (Invoke-WebRequest -Uri 'http://127.0.0.1:8761/eureka/apps' -TimeoutSec 3 -UseBasicParsing).Content
    [xml]$doc = $xmlText
    if ($doc.applications -and $doc.applications.application) {
      foreach ($app in $doc.applications.application) {
        $name = [string]$app.name
        $statuses = @($app.instance | ForEach-Object { [string]$_.status })
        if ($statuses -contains 'UP') {
          $map[$name.ToUpperInvariant()] = 'UP'
        } elseif ($statuses.Count -gt 0) {
          $map[$name.ToUpperInvariant()] = $statuses[0].ToUpperInvariant()
        } else {
          $map[$name.ToUpperInvariant()] = 'UNKNOWN'
        }
      }
    }
  } catch {
    return $null
  }
  return $map
}

$javaServices = @(
  @{ Name = 'api-gateway';        Eureka = 'API-GATEWAY';        Port = 8081 },
  @{ Name = 'auth-service';       Eureka = 'AUTH-SERVICE';       Port = 8082 },
  @{ Name = 'faculty-service';    Eureka = 'FACULTY-SERVICE';    Port = 8083 },
  @{ Name = 'student-service';    Eureka = 'STUDENT-SERVICE';    Port = 8084 },
  @{ Name = 'attendance-service'; Eureka = 'ATTENDANCE-SERVICE'; Port = 8085 },
  @{ Name = 'face-service';       Eureka = 'FACE-SERVICE';       Port = 8086 },
  @{ Name = 'device-service';     Eureka = 'DEVICE-SERVICE';     Port = 8087 },
  @{ Name = 'location-service';   Eureka = 'LOCATION-SERVICE';   Port = 8088 },
  @{ Name = 'fraud-service';      Eureka = 'FRAUD-SERVICE';      Port = 8089 }
)

$deadline = (Get-Date).AddSeconds($WaitSeconds)
do {
  $results = @()
  $pendingCount = 0

  # 1. Eureka Server (real health endpoint check)
  $euListen = Test-PortOpen 8761
  $euStatus = 'DOWN'
  $euCode = 'CLOSED'
  $eurekaApps = $null
  if ($euListen) {
    $euProbe = Probe-JsonHealth 'http://127.0.0.1:8761/actuator/health'
    $euCode = $euProbe.Code
    if ($euProbe.Ok) {
      $euStatus = 'UP'
    } else {
      $appsProbe = Probe-JsonHealth 'http://127.0.0.1:8761/eureka/apps'
      if ($appsProbe.Ok) {
        $euStatus = 'UP'
        $euCode = $appsProbe.Code
      } else {
        $euStatus = 'STARTING'
      }
    }
    $eurekaApps = Get-EurekaStatuses
  }
  if ($euStatus -notin @('UP')) { $pendingCount++ }
  $results += [PSCustomObject]@{
    Service   = 'eureka-server'
    Port      = 8761
    Listening = $euListen
    Probe     = "/actuator/health ($euCode)"
    Eureka    = 'SELF'
    Status    = $euStatus
  }

  # 2. 9 Java services without Actuator health endpoints (never falsely marked UP solely by port)
  foreach ($s in $javaServices) {
    $listening = Test-PortOpen $s.Port
    $euReg = if ($eurekaApps -and $eurekaApps.ContainsKey($s.Eureka)) { $eurekaApps[$s.Eureka] } else { 'NOT_REGISTERED' }
    if (-not $listening) {
      $status = 'DOWN'
      $pendingCount++
    } elseif ($euReg -eq 'UP') {
      $status = 'REGISTERED BUT UNVERIFIED'
    } else {
      $status = 'STARTING'
      $pendingCount++
    }
    $results += [PSCustomObject]@{
      Service   = $s.Name
      Port      = $s.Port
      Listening = $listening
      Probe     = 'no actuator'
      Eureka    = $euReg
      Status    = $status
    }
  }

  # 3. Python ML Service (real /health and /ready endpoints)
  $mlListen = Test-PortOpen 8090
  $mlEu = if ($eurekaApps -and $eurekaApps.ContainsKey('ML-SERVICE')) { $eurekaApps['ML-SERVICE'] } else { 'NOT_REGISTERED' }
  $mlHealthCode = 'CLOSED'
  $mlReadyCode = 'CLOSED'
  $mlStatus = 'DOWN'
  $mlReadyStatus = 'DOWN'
  if ($mlListen) {
    $mh = Probe-JsonHealth 'http://127.0.0.1:8090/api/ml/health'
    $mr = Probe-JsonHealth 'http://127.0.0.1:8090/api/ml/ready'
    $mlHealthCode = $mh.Code
    $mlReadyCode = $mr.Code
    $mlStatus = if ($mh.Ok) { 'UP' } else { 'STARTING' }
    $mlReadyStatus = if ($mr.Ok) { 'UP' } elseif ($mh.Ok) { 'STARTING' } else { 'DOWN' }
  }
  if ($mlStatus -ne 'UP') { $pendingCount++ }
  $results += [PSCustomObject]@{
    Service   = 'ml-service'
    Port      = 8090
    Listening = $mlListen
    Probe     = "/api/ml/health ($mlHealthCode)"
    Eureka    = $mlEu
    Status    = $mlStatus
  }
  $results += [PSCustomObject]@{
    Service   = 'ml-ready'
    Port      = 8090
    Listening = $mlListen
    Probe     = "/api/ml/ready ($mlReadyCode)"
    Eureka    = $mlEu
    Status    = $mlReadyStatus
  }

  # 4. Optional local Vite dev frontend on port 3000
  $feListen = Test-PortOpen 3000
  $feCode = 'CLOSED'
  $feStatus = 'DOWN'
  if ($feListen) {
    $fp = Probe-JsonHealth 'http://127.0.0.1:3000/'
    $feCode = $fp.Code
    $feStatus = if ($fp.Ok) { 'UP' } else { 'STARTING' }
  }
  $results += [PSCustomObject]@{
    Service   = 'frontend (optional)'
    Port      = 3000
    Listening = $feListen
    Probe     = "/ ($feCode)"
    Eureka    = 'N/A'
    Status    = $feStatus
  }

  if ($pendingCount -eq 0 -or (Get-Date) -ge $deadline) { break }
  Start-Sleep -Seconds 3
} while ($true)

$results | Format-Table -AutoSize

if ($eurekaApps) {
  $upApps = @($eurekaApps.Keys | Where-Object { $eurekaApps[$_] -eq 'UP' } | Sort-Object)
  Write-Host "Eureka Registered UP Apps ($($upApps.Count)): $($upApps -join ', ')"
} else {
  Write-Host "Eureka Registered Apps: UNAVAILABLE" -ForegroundColor Yellow
}

$upCount = @($results | Where-Object { $_.Status -eq 'UP' -and $_.Service -notlike 'frontend*' }).Count
$regCount = @($results | Where-Object { $_.Status -eq 'REGISTERED BUT UNVERIFIED' }).Count
$startCount = @($results | Where-Object { $_.Status -eq 'STARTING' -and $_.Service -notlike 'frontend*' }).Count
$downCount = @($results | Where-Object { $_.Status -eq 'DOWN' -and $_.Service -notlike 'frontend*' }).Count
Write-Host "Summary (backend): UP=$upCount | REGISTERED_UNVERIFIED=$regCount | STARTING=$startCount | DOWN=$downCount"
