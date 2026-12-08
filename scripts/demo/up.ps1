<#
.SYNOPSIS
  DispatchFlow 一键演示入口（P0-03）。
.DESCRIPTION
  启动 docker-compose.demo.yml（空库基线 + 版本化数据包 + 后端仿真 + 前端），
  等待健康检查，打印数据库/数据包版本，并跑一遍登录-下单-追踪冒烟。
.EXAMPLE
  powershell -ExecutionPolicy Bypass -File scripts/demo/up.ps1
  powershell -ExecutionPolicy Bypass -File scripts/demo/up.ps1 -Reset
#>
param(
  [switch]$Reset,
  [switch]$NoSmoke
)

$ErrorActionPreference = "Stop"
$Root = Resolve-Path (Join-Path $PSScriptRoot "..\..")
$Compose = Join-Path $Root "docker-compose.demo.yml"
$BackendPort = if ($env:DEMO_BACKEND_PORT) { $env:DEMO_BACKEND_PORT } else { "18080" }
$FrontendPort = if ($env:DEMO_FRONTEND_PORT) { $env:DEMO_FRONTEND_PORT } else { "8081" }
$MysqlPassword = if ($env:DEMO_MYSQL_PASSWORD) { $env:DEMO_MYSQL_PASSWORD } else { "demo" }

Push-Location $Root
try {
  if ($Reset) {
    Write-Host "[reset] 只清理 dispatchflow-demo 的容器与数据卷"
    docker compose -f $Compose down -v --remove-orphans
  }

  Write-Host "[1/4] 启动演示环境（首次会构建后端 jar 与前端静态包）"
  docker compose -f $Compose up -d --build
  if ($LASTEXITCODE -ne 0) { throw "docker compose up 失败" }

  Write-Host "[2/4] 等待后端健康"
  $deadline = (Get-Date).AddMinutes(5)
  $healthy = $false
  while ((Get-Date) -lt $deadline) {
    try {
      $response = Invoke-RestMethod -Uri "http://127.0.0.1:$BackendPort/internal/actuator/health" -TimeoutSec 3
      if ($response.status -eq "UP") { $healthy = $true; break }
    } catch {
      Start-Sleep -Seconds 5
    }
  }
  if (-not $healthy) { throw "后端 5 分钟内未就绪，查看：docker compose -f docker-compose.demo.yml logs backend" }

  Write-Host "[3/4] 数据库版本与数据包"
  $flyway = docker exec -e "MYSQL_PWD=$MysqlPassword" fsd-demo-mysql mysql -uroot -N -B -D fsd_core -e "SELECT version FROM flyway_schema_history WHERE success=1 ORDER BY installed_rank DESC LIMIT 1" 2>$null
  $counts = docker exec -e "MYSQL_PWD=$MysqlPassword" fsd-demo-mysql mysql -uroot -N -B -D fsd_core -e "SELECT CONCAT('park=',(SELECT COUNT(*) FROM t_park WHERE deleted=0),' station=',(SELECT COUNT(*) FROM t_station WHERE deleted=0),' slot=',(SELECT COUNT(*) FROM t_parking_slot WHERE deleted=0),' order=',(SELECT COUNT(*) FROM t_order WHERE deleted=0))" 2>$null
  Write-Host "    flyway=V$flyway  $counts"
  Get-ChildItem (Join-Path $Root "deploy\data-packs") -Directory | ForEach-Object {
    $manifest = Join-Path $_.FullName "manifest.json"
    if (Test-Path $manifest) {
      $pack = [IO.File]::ReadAllText($manifest, [Text.Encoding]::UTF8) | ConvertFrom-Json
      Write-Host "    pack $($pack.pack) v$($pack.version) (schema V$($pack.schemaVersion))"
    }
  }

  Write-Host "[4/4] 冒烟：登录 / 园区 / 车辆 / 下单 / 派车 / 追踪"
  if ($NoSmoke) {
    Write-Host "    [skip] -NoSmoke"
  } else {
    node (Join-Path $Root "scripts\demo\smoke.js") --base "http://127.0.0.1:$BackendPort"
    if ($LASTEXITCODE -ne 0) { throw "演示冒烟失败" }
  }

  Write-Host ""
  Write-Host "演示入口：   http://127.0.0.1:$FrontendPort"
  Write-Host "后端直连：   http://127.0.0.1:$BackendPort"
  Write-Host "管理员：     admin / admin123（operator/operator123、viewer/viewer123）"
  Write-Host "重置：       powershell -ExecutionPolicy Bypass -File scripts/demo/up.ps1 -Reset"
} finally {
  Pop-Location
}
