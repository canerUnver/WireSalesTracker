# Times the main read endpoints against a running backend loaded with mock data.
# Usage: .\benchmark-api.ps1 [-BaseUrl http://localhost:8081] [-Runs 3] [-Out results.csv]
param(
    [string]$BaseUrl = 'http://localhost:8081',
    [int]$Runs = 3,
    [string]$Out = ''
)
$ErrorActionPreference = 'Stop'
$password = 'MockPass!2026'

function Login($email) {
    $body = @{ email = $email; password = $password; deviceName = 'benchmark' } | ConvertTo-Json
    (Invoke-RestMethod -Uri "$BaseUrl/api/auth/login" -Method Post -ContentType 'application/json' -Body $body).accessToken
}

$tokens = @{ MANAGER = (Login 'manager@example.test'); REP = (Login 'rep05@mock.example.test') }
$today = Get-Date
$yearAgo = $today.AddYears(-1).ToString('yyyy-MM-dd')
$fiveYearsAgo = $today.AddYears(-5).ToString('yyyy-MM-dd')
$to = $today.ToString('yyyy-MM-dd')
$weekStart = $today.AddDays(-(([int]$today.DayOfWeek + 6) % 7)).ToString('yyyy-MM-dd')

$cases = @(
    @('REP', '/api/me/badges'),
    @('REP', '/api/quotes/my-follow-ups'),
    @('REP', '/api/quotes/my-open'),
    @('REP', '/api/quotes/mine'),
    @('REP', '/api/quotes/mine?q=q-2025'),
    @('REP', '/api/customers?q=&page=0&size=50'),
    @('REP', '/api/customers?q=steel&page=0&size=50'),
    @('REP', '/api/leads'),
    @('MANAGER', '/api/me/badges'),
    @('MANAGER', '/api/customers?q=&page=0&size=50'),
    @('MANAGER', '/api/customers?q=metal&page=0&size=50'),
    @('MANAGER', '/api/quotes/team'),
    @('MANAGER', '/api/quotes/team?page=200'),
    @('MANAGER', '/api/quotes/team?q=q-2024-01'),
    @('MANAGER', "/api/quotes/summary?from=$yearAgo&to=$to"),
    @('MANAGER', '/api/quotes/awaiting-confirmation'),
    @('MANAGER', '/api/price-approvals'),
    @('MANAGER', '/api/price-approvals?status=PENDING'),
    @('MANAGER', '/api/leads'),
    @('MANAGER', '/api/reports/open-pipeline'),
    @('MANAGER', "/api/reports/follow-up?from=$yearAgo&to=$to"),
    @('MANAGER', "/api/reports/won?from=$yearAgo&to=$to"),
    @('MANAGER', "/api/reports/won?from=$fiveYearsAgo&to=$to"),
    @('MANAGER', "/api/reports/missed?from=$yearAgo&to=$to"),
    @('MANAGER', "/api/reports/rep-performance?from=$yearAgo&to=$to"),
    @('MANAGER', "/api/reports/inquiry-response?from=$yearAgo&to=$to"),
    @('MANAGER', "/api/reports/lead-source?from=$yearAgo&to=$to"),
    @('MANAGER', "/api/reports/order-confirmation?from=$yearAgo&to=$to"),
    @('MANAGER', "/api/reports/price-discipline?from=$yearAgo&to=$to"),
    @('MANAGER', "/api/reports/price-map?from=$yearAgo&to=$to"),
    @('MANAGER', "/api/reports/trade-measure-exposure?from=$yearAgo&to=$to"),
    @('MANAGER', '/api/reports/reorder-radar'),
    @('MANAGER', "/api/reports/target-attainment?from=$yearAgo&to=$to"),
    @('MANAGER', "/api/reports/weekly-digest?weekStart=$weekStart")
)

$results = foreach ($c in $cases) {
    $role, $path = $c
    # curl.exe, not Invoke-WebRequest: PowerShell 5.1 spends seconds parsing multi-MB bodies, which hides server time.
    $times = @(); $status = 0; $bytes = 0
    for ($i = 0; $i -lt $Runs; $i++) {
        $curlResult = & curl.exe -s -o NUL --max-time 120 -H "Authorization: Bearer $($tokens[$role])" `
            -w '%{http_code} %{size_download} %{time_total}' "$BaseUrl$path"
        $code, $size, $secs = $curlResult.Split(' ')
        $status = [int]$code; $bytes = [long]$size
        $times += [double]::Parse($secs, [Globalization.CultureInfo]::InvariantCulture) * 1000
    }
    $sorted = $times | Sort-Object
    [pscustomobject]@{
        Role = $role; Path = $path; Status = $status; KB = [Math]::Round($bytes / 1KB, 1)
        MedianMs = [Math]::Round($sorted[[int][Math]::Floor($sorted.Count / 2)], 0)
        MaxMs = [Math]::Round(($sorted | Select-Object -Last 1), 0)
    }
}

$results | Format-Table -AutoSize | Out-String -Width 200
if ($Out) { $results | Export-Csv -Path $Out -NoTypeInformation; "Saved to $Out" }
