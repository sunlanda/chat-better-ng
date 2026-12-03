#requires -Version 5.1
$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    throw "Docker Desktop / Docker Engine is required. Install Docker and try again."
}

function New-HexSecret([int]$bytes = 32) {
    $buffer = New-Object byte[] $bytes
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($buffer) } finally { $rng.Dispose() }
    return ([System.BitConverter]::ToString($buffer)).Replace("-", "").ToLowerInvariant()
}

if (-not (Test-Path ".env")) {
    Copy-Item ".env.example" ".env"
    $text = [System.IO.File]::ReadAllText((Resolve-Path ".env"))
    $text = $text -replace "(?m)^JWT_SECRET=.*$", "JWT_SECRET=$(New-HexSecret 32)"
    $text = $text -replace "(?m)^DB_PASSWORD=.*$", "DB_PASSWORD=$(New-HexSecret 18)"
    $text = $text -replace "(?m)^MINIO_ROOT_PASSWORD=.*$", "MINIO_ROOT_PASSWORD=$(New-HexSecret 18)"
    [System.IO.File]::WriteAllText((Resolve-Path ".env"), $text, (New-Object System.Text.UTF8Encoding($false)))
    Write-Host "Created .env with random database/MinIO/JWT secrets." -ForegroundColor Green
}

Write-Host "Building and starting chat-better-ng (first run downloads images and AI models)..." -ForegroundColor Cyan

# The server image is built from Docker Hub base images. In networks where
# registry-1.docker.io is unreachable the build fails with an opaque "EOF"
# error, so check first and point at the two documented workarounds.
function Test-DockerHubReachable {
    try {
        Invoke-WebRequest -Uri "https://registry-1.docker.io/v2/" -UseBasicParsing -TimeoutSec 8 -ErrorAction Stop | Out-Null
        return $true
    } catch {
        # 401 is the expected unauthenticated response and still proves reachability.
        $response = $_.Exception.Response
        if ($response -and $response.StatusCode -eq 401) { return $true }
        return $false
    }
}

$serverImage = (docker images --format "{{.Repository}}" 2>$null | Where-Object { $_ -eq "chat-better-ng-server" })
if (-not $serverImage -and -not (Test-DockerHubReachable)) {
    Write-Host ""
    Write-Host "Docker Hub (registry-1.docker.io) is not reachable from this machine." -ForegroundColor Red
    Write-Host "The server image cannot be built until you either:" -ForegroundColor Yellow
    Write-Host "  1. Configure a registry mirror in Docker Desktop -> Settings -> Docker Engine:"
    Write-Host '       { "registry-mirrors": ["https://dockerproxy.com"] }'
    Write-Host "     then run this script again; or"
    Write-Host "  2. Run the server on the host and keep dependencies in Docker:"
    Write-Host "       docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d db minio ollama ollama-init"
    Write-Host "       cd server; mvn -DskipTests package; java -jar target\chat-better-server.jar"
    Write-Host "     See docs/deployment.md section 1.1 for the full commands." -ForegroundColor Gray
    exit 1
}

docker compose up -d --build
if ($LASTEXITCODE -ne 0) { throw "docker compose failed with exit code $LASTEXITCODE" }

Write-Host ""
Write-Host "ChatBetter is starting." -ForegroundColor Green
Write-Host "  Admin console : http://localhost:8080/admin/"
Write-Host "  Widget demo   : http://localhost:8080/embed/demo.html"
Write-Host "  API health    : http://localhost:8080/actuator/health"
Write-Host "  MinIO console : http://localhost:9001"
Write-Host ""
Write-Host "Demo login (from .env):" -ForegroundColor Yellow
$envText = Get-Content ".env" -Raw
$email = [regex]::Match($envText, "(?m)^SEED_ADMIN_EMAIL=(.*)$").Groups[1].Value.Trim()
$password = [regex]::Match($envText, "(?m)^SEED_ADMIN_PASSWORD=(.*)$").Groups[1].Value.Trim()
Write-Host "  tenant: demo   email: $email   password: $password"
Write-Host "Change the password after first login and restrict allowed embed origins." -ForegroundColor Yellow
Write-Host ""
Write-Host "AI models may still be downloading. Follow with: docker compose logs -f ollama-init"
