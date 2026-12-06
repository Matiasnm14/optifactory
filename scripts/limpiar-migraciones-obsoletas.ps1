$migrationDirectory = Join-Path (Split-Path $PSScriptRoot) 'data\target\classes\db\migration'
foreach ($fileName in @('V6__consulta_estados_lineas.sql', 'V7__contrato_estados_lineas.sql')) {
    $obsoleteFile = Join-Path $migrationDirectory $fileName
    if (Test-Path -LiteralPath $obsoleteFile) {
        Remove-Item -LiteralPath $obsoleteFile -Force
    }
}
