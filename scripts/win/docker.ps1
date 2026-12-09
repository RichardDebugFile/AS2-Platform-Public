param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('start', 'stop')]
    [string]$Action
)

# Plataforma completa de deploy/docker desde Windows (start.bat / stop.bat): busca Git Bash y ejecuta
# deploy/docker/start.sh o stop.sh, que son los que saben arrancarla. Arranca con el perfil demo
# (OpenAS2 como socio de prueba y Mailpit) salvo que COMPOSE_PROFILES ya este definido.

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..\..')).Path
$deploy = Join-Path $root 'deploy\docker'

# Git Bash, no el bash de WSL (C:\Windows\System32\bash.exe): start.sh necesita las rutas de Windows.
function Find-GitBash {
    $candidates = @()
    $git = Get-Command git.exe -ErrorAction SilentlyContinue
    if ($git) {
        # git.exe vive en <Git>\cmd, <Git>\bin o <Git>\mingw64\bin: se sube hasta encontrar bin\bash.exe.
        $dir = Split-Path -Parent $git.Source
        for ($i = 0; $i -lt 3 -and $dir; $i++) {
            $candidates += Join-Path $dir 'bin\bash.exe'
            $dir = Split-Path -Parent $dir
        }
    }
    foreach ($key in 'HKLM:\SOFTWARE\GitForWindows', 'HKCU:\SOFTWARE\GitForWindows') {
        $install = (Get-ItemProperty -Path $key -ErrorAction SilentlyContinue).InstallPath
        if ($install) { $candidates += Join-Path $install 'bin\bash.exe' }
    }
    $candidates += Join-Path $env:ProgramFiles 'Git\bin\bash.exe'
    foreach ($candidate in $candidates) {
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    throw 'No se encontro Git Bash. Instala Git for Windows (https://git-scm.com/download/win).'
}

function Assert-Docker {
    if (!(Get-Command docker.exe -ErrorAction SilentlyContinue)) {
        throw 'Docker no esta instalado. Instala e inicia Docker Desktop.'
    }
    & docker.exe info *> $null
    if ($LASTEXITCODE -ne 0) { throw 'Docker Desktop no responde. Inicialo y vuelve a ejecutar este script.' }
}

# Valores no secretos del .env (nombre del servidor y puerto); la contrasena no se lee ni se muestra.
function Read-EnvValue($name, $default) {
    $file = Join-Path $deploy '.env'
    if (Test-Path -LiteralPath $file) {
        $line = Select-String -LiteralPath $file -Pattern "^$name=(.*)$" | Select-Object -First 1
        if ($line -and $line.Matches[0].Groups[1].Value) { return $line.Matches[0].Groups[1].Value }
    }
    return $default
}

# Otras plataformas encendidas (copias de verificacion, por ejemplo) compiten por memoria: con varias,
# Docker Desktop tarda tanto que los servicios no llegan a estar sanos a tiempo.
function Show-OtherContainers {
    $others = @(& docker.exe ps --format '{{.Label "com.docker.compose.project"}}' |
        Where-Object { $_ -and $_ -ne 'as2-platform' })
    if ($others.Count -ge 10) {
        $projects = ($others | Sort-Object -Unique) -join ', '
        Write-Host "AVISO: hay $($others.Count) contenedores de otros proyectos en marcha ($projects)."
        Write-Host '  Si el arranque falla por tiempo, detenlos con: docker compose -p <proyecto> stop'
        Write-Host ''
    }
}

try {
    Assert-Docker
    $bash = Find-GitBash
    if (!$env:COMPOSE_PROFILES) { $env:COMPOSE_PROFILES = 'demo' }

    Push-Location -LiteralPath $deploy
    try {
        if ($Action -eq 'stop') {
            & $bash ./stop.sh
            if ($LASTEXITCODE -ne 0) { throw 'stop.sh no termino bien. Revisa la salida.' }
            Write-Host 'Desde Windows se arranca de nuevo con start.bat.'
            exit 0
        }

        Show-OtherContainers
        # Sin --no-build: Docker reutiliza las capas de las imagenes si el codigo no cambio y las
        # reconstruye si cambio, asi nunca arranca una version vieja.
        & $bash ./start.sh
        if ($LASTEXITCODE -ne 0) {
            throw ('start.sh no termino bien. Vuelve a ejecutar start.bat (se puede repetir sin riesgo); ' +
                'si sigue fallando, reinicia Docker Desktop. Registros: docker compose logs <servicio>')
        }
    } finally { Pop-Location }

    $url = 'https://{0}:{1}' -f (Read-EnvValue 'SERVER_NAME' 'localhost'), (Read-EnvValue 'HTTPS_PORT' '443')
    $user = Read-EnvValue 'ADMIN_USER' 'admin'
    Write-Host ''
    Write-Host "Abriendo $url  (usuario $user; contrasena: ADMIN_PASSWORD en deploy\docker\.env)"
    Write-Host 'El certificado es autofirmado: el navegador pedira aceptarlo la primera vez.'
    Write-Host 'Para detener la plataforma: stop.bat'
    Start-Process $url
    exit 0
} catch {
    Write-Host "ERROR: $($_.Exception.Message)"
    exit 1
}
