#requires -Version 5.1
# Local preview: dependencies in Docker, Spring Boot on the host.
#
# Use this when Docker Hub is unreachable (so the server image cannot be built)
# or when you want hot reload / IDE debugging. Unlike .\start.ps1 this does not
# require building the server image.
#
#   .\dev.ps1
#
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Docker Desktop / Docker Engine is required for PostgreSQL, object storage and Ollama."
}
if (-not (Test-Path ".env")) {
    throw ".env is missing. Run .\start.ps1 once (it generates random secrets), then retry."
}

Write-Host "Starting PostgreSQL, object storage and Ollama..." -ForegroundColor Cyan
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d db minio ollama
if ($LASTEXITCODE -ne 0) { throw "docker compose failed with exit code $LASTEXITCODE" }

# Load .env into this process only.
Get-Content ".env" | ForEach-Object {
    if ($_ -match '^\s*([A-Z0-9_]+)=(.*)$') {
        [System.Environment]::SetEnvironmentVariable($matches[1], $matches[2], "Process")
    }
}

# The development override publishes dependencies on non-default host ports so
# they do not collide with a locally installed PostgreSQL (5432) or Ollama (11434).
$env:DB_URL = "jdbc:postgresql://localhost:15432/$($env:DB_NAME)"
$env:AI_BASE_URL = "http://127.0.0.1:11435/v1"
$env:MINIO_ENDPOINT = "http://localhost:9000"
$env:MINIO_ACCESS_KEY = $env:MINIO_ROOT_USER
$env:MINIO_SECRET_KEY = $env:MINIO_ROOT_PASSWORD
$env:PUBLIC_BASE_URL = if ($env:PUBLIC_BASE_URL) { $env:PUBLIC_BASE_URL } else { "http://localhost:8080" }

$jar = "server\target\chat-better-server.jar"
if (-not (Test-Path $jar)) {
    Write-Host "Building server jar..." -ForegroundColor Cyan
    Push-Location server
    try {
        if (Get-Command mvn -ErrorAction SilentlyContinue) { mvn -DskipTests package }
        elseif (Test-Path ".\mvnw.cmd") { .\mvnw.cmd -DskipTests package }
        else { throw "Maven not found. Install Maven 3.9+ or use the Maven wrapper." }
        if ($LASTEXITCODE -ne 0) { throw "Maven build failed" }
    } finally {
        Pop-Location
    }
}

Write-Host ""
Write-Host "Starting ChatBetter on http://localhost:8080" -ForegroundColor Green
Write-Host "  Admin console : http://localhost:8080/admin/"
Write-Host "  Widget demo   : http://localhost:8080/embed/demo.html"
Write-Host "  Health        : http://localhost:8080/actuator/health"
Write-Host "Press Ctrl+C to stop the server (containers keep running)." -ForegroundColor Gray
Write-Host ""

java -jar $jar
