$ErrorActionPreference = 'Stop'
$previousUrl = $env:IDENTITY_DB_URL
$previousPassword = $env:IDENTITY_DB_PASSWORD
$previousSecureCookie = $env:REFRESH_COOKIE_SECURE

Push-Location (Join-Path $PSScriptRoot '..')
try {
    # Ignore credentials left by an earlier manual launch in this terminal.
    $env:IDENTITY_DB_PASSWORD = $null
    docker compose up -d --wait postgres
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL failed to start.' }

    $address = docker compose port postgres 5432
    if ($LASTEXITCODE -ne 0 -or $address -notmatch '^127\.0\.0\.1:\d+$') {
        throw 'Could not determine the local PostgreSQL port.'
    }

    $env:IDENTITY_DB_URL = "jdbc:postgresql://$address/identity_db"
    $env:IDENTITY_DB_PASSWORD = docker compose exec -T postgres printenv IDENTITY_DB_PASSWORD
    if ($LASTEXITCODE -ne 0 -or !$env:IDENTITY_DB_PASSWORD) {
        throw 'Missing Identity database password.'
    }

    Set-Location backend/identity-service
    if (!$env:REFRESH_COOKIE_SECURE) { $env:REFRESH_COOKIE_SECURE = 'false' }
    .\mvnw.cmd -ntp spring-boot:run
    if ($LASTEXITCODE -ne 0) { throw 'Identity Service failed to run.' }
} finally {
    $env:IDENTITY_DB_URL = $previousUrl
    $env:IDENTITY_DB_PASSWORD = $previousPassword
    $env:REFRESH_COOKIE_SECURE = $previousSecureCookie
    Pop-Location
}
