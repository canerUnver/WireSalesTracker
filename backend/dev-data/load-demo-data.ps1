# Loads the plant-sized DEMO data into the LOCAL DEV database (docker compose service "postgres") and flushes Redis.
# WIPES all business data and all users. See README.md. Takes a few seconds, so rerun it before every demo.
#
# Usage (from anywhere):  powershell -File backend\dev-data\load-demo-data.ps1
$ErrorActionPreference = 'Stop'

$repoRoot = Resolve-Path (Join-Path $PSScriptRoot '..\..')
$sqlFile = Join-Path $PSScriptRoot 'demo_data.sql'

Push-Location $repoRoot
try {
    $watch = [System.Diagnostics.Stopwatch]::StartNew()
    # Pipe the file through stdin as raw UTF-8 bytes (the script is pure ASCII, but this keeps it safe).
    Get-Content -Path $sqlFile -Raw -Encoding UTF8 |
        docker compose exec -T postgres psql -U sales -d sales -v ON_ERROR_STOP=1 -v confirm_wipe=yes -f -
    if ($LASTEXITCODE -ne 0) {
        throw "demo_data.sql failed (psql exit code $LASTEXITCODE). Nothing was changed: the load is one transaction."
    }
    # Cached settings, price lists and users must not outlive the reload.
    docker compose exec -T redis redis-cli FLUSHALL | Out-Null
    if ($LASTEXITCODE -ne 0) {
        Write-Warning 'Redis could not be flushed; restart the backend if a login or a setting looks stale.'
    }
    $watch.Stop()
    Write-Host ("Demo data loaded in {0:mm\:ss} (mm:ss), Redis flushed." -f $watch.Elapsed)
    Write-Host 'Password of every user: MockPass!2026 (manager@example.test, rep1@example.test, rep2@example.test, rep03..rep07@mock.example.test)'
}
finally {
    Pop-Location
}
