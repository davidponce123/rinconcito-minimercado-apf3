param(
    [string]$PostgresBin = 'C:\Program Files\PostgreSQL\18\bin',
    [string]$BackupDirectory = (Join-Path $env:USERPROFILE 'Documents\Rinconcito-respaldos'),
    [switch]$VerifyRestore
)
# Respaldo local previo a actualizar. No modifica ni elimina la base original.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$config = @{}
Get-Content -LiteralPath (Join-Path $root '.env') -Encoding UTF8 | ForEach-Object {
    if ($_ -match '^\s*([A-Z_]+)=(.*)$') { $config[$matches[1]] = $matches[2] }
}
$uri = [Uri]($config.DB_URL -replace '^jdbc:', '')
if ($uri.Host -notin @('localhost','127.0.0.1','::1')) { throw 'Este script solo respalda PostgreSQL local.' }
$destination = [IO.Path]::GetFullPath($BackupDirectory)
if ($destination.StartsWith([IO.Path]::GetFullPath($root), [StringComparison]::OrdinalIgnoreCase)) {
    throw 'El respaldo debe guardarse fuera del repositorio.'
}
New-Item -ItemType Directory -Path $destination -Force | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$backup = Join-Path $destination "rinconcito-$stamp.dump"
$port = if ($uri.Port -gt 0) { $uri.Port } else { 5432 }
$database = [Uri]::UnescapeDataString($uri.AbsolutePath.TrimStart('/'))
$connection = @('-w','-h',$uri.Host,'-p',"$port",'-U',$config.DB_USER)
$oldPassword = $env:PGPASSWORD
try {
    $env:PGPASSWORD = $config.DB_PASSWORD
    & (Join-Path $PostgresBin 'pg_dump.exe') @connection -d $database -Fc -f "$backup.partial"
    if ($LASTEXITCODE -ne 0) { throw 'Falló pg_dump; no actualizar la base.' }
    & (Join-Path $PostgresBin 'pg_restore.exe') --list "$backup.partial" | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Archivo de respaldo inválido.' }
    Move-Item -LiteralPath "$backup.partial" -Destination $backup
    $hash = (Get-FileHash -LiteralPath $backup -Algorithm SHA256).Hash
    Set-Content -LiteralPath "$backup.sha256" -Value "$hash  $([IO.Path]::GetFileName($backup))" -Encoding ASCII
    Write-Output "Respaldo verificado: $backup"
    if ($VerifyRestore) {
        $restoreDatabase = 'rinconcito_restore_' + (Get-Date -Format 'yyyyMMddHHmmss')
        & (Join-Path $PostgresBin 'createdb.exe') @connection $restoreDatabase
        if ($LASTEXITCODE -ne 0) { throw 'No se pudo crear una base nueva para verificar el respaldo.' }
        & (Join-Path $PostgresBin 'pg_restore.exe') @connection --exit-on-error --no-owner --no-acl -d $restoreDatabase $backup
        if ($LASTEXITCODE -ne 0) { throw 'Falló la restauración de prueba; no actualizar la base original.' }
        Write-Output "Punto de restauración comprobado: $restoreDatabase (base original intacta)."
    }
} finally { $env:PGPASSWORD = $oldPassword }
