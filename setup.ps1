$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
if (-not (Test-Path .env)) {
  $settings=@(
    "ADMIN_PASSWORD=$([guid]::NewGuid().ToString('N'))"
    "DB_PASSWORD=$([guid]::NewGuid().ToString('N'))"
    "MIGRATION_PASSWORD=$([guid]::NewGuid().ToString('N'))"
    "DEMO=true"
    "PORT=8187"
  )
  $settings | Set-Content -Encoding ascii .env
}
docker compose up -d --build --wait
if ($LASTEXITCODE) {throw 'Startup failed. Check docker compose logs.'}
docker compose port app 8080
Write-Output 'Sign in as admin@meridian.example using ADMIN_PASSWORD in the local .env file.'
