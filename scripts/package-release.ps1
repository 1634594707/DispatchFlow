# Build and zip DispatchFlow release artifacts.
# Usage: .\scripts\package-release.ps1 -Version v2.0.0

param(
    [Parameter(Mandatory = $true)]
    [string]$Version
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent (Split-Path -Parent $MyInvocation.MyCommand.Path)
$OutDir = Join-Path $Root "dist\release\$Version"
$ZipDir = Join-Path $Root "dist\release"

if (Test-Path $OutDir) { Remove-Item -Recurse -Force $OutDir }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $OutDir "backend") | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $OutDir "frontend") | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $OutDir "sql\baseline") | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $OutDir "sql\migrations") | Out-Null
New-Item -ItemType Directory -Force -Path (Join-Path $OutDir "data-packs") | Out-Null

Write-Host ">> Maven package (backend) ..."
Push-Location (Join-Path $Root "back")
mvn -q -pl fsd-bootstrap -am clean package -DskipTests
Pop-Location

$JarSrc = Join-Path $Root "back\fsd-bootstrap\target\fsd-bootstrap-0.1.0-SNAPSHOT.jar"
$JarDst = Join-Path $OutDir "backend\fsd-core-server.jar"
Copy-Item $JarSrc $JarDst

Write-Host ">> npm build (frontend) ..."
Push-Location (Join-Path $Root "front")
if (-not (Test-Path "node_modules")) { npm ci }
npm run build
Pop-Location

Copy-Item -Recurse (Join-Path $Root "front\dist\*") (Join-Path $OutDir "frontend\")
Copy-Item -Recurse (Join-Path $Root "back\sql\baseline\*") (Join-Path $OutDir "sql\baseline\")
Copy-Item -Recurse (Join-Path $Root "back\sql\migrations\*") (Join-Path $OutDir "sql\migrations\")
Copy-Item -Recurse (Join-Path $Root "deploy\data-packs\*") (Join-Path $OutDir "data-packs\")
Copy-Item (Join-Path $Root "deploy\release\docker-compose.release.yml") (Join-Path $OutDir "docker-compose.yml")
Copy-Item (Join-Path $Root "deploy\release\.env.release.example") (Join-Path $OutDir ".env.example")
Copy-Item (Join-Path $Root "front\nginx.conf") (Join-Path $OutDir "nginx.conf")
Copy-Item -Recurse (Join-Path $Root "docs") (Join-Path $OutDir "docs")
Copy-Item (Join-Path $Root "docs\releases\$Version.md") (Join-Path $OutDir "RELEASE_NOTES.md") -ErrorAction SilentlyContinue

@(
"# DispatchFlow $Version",
"",
"## Contents",
"- backend/fsd-core-server.jar — Spring Boot API (Java 21)",
"- frontend/ — static files (served by the bundled nginx.conf)",
"- sql/baseline/ — empty-database schema baseline + VERSION",
"- sql/migrations/ — historical migration chain for existing databases",
"- data-packs/ — base + park-default (+ optional demo-business)",
"- docker-compose.yml + nginx.conf + .env.example — prebuilt JAR entry",
"",
"## Quick start (Docker)",
"  cp .env.example .env    # set MYSQL_ROOT_PASSWORD / FSD_ADMIN_TOKEN_HMAC_KEY",
"  docker compose up -d",
"  # frontend http://127.0.0.1:8081, backend http://127.0.0.1:8080",
"  # Empty DB: schema baseline -> seed data packs -> Flyway history from jar VERSION",
"  # Default logins: admin/admin123, operator/operator123, viewer/viewer123 (change immediately)",
"",
"## Run JAR without Docker",
"  java -jar backend/fsd-core-server.jar",
"  # Requires MySQL, Redis, RabbitMQ per docs\ and the repo README",
""
) | Set-Content -Encoding UTF8 (Join-Path $OutDir "PACKAGE_README.txt")

$Tag = $Version.TrimStart("v")
$BundleZip = Join-Path $ZipDir "DispatchFlow-$Version-bundle.zip"
$BackendZip = Join-Path $ZipDir "DispatchFlow-$Version-backend.jar.zip"
$FrontendZip = Join-Path $ZipDir "DispatchFlow-$Version-frontend-dist.zip"

if (Test-Path $BundleZip) { Remove-Item -Force $BundleZip }
if (Test-Path $BackendZip) { Remove-Item -Force $BackendZip }
if (Test-Path $FrontendZip) { Remove-Item -Force $FrontendZip }

Compress-Archive -Path $OutDir -DestinationPath $BundleZip
Compress-Archive -Path $JarDst -DestinationPath $BackendZip
Compress-Archive -Path (Join-Path $OutDir "frontend\*") -DestinationPath $FrontendZip

Write-Host ""
Write-Host "Created:"
Write-Host "  $BundleZip"
Write-Host "  $BackendZip"
Write-Host "  $FrontendZip"
