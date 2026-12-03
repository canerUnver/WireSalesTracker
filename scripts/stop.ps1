# Stops what scripts/dev.ps1 started (backend, web, mobile windows and their child processes).
#   .\stop.cmd           stop the apps, keep PostgreSQL and Redis running (fast next start)
#   .\stop.cmd -Docker   also stop the PostgreSQL and Redis containers (data is kept in the Docker volume)
param(
    [switch]$Docker,
    [int]$BackendPort = 8081
)
$root = Split-Path -Parent $PSScriptRoot
$pidFile = Join-Path $root '.dev\pids.json'

function Stop-Tree([int]$processId, [string]$name) {
    if (Get-Process -Id $processId -ErrorAction SilentlyContinue) {
        taskkill /T /F /PID $processId *> $null
        Write-Host "Stopped $name (PID $processId)"
    }
}

if (Test-Path $pidFile) {
    (Get-Content $pidFile -Raw | ConvertFrom-Json).PSObject.Properties | ForEach-Object { Stop-Tree ([int]$_.Value) $_.Name }
    Remove-Item $pidFile
}

# Fallback: a backend started some other way still holds the port.
Get-NetTCPConnection -State Listen -LocalPort $BackendPort -ErrorAction SilentlyContinue |
    Select-Object -ExpandProperty OwningProcess -Unique |
    ForEach-Object { Stop-Tree $_ "process on port $BackendPort" }

if ($Docker) {
    Push-Location $root
    try { docker compose stop } finally { Pop-Location }
}
Write-Host 'Done.'
