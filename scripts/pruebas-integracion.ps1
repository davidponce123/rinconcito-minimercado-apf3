param(
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$Maven = 'mvn',
    [string]$PostgresBin = 'C:\Program Files\PostgreSQL\18\bin',
    [int]$Port = 55440,
    [string[]]$MavenGoals = @('clean','package')
)
# Solo clúster sintético local. No lee credenciales de .env ni usa la base de la aplicación.
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $projectRoot
$testRoot = Join-Path $projectRoot '.local'
$cluster = Join-Path $testRoot 'pg-test'
$buildLog = Join-Path $testRoot 'final-build.log'
New-Item -ItemType Directory -Force -Path $testRoot | Out-Null
if (!(Test-Path -LiteralPath (Join-Path $PostgresBin 'postgres.exe'))) { throw 'No se encontró PostgreSQL.' }
if (!$JavaHome -or !(Test-Path -LiteralPath (Join-Path $JavaHome 'bin\java.exe'))) { throw 'Indica -JavaHome con un JDK25.' }
if (Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue) { throw "Puerto $Port ocupado; no se tocará ese servidor." }
if (!(Test-Path -LiteralPath (Join-Path $cluster 'PG_VERSION'))) {
    & (Join-Path $PostgresBin 'initdb.exe') -D $cluster -U rinconcito_test --auth=trust --encoding=UTF8 --locale=C
    if ($LASTEXITCODE -ne 0) { throw 'Falló initdb.' }
}
$oldJava = $env:JAVA_HOME
$oldUrl = $env:RINCONCITO_TEST_DB_URL
$oldUser = $env:RINCONCITO_TEST_DB_USER
$oldPassword = $env:RINCONCITO_TEST_DB_PASSWORD
$server = $null
try {
    $server = Start-Process -FilePath (Join-Path $PostgresBin 'postgres.exe') -ArgumentList @('-D',('"'+$cluster+'"'),'-h','127.0.0.1','-p',"$Port") -WindowStyle Hidden -PassThru
    $ready = $false
    for ($attempt=0; $attempt -lt 30; $attempt++) {
        & (Join-Path $PostgresBin 'pg_isready.exe') -h 127.0.0.1 -p $Port *> $null
        if ($LASTEXITCODE -eq 0) { $ready=$true; break }
        Start-Sleep -Milliseconds 500
    }
    if (!$ready) { throw 'El clúster de pruebas no inició.' }
    $exists = & (Join-Path $PostgresBin 'psql.exe') -h 127.0.0.1 -p $Port -U rinconcito_test -d postgres -Atc "SELECT 1 FROM pg_database WHERE datname='rinconcito_test_final'"
    if ($exists -ne '1') {
        & (Join-Path $PostgresBin 'createdb.exe') -h 127.0.0.1 -p $Port -U rinconcito_test rinconcito_test_final
        if ($LASTEXITCODE -ne 0) { throw 'No se pudo crear la base de pruebas.' }
    }
    $env:JAVA_HOME=$JavaHome
    $env:RINCONCITO_TEST_DB_URL="jdbc:postgresql://127.0.0.1:${Port}/rinconcito_test_final"
    $env:RINCONCITO_TEST_DB_USER='rinconcito_test'
    $env:RINCONCITO_TEST_DB_PASSWORD=''
    & $Maven @MavenGoals *> $buildLog
    $result=$LASTEXITCODE
    Get-Content -LiteralPath $buildLog -Tail 35
    if ($result -ne 0) { throw "Maven terminó con código $result. Revisar $buildLog" }
} finally {
    if ($server -and !$server.HasExited) { & (Join-Path $PostgresBin 'pg_ctl.exe') -D $cluster -m fast -w stop }
    $env:JAVA_HOME=$oldJava
    $env:RINCONCITO_TEST_DB_URL=$oldUrl
    $env:RINCONCITO_TEST_DB_USER=$oldUser
    $env:RINCONCITO_TEST_DB_PASSWORD=$oldPassword
}
