# Loads the high-volume mock data into the LOCAL DEV database (docker compose service "postgres").
# WIPES all business data and all users. See README.md.
#
# Usage (from anywhere):  powershell -File backend\dev-data\load-mock-data.ps1
$ErrorActionPreference = 'Stop'

$repoRoot = Resolve-Path (Join-Path $PSScriptRoot '..\..')
$sqlFile = Join-Path $PSScriptRoot 'mock_data.sql'

Push-Location $repoRoot
try {
    $watch = [System.Diagnostics.Stopwatch]::StartNew()
    # Pipe the file through stdin as raw UTF-8 bytes (the script is pure ASCII, but this keeps it safe).
    Get-Content -Path $sqlFile -Raw -Encoding UTF8 |
        docker compose exec -T postgres psql -U sales -d sales -v ON_ERROR_STOP=1 -v confirm_wipe=yes -f -
    if ($LASTEXITCODE -ne 0) {
        throw "mock_data.sql failed (psql exit code $LASTEXITCODE). Nothing was changed: the load is one transaction."
    }
    $watch.Stop()
    Write-Host ("Mock data loaded in {0:mm\:ss} (mm:ss)." -f $watch.Elapsed)
    Write-Host 'Shared mock password: MockPass!2026 (manager@example.test, rep1@example.test, rep2@example.test, ...@mock.example.test)'
}
finally {
    Pop-Location
}
