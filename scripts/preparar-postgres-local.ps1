param([switch]$SoloDemo)

$ErrorActionPreference = 'Stop'
$psql = Join-Path $env:ProgramFiles 'PostgreSQL\18\bin\psql.exe'
if (-not (Test-Path -LiteralPath $psql)) {
    throw "No encuentro psql en '$psql'. Instala PostgreSQL 18 con las herramientas de línea de comandos."
}
$pgIsReady = Join-Path $env:ProgramFiles 'PostgreSQL\18\bin\pg_isready.exe'
if (-not (Test-Path -LiteralPath $pgIsReady)) {
    throw "No encuentro pg_isready en '$pgIsReady'. Instala PostgreSQL 18 con las herramientas de línea de comandos."
}
& $pgIsReady -q -h localhost -p 5432 -t 3 2>$null
if ($LASTEXITCODE -ne 0) {
    throw 'PostgreSQL no responde en localhost:5432. Inicia el servicio postgresql-x64-18 desde Servicios de Windows y vuelve a ejecutar este script.'
}
$securePassword = Read-Host 'Escribe la contraseña del usuario administrador postgres que elegiste al instalar PostgreSQL' -AsSecureString
$pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($securePassword)
$previousPgPassword = [Environment]::GetEnvironmentVariable('PGPASSWORD', 'Process')
try {
    $env:PGPASSWORD = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer)
    $psqlArgs = @('-X', '-v', 'ON_ERROR_STOP=1', '-h', 'localhost', '-p', '5432', '-U', 'postgres', '-d', 'postgres')
    $roleSql = @'
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'optifactory_demo') THEN
        CREATE ROLE optifactory_demo LOGIN PASSWORD 'demo-local-hu01';
    ELSE
        ALTER ROLE optifactory_demo WITH LOGIN PASSWORD 'demo-local-hu01';
    END IF;
END
$$;
'@
    & $psql @psqlArgs -c $roleSql
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo autenticar como postgres o preparar el usuario optifactory_demo.' }
    $databases = @('optifactory_demo_hu01_v13')
    if (-not $SoloDemo) { $databases += @('optifactory_test_api', 'optifactory_test_hu01') }
    foreach ($database in $databases) {
        $databaseOwner = (& $psql @psqlArgs -A -t -c "SELECT pg_get_userbyid(datdba) FROM pg_database WHERE datname = '$database'")
        if ($LASTEXITCODE -ne 0) { throw "No se pudo comprobar si existe la base $database." }
        $databaseOwner = [string]::Join('', @($databaseOwner)).Trim()
        if (-not $databaseOwner) {
            & $psql @psqlArgs -c "CREATE DATABASE $database OWNER optifactory_demo"
            if ($LASTEXITCODE -ne 0) { throw "No se pudo crear la base $database." }
        } elseif ($databaseOwner -ne 'optifactory_demo') {
            throw "Ya existe $database y pertenece a '$databaseOwner'. No cambiaré su propietario; revisa la base antes de continuar."
        }
    }
    Write-Host "Bases locales listas: $($databases -join ', ')."
    Write-Host 'Usuario: optifactory_demo. Clave local: demo-local-hu01.'
} finally {
    [Environment]::SetEnvironmentVariable('PGPASSWORD', $previousPgPassword, 'Process')
    [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer)
    $securePassword.Dispose()
}
