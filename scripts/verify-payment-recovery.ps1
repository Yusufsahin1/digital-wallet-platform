# Run with Windows PowerShell 5.1+, Node.js and Docker Compose 2.24.4+.
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$project = 'recovery-' + [guid]::NewGuid().ToString('N')
$override = @'
services:
  postgres:
    ports: !reset []
  discovery-server:
    ports: !reset []
    environment:
      EUREKA_SERVER_RESPONSE_CACHE_UPDATE_INTERVAL_MS: "3000"
  api-gateway:
    ports: !override ["127.0.0.1::8080"]
    environment:
      EUREKA_CLIENT_REGISTRY_FETCH_INTERVAL_SECONDS: "3"
      SPRING_CLOUD_LOADBALANCER_CACHE_ENABLED: "false"
  payment-service:
    # Start Wallet first so its address can be reassigned when Payment restarts.
    depends_on:
      wallet-service:
        condition: service_started
    environment:
      EUREKA_CLIENT_REGISTRY_FETCH_INTERVAL_SECONDS: "3"
      SPRING_CLOUD_LOADBALANCER_CACHE_ENABLED: "false"
      RECONCILIATION_INTERVAL: 3s
      RECONCILIATION_MINIMUM_AGE: 45s
      RECONCILIATION_BATCH_SIZE: "5"
      WALLET_CONNECT_TIMEOUT: 2s
      WALLET_READ_TIMEOUT: 5s
'@

function Invoke-RecoveryCompose {
    $override | docker compose -p $project -f docker-compose.yml -f - @args
    if ($LASTEXITCODE -ne 0) { throw "Compose failed during $($args[0]) in $project" }
}

function Read-RecoveryValue($database, $query) {
    Invoke-RecoveryCompose exec -T postgres psql -U postgres -d $database -At -v ON_ERROR_STOP=1 -c $query
}

function Invoke-RecoveryApi($path, $headers, $body, $expected, $method = 'POST') {
    $request = @{
        Uri = "$api/$path"
        Method = $method
        Headers = $headers
        UseBasicParsing = $true
        TimeoutSec = 20
    }
    if ($null -ne $body) {
        $request.ContentType = 'application/json'
        $request.Body = ConvertTo-Json $body -Compress
    }
    try {
        $response = Invoke-WebRequest @request
    } catch {
        Write-Host "$method $path failed with HTTP $([int]$_.Exception.Response.StatusCode)"
        throw
    }
    if ($response.StatusCode -ne $expected) {
        throw "$path returned HTTP $($response.StatusCode), expected $expected"
    }
    if ($response.Content) { ConvertFrom-Json $response.Content }
}

function New-RecoverySession($role) {
    $credentials = @{ email = "$role@example.test"; password = [guid]::NewGuid().ToString() }
    if ($role -eq 'admin') {
        $credentials.password = $env:IDENTITY_ADMIN_PASSWORD
    } else {
        Invoke-RecoveryApi "auth/register/$role" @{} $credentials 201 | Out-Null
    }
    $login = Invoke-RecoveryApi 'auth/login' @{} $credentials 200
    return @{ Authorization = "Bearer $($login.accessToken)" }
}

function Test-RecoveryOperation($path, $session, $body, $kind) {
    $headers = $session + @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
    Write-Host "Stopping Wallet for $kind"
    Invoke-RecoveryCompose stop -t 5 wallet-service | Out-Host
    # Allow the registry cache and Payment's discovery client to refresh after deregistration.
    Start-Sleep -Seconds 8
    $pending = Invoke-RecoveryApi $path $headers $body 202
    $id = [guid]$pending.id
    if ($pending.status -ne 'PENDING' -or $id -eq [guid]::Empty) { throw "Invalid pending $kind" }
    if ($kind -eq 'payment') {
        $table = 'payments'
        $walletTable = 'payment_operations'
        $balances = '0.00|10.00'
    } else {
        $table = 'refunds'
        $walletTable = 'refund_operations'
        $balances = '10.00|0.00'
        if ($pending.paymentId -ne $paymentId -or
            (Read-RecoveryValue payment_db "select status from payments where id='$paymentId'") -ne 'REFUND_PENDING') {
            throw 'Refund did not reserve the original payment'
        }
    }
    $state = "select status from $table where id='$id'"
    if ((Read-RecoveryValue payment_db $state) -ne 'PENDING') { throw "Missing pending $kind" }
    Write-Host "$kind $id is pending. Restarting Payment and restoring Wallet."
    Invoke-RecoveryCompose restart --no-deps -t 5 payment-service | Out-Host
    Invoke-RecoveryCompose up -d --no-deps --no-recreate --wait --wait-timeout 120 wallet-service payment-service | Out-Host

    # Observe the scheduler without resubmitting the request or editing the database.
    $deadline = (Get-Date).AddSeconds(180)
    do {
        $status = Read-RecoveryValue payment_db $state
        if ($status -eq 'COMPLETED') { break }
        if ($status -ne 'PENDING' -or (Get-Date) -gt $deadline) { throw "$kind recovery failed ($status)" }
        Start-Sleep -Seconds 3
    } while ($true)
    $replay = Invoke-RecoveryApi $path $headers $body 200
    if ($replay.id -ne $id -or $replay.status -ne 'COMPLETED') { throw "Unexpected $kind replay" }

    $transaction = [guid](Read-RecoveryValue payment_db "select wallet_transaction_id from $table where id='$id'")
    $walletResult = Read-RecoveryValue wallet_db "select ${kind}_id, transaction_id from $walletTable"
    if ($walletResult -ne "$id|$transaction") { throw "Wallet $kind reference mismatch" }
    $actual = Read-RecoveryValue wallet_db "select string_agg(balance::text, '|' order by wallet_type) from wallets"
    if ($actual -ne $balances) { throw "Unexpected customer and merchant balances $actual" }
    $ledger = Read-RecoveryValue wallet_db @"
select t.id, count(*), sum(e.amount)=0, min(e.amount)=-10, max(e.amount)=10
from ledger_transactions t join ledger_entries e on e.transaction_id=t.id
where t.transaction_type=upper('$kind') group by t.id
"@
    if ($ledger -ne "$transaction|2|t|t|t") { throw "Expected one balanced $kind ledger transaction" }
    Write-Host "Verified $kind $id, transaction $transaction, customer and merchant balances $actual"
    return $id
}

Push-Location (Join-Path $PSScriptRoot '..')
$previous = @{}
try {
    $keys = @'
const pair = require('node:crypto').generateKeyPairSync('rsa', { modulusLength: 2048 });
console.log(pair.publicKey.export({ type: 'spki', format: 'der' }).toString('base64'));
console.log(pair.privateKey.export({ type: 'pkcs8', format: 'der' }).toString('base64'));
'@ | node
    if ($LASTEXITCODE -ne 0 -or $keys.Count -ne 2) { throw 'Could not generate temporary service keys' }
    $settings = @{
        PAYMENT_SERVICE_JWT_PUBLIC_KEY = $keys[0]
        PAYMENT_SERVICE_JWT_PRIVATE_KEY = $keys[1]
        IDENTITY_ADMIN_EMAIL = 'admin@example.test'
        POSTGRES_PORT = '5432'
    }
    foreach ($name in 'POSTGRES','IDENTITY_DB','PAYMENT_DB','WALLET_DB','NOTIFICATION_DB','IDENTITY_ADMIN') {
        $settings["${name}_PASSWORD"] = [guid]::NewGuid().ToString()
    }
    foreach ($name in $settings.Keys) {
        $previous[$name] = [Environment]::GetEnvironmentVariable($name)
        [Environment]::SetEnvironmentVariable($name, $settings[$name])
    }

    Write-Host "Starting isolated project $project"
    Invoke-RecoveryCompose up -d --build --wait --wait-timeout 180
    $address = Invoke-RecoveryCompose port api-gateway 8080
    if ($address -notmatch '^127\.0\.0\.1:\d+$') { throw 'Unexpected gateway address' }
    $api = "http://$address/api/v1"
    $deadline = (Get-Date).AddSeconds(90)
    while ($true) {
        try {
            $admin = New-RecoverySession admin
            break
        } catch {
            if ($_.Exception.Response.StatusCode -ne 503 -or (Get-Date) -gt $deadline) { throw }
            Start-Sleep -Seconds 3
        }
    }
    $merchant = New-RecoverySession merchant
    $customer = New-RecoverySession customer
    $application = Invoke-RecoveryApi merchant-applications $merchant @{
        businessName = 'Recovery Cafe'
        businessDescription = 'Coffee and tea'
    } 201
    Invoke-RecoveryApi "admin/merchant-applications/$($application.id)/approve" $admin $null 204
    $profile = Invoke-RecoveryApi 'merchant-applications/me' $merchant $null 200 GET
    Invoke-RecoveryApi wallets $merchant $null 201 | Out-Null
    Invoke-RecoveryApi wallets $customer $null 201 | Out-Null
    $deposit = $customer + @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
    Invoke-RecoveryApi 'wallets/me/deposits' $deposit @{ amount = 10 } 200 | Out-Null

    $paymentId = Test-RecoveryOperation payments $customer @{ merchantCode = $profile.merchantCode; amount = 10 } payment
    $refundId = Test-RecoveryOperation "payments/$paymentId/refunds" $merchant $null refund
    $result = Read-RecoveryValue payment_db "select p.id,p.status,r.id,r.status from payments p full join refunds r on r.payment_id=p.id"
    if ($result -ne "$paymentId|REFUNDED|$refundId|COMPLETED") { throw 'Unexpected final payment or refund state' }
    Write-Host 'Payment and refund recovery passed.'
} catch {
    if ($previous.Count) {
        Invoke-RecoveryCompose logs --no-color --tail 200 | Select-String '([\w.]+(?:Exception|Error)):' |
            Select-Object -Last 10 | ForEach-Object { Write-Host ($_.Line.Split('|')[0] + $_.Matches[0].Groups[1].Value) }
        Invoke-RecoveryCompose logs --no-color --tail 200 api-gateway | Select-String 'Connection refused: [\w./:-]+' |
            ForEach-Object { Write-Host $_.Matches[0].Value }
    }
    throw
} finally {
    try {
        if ($previous.Count) { Invoke-RecoveryCompose down --volumes --rmi local --timeout 5 }
    } finally {
        foreach ($name in $previous.Keys) { [Environment]::SetEnvironmentVariable($name, $previous[$name]) }
        Pop-Location
    }
}
