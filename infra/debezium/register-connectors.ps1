$ErrorActionPreference = "Stop"

$connectUrl = "http://localhost:8083"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path

Write-Host "Waiting for Debezium Connect at $connectUrl ..."
for ($i = 0; $i -lt 30; $i++) {
    try {
        Invoke-RestMethod -Uri "$connectUrl/connectors" -Method Get | Out-Null
        break
    } catch {
        Start-Sleep -Seconds 2
    }
}

$connectors = @(
    @{ Name = "order-outbox-connector"; File = (Join-Path $scriptDir "order-outbox-connector.json") },
    @{ Name = "inventory-outbox-connector"; File = (Join-Path $scriptDir "inventory-outbox-connector.json") }
)

foreach ($connector in $connectors) {
    $configJson = Get-Content -Raw -Path $connector.File
    $uri = "$connectUrl/connectors/$($connector.Name)/config"
    Write-Host "Registering $($connector.Name) ..."
    Invoke-RestMethod -Uri $uri -Method Put -ContentType "application/json" -Body $configJson | Out-Null
    $status = Invoke-RestMethod -Uri "$connectUrl/connectors/$($connector.Name)/status" -Method Get
    Write-Host "$($connector.Name) state: $($status.connector.state)"
}
