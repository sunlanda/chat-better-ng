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
