$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot
Push-Location $projectRoot
try {
    $psql = Join-Path $env:ProgramFiles 'PostgreSQL\18\bin\psql.exe'
    if (-not (Test-Path -LiteralPath $psql)) {
        throw "No encuentro psql en '$psql'. Instala PostgreSQL 18 incluyendo Command Line Tools."
    }
    $pgIsReady = Join-Path $env:ProgramFiles 'PostgreSQL\18\bin\pg_isready.exe'
    if (-not (Test-Path -LiteralPath $pgIsReady)) {
        throw "No encuentro pg_isready en '$pgIsReady'. Instala PostgreSQL 18 incluyendo Command Line Tools."
    }
    & $pgIsReady -q -h localhost -p 5432 -t 3 2>$null
    if ($LASTEXITCODE -ne 0) {
        throw 'PostgreSQL no responde en localhost:5432. Inicia el servicio postgresql-x64-18 desde Servicios de Windows y vuelve a ejecutar este comando.'
    }

    $dbPassword = $env:OPTIFACTORY_DEMO_DB_PASSWORD
    if (-not $dbPassword) { $dbPassword = 'demo-local-hu01' }
    function Test-DemoDatabaseConnection {
        $previousPassword = [Environment]::GetEnvironmentVariable('PGPASSWORD', 'Process')
        $previousErrorAction = $ErrorActionPreference
        try {
            $ErrorActionPreference = 'Continue'
            $env:PGPASSWORD = $dbPassword
            $result = & $psql -X -A -t -v ON_ERROR_STOP=1 -h localhost -p 5432 -U optifactory_demo -d optifactory_demo_hu01_v13 -c 'SELECT 1' 2>$null
            $querySucceeded = $LASTEXITCODE -eq 0 -and [string]::Join('', @($result)).Trim() -eq '1'
            return $querySucceeded
        } finally {
            $ErrorActionPreference = $previousErrorAction
            [Environment]::SetEnvironmentVariable('PGPASSWORD', $previousPassword, 'Process')
        }
    }
    if (-not (Test-DemoDatabaseConnection)) {
        if ($env:OPTIFACTORY_DEMO_DB_PASSWORD) {
            throw 'No se pudo conectar con OPTIFACTORY_DEMO_DB_PASSWORD. Revisa esa variable y prueba de nuevo.'
        }
        Write-Host 'Primera ejecución: prepara PostgreSQL. Escribe la contraseña de postgres cuando se solicite.'
        & (Join-Path $PSScriptRoot 'preparar-postgres-local.ps1') -SoloDemo
        if ($LASTEXITCODE -ne 0) { throw 'No se pudo preparar PostgreSQL para la demo.' }
        if (-not (Test-DemoDatabaseConnection)) {
            throw 'PostgreSQL se preparó, pero la aplicación no pudo conectarse a optifactory_demo_hu01_v13.'
        }
    }

    $port8080 = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue
    if ($port8080) { throw 'El puerto 8080 ya está ocupado. Detén la aplicación que lo usa y vuelve a ejecutar este comando.' }

    & (Join-Path $PSScriptRoot 'compilar-vista.ps1')
    if ($LASTEXITCODE -ne 0) { throw 'La compilación de la vista React falló.' }
    & (Join-Path $PSScriptRoot 'limpiar-migraciones-obsoletas.ps1')
    & .\mvnw.cmd -B -ntp package -DskipTests
    if ($LASTEXITCODE -ne 0) { throw 'La compilación del backend falló.' }
    Write-Host 'Abre http://localhost:8080/monitoreo/ · Usuario: sebas-sst · Clave predeterminada: demo-hu01-local'
    java -jar optifacotry-api/target/optifacotry-api-0.0.1-SNAPSHOT.jar --spring.profiles.active=demo
} finally { Pop-Location }
