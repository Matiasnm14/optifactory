$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot
$psql = Join-Path $env:ProgramFiles 'PostgreSQL\18\bin\psql.exe'
if (-not (Test-Path -LiteralPath $psql)) {
    throw "No encuentro psql en '$psql'. Ejecuta primero scripts/preparar-postgres-local.ps1."
}
$service = Get-Service -Name 'postgresql-x64-18' -ErrorAction SilentlyContinue
if (-not $service -or $service.Status -ne 'Running') {
    throw 'Inicia el servicio postgresql-x64-18 en Servicios de Windows antes de ejecutar las pruebas.'
}
Push-Location $projectRoot
# El módulo data pudo haber compilado las migraciones preliminares V6/V7.
& (Join-Path $PSScriptRoot 'limpiar-migraciones-obsoletas.ps1')
$testEnvironment = [ordered]@{
    OPTIFACTORY_API_TEST_DB_URL = 'jdbc:postgresql://localhost:5432/optifactory_test_api'
    OPTIFACTORY_HU01_TEST_DB_URL = 'jdbc:postgresql://localhost:5432/optifactory_test_hu01'
    OPTIFACTORY_HU22_TEST_DB_URL = 'jdbc:postgresql://localhost:5432/optifactory_test_hu01'
    OPTIFACTORY_HU23_TEST_DB_URL = 'jdbc:postgresql://localhost:5432/optifactory_test_hu01'
    OPTIFACTORY_TEST_DB_URL = 'jdbc:postgresql://localhost:5432/optifactory_test_api'
    OPTIFACTORY_TEST_DB_USERNAME = 'optifactory_demo'
    OPTIFACTORY_TEST_DB_PASSWORD = 'demo-local-hu01'
}
$previousEnvironment = @{}
foreach ($name in $testEnvironment.Keys) {
    $previousEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
    [Environment]::SetEnvironmentVariable($name, $testEnvironment[$name], 'Process')
}
$previousPgPassword = [Environment]::GetEnvironmentVariable('PGPASSWORD', 'Process')
try {
    $env:PGPASSWORD = 'demo-local-hu01'
    & $psql -X -v ON_ERROR_STOP=1 -h localhost -p 5432 -U optifactory_demo -d optifactory_test_api -c 'DROP SCHEMA IF EXISTS roles_legacy_test CASCADE'
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo limpiar el esquema auxiliar roles_legacy_test.' }
    foreach ($database in @('optifactory_test_api', 'optifactory_test_hu01')) {
        Write-Host "Limpiando únicamente la base temporal $database..."
        & $psql -X -v ON_ERROR_STOP=1 -h localhost -p 5432 -U optifactory_demo -d $database -c 'DROP SCHEMA IF EXISTS public CASCADE'
        if ($LASTEXITCODE -ne 0) { throw "No se pudo limpiar $database." }
        & $psql -X -v ON_ERROR_STOP=1 -h localhost -p 5432 -U optifactory_demo -d $database -c 'CREATE SCHEMA public AUTHORIZATION optifactory_demo'
        if ($LASTEXITCODE -ne 0) { throw "No se pudo preparar el esquema de $database." }
    }
    Write-Host 'Ejecutando las pruebas contra bases locales separadas de optifactory_demo_hu01_v13...'
    # La demo puede mantener abierto el JAR de la API. Las pruebas no necesitan
    # volver a empaquetar el ejecutable, así que se omite solo ese paso Maven.
    & .\mvnw.cmd -B -ntp '-Dspring-boot.repackage.skip=true' verify
    if ($LASTEXITCODE -ne 0) { throw 'Falló la verificación automatizada.' }
} finally {
    [Environment]::SetEnvironmentVariable('PGPASSWORD', $previousPgPassword, 'Process')
    foreach ($name in $testEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $previousEnvironment[$name], 'Process')
    }
    Pop-Location
}
