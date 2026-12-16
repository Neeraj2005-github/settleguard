param([ValidateRange(55452, 65535)][int]$DatabasePort = 55453, [switch]$Benchmark, [switch]$VerifyBackend)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:\Program Files\Java\jdk-21' }
$pg = 'C:\Program Files\PostgreSQL\17\bin'
$node = (Get-Command node.exe).Source
$work = Join-Path $root ('.cache\release-system-' + [Guid]::NewGuid().ToString('N'))
$data = Join-Path $work 'data'
$passwordFile = Join-Path $work 'init-password'

function New-Secret {
    $bytes = New-Object byte[] 32
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($bytes) } finally { $generator.Dispose() }
    [Convert]::ToBase64String($bytes)
}

function Check-Exit($label) {
    if ($LASTEXITCODE -ne 0) { throw "$label failed with exit code $LASTEXITCODE" }
}

Push-Location $root
$started = $false
$preview = $null
try {
    if (!(git check-ignore $work)) { throw 'Verification scratch directory must be ignored' }
    $ports = @(8080, 5173, $DatabasePort)
    if (Get-NetTCPConnection -State Listen | Where-Object { $_.LocalPort -in $ports }) {
        throw 'A required release-verification port is already listening'
    }
    $null = New-Item -ItemType Directory -Path $work
    $bootstrapSecret = New-Secret
    try {
        Set-Content -LiteralPath $passwordFile -Value $bootstrapSecret -Encoding ascii
        & "$pg\initdb.exe" -D $data --username=sg_bootstrap --auth=scram-sha-256 --pwfile=$passwordFile --encoding=UTF8 --locale=C
        Check-Exit 'Isolated PostgreSQL initdb'
    } finally { Remove-Item -LiteralPath $passwordFile -ErrorAction SilentlyContinue }
    & "$pg\pg_ctl.exe" -D $data -l (Join-Path $work 'postgres.log') -o "-h 127.0.0.1 -p $DatabasePort -c log_min_error_statement=panic" -w start
    Check-Exit 'Isolated PostgreSQL startup'
    $started = $true

    $env:SETTLEGUARD_RELEASE_VERIFY = 'isolated-local'
    $env:SETTLEGUARD_RELEASE_JAVA = Join-Path $jdk 'bin\java.exe'
    $env:SETTLEGUARD_RELEASE_PSQL = Join-Path $pg 'psql.exe'
    $env:SETTLEGUARD_DB_PORT = "$DatabasePort"
    $env:SETTLEGUARD_DB_USER = 'sg_release'
    $env:SETTLEGUARD_DB_PASSWORD = New-Secret
    $env:SETTLEGUARD_JWT_KEY = New-Secret
    $env:SETTLEGUARD_BROWSER_ADMIN_PASSWORD = New-Secret
    $env:SETTLEGUARD_CORS_ORIGINS = 'http://localhost:5173'
    try {
        $env:PGPASSWORD = $bootstrapSecret
        @"
CREATE ROLE sg_release LOGIN PASSWORD '$env:SETTLEGUARD_DB_PASSWORD' NOSUPERUSER NOCREATEDB NOCREATEROLE;
CREATE DATABASE settleguard OWNER sg_release;
"@ | & "$pg\psql.exe" -Xw -h 127.0.0.1 -p $DatabasePort -U sg_bootstrap -d postgres -v ON_ERROR_STOP=1
        Check-Exit 'Isolated owner and database provisioning'
    } finally { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue }

    if ($VerifyBackend) {
        $env:PGPASSWORD = $bootstrapSecret
        try {
            "CREATE DATABASE settleguard_test OWNER sg_release;" | & "$pg\psql.exe" -Xw -h 127.0.0.1 -p $DatabasePort -U sg_bootstrap -d postgres -v ON_ERROR_STOP=1
            Check-Exit 'Isolated test database provisioning'
        } finally { Remove-Item Env:PGPASSWORD -ErrorAction SilentlyContinue }
        $env:SETTLEGUARD_TEST_DB_PORT = "$DatabasePort"
        $env:SETTLEGUARD_TEST_DB_USER = 'sg_release'
        $env:SETTLEGUARD_TEST_DB_PASSWORD = $env:SETTLEGUARD_DB_PASSWORD
        $env:JAVA_HOME = $jdk
        $maven = (Get-Command mvn.cmd -ErrorAction SilentlyContinue).Source
        if (!$maven) {
            $cache = Join-Path $env:USERPROFILE '.m2\wrapper\dists\apache-maven-3.9.11'
            $maven = (Get-ChildItem -LiteralPath $cache -Filter mvn.cmd -Recurse | Select-Object -First 1).FullName
        }
        & $maven -B -ntp -f backend/pom.xml clean verify
        Check-Exit 'Full Maven verification'
        return
    }

    if ($Benchmark) {
        if (!$env:SETTLEGUARD_BENCHMARK_OUTPUT) { $env:SETTLEGUARD_BENCHMARK_OUTPUT = '.cache/performance-baseline.json' }
        & $node tests/system/performance-benchmark.mjs
        Check-Exit 'Packaged performance benchmark'
        return
    }
    $preview = Start-Process -FilePath $node -ArgumentList 'node_modules/vite/bin/vite.js preview --host localhost --port 5173 --strictPort' `
        -WorkingDirectory (Join-Path $root 'frontend') -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $work 'preview-out.log') -RedirectStandardError (Join-Path $work 'preview-error.log')
    $deadline = [DateTime]::UtcNow.AddSeconds(30)
    do {
        if ($preview.HasExited) { throw 'Vite preview exited before it was ready' }
        $status = & curl.exe -s --max-time 2 -w '%{http_code}' -o NUL 'http://localhost:5173/login'
        if ($status -eq '200') { break }
        Start-Sleep -Milliseconds 350
    } while ([DateTime]::UtcNow -lt $deadline)
    if ($status -ne '200') { throw 'Vite preview did not become ready' }
    & $node tests/system/release-workflow.mjs
    Check-Exit 'Packaged browser workflow'
} finally {
    if ($preview -and !$preview.HasExited) {
        Stop-Process -Id $preview.Id -ErrorAction SilentlyContinue
        $null = $preview.WaitForExit(10000)
    }
    if ($started) { & "$pg\pg_ctl.exe" -D $data -m fast -w stop }
    Pop-Location
}
