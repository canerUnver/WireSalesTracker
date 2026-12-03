# Starts the local development stack: PostgreSQL + Redis (Docker), the Spring Boot backend and the web app.
#
#   .\dev.cmd                 backend + web (default)
#   .\dev.cmd -Mobile         also start the Expo dev server
#   .\dev.cmd -Only backend   only Docker + backend
#   .\dev.cmd -Only web       only the web app (expects a running backend)
#   .\dev.cmd -NoBrowser      do not open the browser
#   .\dev.cmd -DemoData       reload the demo dataset first (WIPES all business data, takes seconds, flushes Redis)
#   .\stop.cmd                stop everything this script started
#
# Each app runs in its own console window so its logs stay visible. Run it again at any time: parts that are
# already running are reused, not started twice.
param(
    [ValidateSet('all', 'backend', 'web')]
    [string]$Only = 'all',
    [switch]$Mobile,
    [switch]$NoBrowser,
    [switch]$DemoData,
    [int]$BackendPort = 8081,  # 8080 is taken by an unrelated Apache on this machine
    [int]$WebPort = 5173
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$stateDir = Join-Path $root '.dev'
$pidFile = Join-Path $stateDir 'pids.json'

function Step($msg) { Write-Host "`n==> $msg" -ForegroundColor Cyan }
function Ok($msg) { Write-Host "    $msg" -ForegroundColor Green }
function Info($msg) { Write-Host "    $msg" }
function Fail($msg) { Write-Host "`nERROR: $msg" -ForegroundColor Red; exit 1 }

# Runs a native program; its stderr (progress, warnings) must not abort the script under PowerShell 5.1.
# Returns the exit code. -Quiet hides all output.
function Invoke-Native([string]$exe, [string[]]$arguments, [switch]$Quiet) {
    $old = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        if ($Quiet) { & $exe @arguments *> $null } else { & $exe @arguments 2>&1 | ForEach-Object { "    $_" } | Out-Host }
    } finally { $ErrorActionPreference = $old }
    return $LASTEXITCODE
}

function Test-PortListening([int]$port) {
    [bool](Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue)
}

function Test-BackendHealthy([int]$port) {
    try {
        $r = Invoke-RestMethod -Uri "http://localhost:$port/actuator/health" -TimeoutSec 3
        return $r.status -eq 'UP'
    } catch { return $false }
}

function Save-Pid([string]$name, [int]$processId) {
    New-Item -ItemType Directory -Force $stateDir | Out-Null
    $state = @{}
    if (Test-Path $pidFile) {
        (Get-Content $pidFile -Raw | ConvertFrom-Json).PSObject.Properties | ForEach-Object { $state[$_.Name] = $_.Value }
    }
    $state[$name] = $processId
    $state | ConvertTo-Json | Set-Content -Path $pidFile -Encoding utf8
}

# Opens a new console window that runs $command in $dir and stays open, so logs and errors remain readable.
function Start-Window([string]$title, [string]$dir, [string]$command) {
    $script = "`$Host.UI.RawUI.WindowTitle = '$title'; Set-Location '$dir'; $command"
    $p = Start-Process powershell -PassThru -ArgumentList '-NoExit', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-Command', $script
    return $p.Id
}

# --- Environment (.env) --------------------------------------------------------------------------------------
Step 'Loading .env'
$envFile = Join-Path $root '.env'
if (-not (Test-Path $envFile)) {
    Fail ".env is missing. Copy .env.example to .env and fill in DB_PASSWORD and APP_JWT_SECRET."
}
foreach ($line in Get-Content $envFile) {
    if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$') {
        $value = $Matches[2]
        if ($value -match '^"(.*)"$' -or $value -match "^'(.*)'$") { $value = $Matches[1] }
        if ($value -ne '') { Set-Item -Path "env:$($Matches[1])" -Value $value }
    }
}
$env:SERVER_PORT = "$BackendPort"
Ok '.env loaded'

# --- Backend: Docker (PostgreSQL + Redis), JDK, Spring Boot ---------------------------------------------------
if ($Only -ne 'web') {
    if (-not $env:APP_JWT_SECRET -or $env:APP_JWT_SECRET.Length -lt 32) {
        Fail 'APP_JWT_SECRET in .env must be at least 32 characters.'
    }

    Step 'Docker (PostgreSQL + Redis)'
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) { Fail 'Docker is not installed.' }
    if ((Invoke-Native docker @('info') -Quiet) -ne 0) {
        $desktop = Join-Path $env:ProgramFiles 'Docker\Docker\Docker Desktop.exe'
        if (-not (Test-Path $desktop)) { Fail 'Docker is not running. Start Docker Desktop and try again.' }
        Info 'Docker Desktop is not running; starting it (this can take a minute)...'
        Start-Process $desktop
        $deadline = (Get-Date).AddMinutes(3)
        do {
            Start-Sleep -Seconds 3
            $ready = (Invoke-Native docker @('info') -Quiet) -eq 0
        } while (-not $ready -and (Get-Date) -lt $deadline)
        if (-not $ready) { Fail 'Docker Desktop did not start within 3 minutes.' }
    }
    Push-Location $root
    try {
        # --wait blocks until the healthchecks in docker-compose.yml pass.
        if ((Invoke-Native docker @('compose', 'up', '-d', '--wait', 'postgres', 'redis')) -ne 0) { Fail 'docker compose up failed (see the output above).' }
    } finally { Pop-Location }
    Ok 'PostgreSQL (localhost:5433) and Redis (localhost:6379) are healthy'

    # Demo data (opt-in): reload before the backend starts. A brand-new database has no tables until the backend has
    # run its Flyway migrations once; then the load happens right after the backend is up (see below).
    $demoLoaded = $false
    if ($DemoData) {
        Step 'Demo data'
        $schemaReady = (docker compose -f (Join-Path $root 'docker-compose.yml') exec -T postgres psql -U sales -d sales -tAc "select to_regclass('public.app_user') is not null" 2>$null) -match 't'
        if ($schemaReady) {
            if ((Invoke-Native powershell @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', (Join-Path $root 'backend\dev-data\load-demo-data.ps1'))) -ne 0) { Fail 'Loading the demo data failed (see the output above).' }
            $demoLoaded = $true
        } else {
            Info 'The database has no tables yet; the demo data is loaded as soon as the backend has migrated it.'
        }
    }

    Step "Backend (http://localhost:$BackendPort)"
    if (Test-BackendHealthy $BackendPort) {
        Ok 'Already running; reusing it.'
    } else {
        if (Test-PortListening $BackendPort) {
            Fail "Port $BackendPort is used by another program. Free it or pass -BackendPort <port>."
        }
        # Spring Boot 4 needs JDK 21+. Prefer JAVA_HOME if it is new enough, else the newest installed JDK.
        $jdks = @()
        $searchDirs = @("$env:ProgramFiles\Eclipse Adoptium", "$env:ProgramFiles\Java", "$env:ProgramFiles\Microsoft",
            "$env:ProgramFiles\Zulu", "$env:ProgramFiles\Amazon Corretto")
        $candidates = @()
        if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
        foreach ($d in $searchDirs) {
            if (Test-Path $d) { $candidates += (Get-ChildItem $d -Directory | ForEach-Object FullName) }
        }
        foreach ($c in $candidates) {
            $release = Join-Path $c 'release'
            if ((Test-Path (Join-Path $c 'bin\java.exe')) -and (Test-Path $release)) {
                $m = Select-String -Path $release -Pattern 'JAVA_VERSION="(\d+)'
                if ($m) { $jdks += [pscustomobject]@{ Path = $c; Major = [int]$m.Matches[0].Groups[1].Value } }
            }
        }
        $jdk = $jdks | Where-Object Major -ge 21 | Sort-Object Major -Descending | Select-Object -First 1
        if (-not $jdk) { Fail 'No JDK 21+ found. Install Temurin JDK 25 (https://adoptium.net).' }
        $env:JAVA_HOME = $jdk.Path
        $env:Path = "$($jdk.Path)\bin;$env:Path"
        Info "Using JDK $($jdk.Major): $($jdk.Path)"

        # spring-boot:run compiles only what changed, then starts the app. The window inherits this process's env.
        $backendDir = Join-Path $root 'backend'
        $id = Start-Window "Sales backend :$BackendPort" $backendDir '.\mvnw.cmd -q spring-boot:run'
        Save-Pid 'backend' $id
        Info 'Started in a new window; waiting for /actuator/health (first start compiles, ~1-2 min)...'
        $deadline = (Get-Date).AddMinutes(5)
        while (-not (Test-BackendHealthy $BackendPort)) {
            if ((Get-Date) -gt $deadline) { Fail 'Backend did not become healthy within 5 minutes. Check the backend window.' }
            if (-not (Get-Process -Id $id -ErrorAction SilentlyContinue)) { Fail 'The backend window was closed.' }
            Start-Sleep -Seconds 3
        }
        Ok 'Backend is UP'
    }
    if ($DemoData -and -not $demoLoaded) {
        Step 'Demo data (after the first migration)'
        if ((Invoke-Native powershell @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', (Join-Path $root 'backend\dev-data\load-demo-data.ps1'))) -ne 0) { Fail 'Loading the demo data failed (see the output above).' }
    }
}

# --- Web (Vite) ---------------------------------------------------------------------------------------------
if ($Only -ne 'backend') {
    Step 'Web app'
    if (-not (Get-Command npm -ErrorAction SilentlyContinue)) { Fail 'Node.js is not installed (https://nodejs.org).' }
    if (-not (Test-BackendHealthy $BackendPort)) {
        Write-Host "    Warning: no backend on port $BackendPort; logins and data will fail until it runs." -ForegroundColor Yellow
    }
    $webDir = Join-Path $root ''
    if (-not (Test-Path (Join-Path $webDir 'node_modules'))) {
        Info 'Installing npm packages (first run only)...'
        Push-Location $webDir
        try { if ((Invoke-Native npm.cmd @('install')) -ne 0) { Fail 'npm install failed.' } } finally { Pop-Location }
    }
    # Use the first free port from $WebPort on (an older dev server may still sit on 5173 with a wrong proxy).
    $port = $WebPort
    while (Test-PortListening $port) { $port++ }
    if ($port -ne $WebPort) { Info "Port $WebPort is busy; using $port." }
    $env:APP_API_URL = "http://localhost:$BackendPort"
    $id = Start-Window "Sales web :$port" $webDir "npm run dev -- --port $port --strictPort"
    Save-Pid 'web' $id
    $deadline = (Get-Date).AddSeconds(60)
    while (-not (Test-PortListening $port)) {
        if ((Get-Date) -gt $deadline) { Fail 'The web server did not start within 60 s. Check the web window.' }
        Start-Sleep -Seconds 1
    }
    $webUrl = "http://localhost:$port"
    Ok "Web is running at $webUrl (API proxied to $env:APP_API_URL)"
    if (-not $NoBrowser) { Start-Process $webUrl }
}

# --- Mobile (Expo), optional ---------------------------------------------------------------------------------
if ($Mobile) {
    Step 'Mobile (Expo)'
    $mobileDir = Join-Path $root ''
    if (-not (Test-Path (Join-Path $mobileDir 'node_modules'))) {
        Push-Location $mobileDir
        try { if ((Invoke-Native npm.cmd @('install')) -ne 0) { Fail 'npm install failed.' } } finally { Pop-Location }
    }
    $id = Start-Window 'Sales mobile (Expo)' $mobileDir 'npx expo start'
    Save-Pid 'mobile' $id
    Ok 'Expo started in a new window; scan the QR code with Expo Go.'
}

Write-Host ''
Write-Host 'Ready. Login: manager@example.test / MockPass!2026 (mock data). Stop everything with .\stop.cmd' -ForegroundColor Green
