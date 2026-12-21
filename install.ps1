# Instalación en un comando en Windows (HU-22). Ejecuta install.sh con Git Bash, que trae Git para
# Windows, y le pasa los mismos argumentos. Requiere Docker Desktop en marcha.
#   powershell -ExecutionPolicy Bypass -File .\install.ps1
#   powershell -ExecutionPolicy Bypass -File .\install.ps1 --no-build
#   $env:COMPOSE_PROFILES = "demo"; .\install.ps1      con OpenAS2 y Mailpit
$ErrorActionPreference = "Stop"

$candidatos = @(
    (Join-Path $env:ProgramFiles "Git\bin\bash.exe"),
    (Join-Path ${env:ProgramFiles(x86)} "Git\bin\bash.exe"),
    (Join-Path $env:LOCALAPPDATA "Programs\Git\bin\bash.exe")
)
$bash = $candidatos | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
if (-not $bash) {
    # El bash.exe de System32 es el de WSL: no ve Docker Desktop igual ni las rutas de Windows.
    $bash = Get-Command bash.exe -All -ErrorAction SilentlyContinue |
        Where-Object { $_.Source -notlike "*\System32\*" } | Select-Object -First 1 -ExpandProperty Source
}
if (-not $bash) {
    Write-Error "No se encontró Git Bash. Instale Git para Windows (https://git-scm.com/download/win) y repita."
    exit 1
}

docker info *> $null
if ($LASTEXITCODE -ne 0) {
    Write-Error "Docker no responde. Inicie Docker Desktop y repita."
    exit 1
}

# Barras normales: dirname en bash no separa con "\" y el script no hallaría su carpeta.
$script = (Join-Path $PSScriptRoot "install.sh") -replace '\\', '/'
& $bash $script @args
exit $LASTEXITCODE
