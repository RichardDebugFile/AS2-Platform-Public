# Instalación en un comando en Windows (HU-22). Ejecuta install.sh con Git Bash, que trae Git para
# Windows, y le pasa los mismos argumentos. Requiere Docker Desktop en marcha.
#   powershell -ExecutionPolicy Bypass -File .\install.ps1
#   powershell -ExecutionPolicy Bypass -File .\install.ps1 --no-build
#   $env:COMPOSE_PROFILES = "demo"; .\install.ps1      con OpenAS2 y Mailpit
$ErrorActionPreference = "Stop"

# Solo sirve el bash de Git para Windows. El de System32 y el alias de WindowsApps abren WSL, que no
# entiende rutas como G:/... ni comparte la configuración de Docker Desktop de la misma forma.
function Test-GitBash([string] $ruta) {
    if (-not $ruta -or -not (Test-Path $ruta)) { return $false }
    try { $sistema = & $ruta -c "uname -s" 2>$null } catch { return $false }
    return ($LASTEXITCODE -eq 0 -and "$sistema" -match "MINGW|MSYS")
}

$candidatos = @()
# La instalación de Git en uso, se haya instalado como se haya instalado (instalador, scoop, winget):
# git --exec-path devuelve <raíz>/mingw64/libexec/git-core.
$execPath = $null
try { $execPath = & git --exec-path 2>$null } catch { }
if ($execPath) {
    $raiz = ($execPath -replace '\\', '/') -replace '/(mingw64|mingw32|clangarm64|usr)/libexec/git-core/?$', ''
    $candidatos += "$raiz/bin/bash.exe", "$raiz/usr/bin/bash.exe"
}
$candidatos += @(
    (Join-Path $env:ProgramFiles "Git\bin\bash.exe"),
    (Join-Path $env:LOCALAPPDATA "Programs\Git\bin\bash.exe"),
    (Join-Path $env:USERPROFILE "scoop\apps\git\current\bin\bash.exe")
)
if (${env:ProgramFiles(x86)}) { $candidatos += (Join-Path ${env:ProgramFiles(x86)} "Git\bin\bash.exe") }

$bash = $candidatos | Where-Object { Test-GitBash $_ } | Select-Object -First 1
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
Write-Host "Git Bash: $bash"
& $bash $script @args
exit $LASTEXITCODE
