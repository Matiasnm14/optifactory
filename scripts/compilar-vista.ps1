$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot
$nodeCommands = @(Get-Command node -CommandType Application -All -ErrorAction SilentlyContinue)
if ($nodeCommands.Count -eq 0) {
    $nodeSearchPaths = @(
        (Join-Path $env:ProgramFiles 'nodejs\node.exe'),
        (Join-Path $env:LOCALAPPDATA 'Programs\nodejs\node.exe')
    )
    $nodeCommands = @($nodeSearchPaths | Where-Object { $_ -and (Test-Path -LiteralPath $_) } |
        ForEach-Object { Get-Item -LiteralPath $_ })
}
if ($nodeCommands.Count -eq 0) {
    throw 'Falta Node.js 18 o posterior. Instala Node.js y reinicia VS Code para que PowerShell encuentre node y npm.'
}
$nodeExecutable = $nodeCommands[0].Source
if (-not $nodeExecutable) { $nodeExecutable = $nodeCommands[0].FullName }
if (-not (Test-Path -LiteralPath $nodeExecutable)) {
    throw "No se encuentra el ejecutable de Node.js en '$nodeExecutable'. Reinicia VS Code o instala Node.js desde https://nodejs.org/."
}
$nodeVersion = (& $nodeExecutable --version 2>&1 | Out-String).Trim()
if ($LASTEXITCODE -ne 0 -or $nodeVersion -notmatch '^v(?<major>\d+)\.') {
    throw "No pude comprobar la versión de Node.js en '$nodeExecutable'."
}
if ([int]$Matches.major -lt 18) { throw "Se requiere Node.js 18 o posterior. Versión detectada: $nodeVersion" }
$nodeDirectory = Split-Path -Parent $nodeExecutable
if ($env:PATH -notlike "*$nodeDirectory*") { $env:PATH = "$nodeDirectory;$env:PATH" }
$npmCommand = Get-Command npm.cmd -CommandType Application -ErrorAction SilentlyContinue
$npmCandidates = @(
    (Join-Path $env:ProgramFiles 'nodejs\npm.cmd'),
    (Join-Path $nodeDirectory 'npm.cmd'),
    (Join-Path $nodeDirectory 'node_modules\npm\bin\npm-cli.js'),
    (Join-Path $env:ProgramFiles 'nodejs\node_modules\npm\bin\npm-cli.js')
)
$npmCandidates = @($npmCandidates | Where-Object { $_ -and (Test-Path -LiteralPath $_) })
if (-not $npmCommand -and $npmCandidates.Count -eq 0) {
    throw 'Se encontró Node.js pero falta npm. Instala Node.js incluyendo npm y reinicia VS Code.'
}
Push-Location (Join-Path $projectRoot 'frontend')
try {
    $npmExecutable = if ($npmCommand) { $npmCommand.Source } else { [string]$npmCandidates[0] }
    $npmArguments = if ($npmExecutable -match '\.js$') { @($npmExecutable) } else { @() }
    if ($npmArguments.Count -eq 0) { $npmRunner = $npmExecutable } else { $npmRunner = $nodeExecutable }
    $dependenciesReady = $false
    if (Test-Path -LiteralPath 'node_modules') {
        & $npmRunner @npmArguments ls --depth=0 --offline *> $null
        $dependenciesReady = $LASTEXITCODE -eq 0
    }
    if (-not $dependenciesReady) {
        & $npmRunner @npmArguments ci --ignore-scripts
        if ($LASTEXITCODE -ne 0) { throw 'No se pudieron instalar las dependencias.' }
    }
    & $nodeExecutable build.mjs
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo compilar la vista.' }
} finally { Pop-Location }
