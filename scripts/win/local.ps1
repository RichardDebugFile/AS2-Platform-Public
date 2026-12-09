param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('start', 'stop')]
    [string]$Action
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..\..')).Path
$data = Join-Path $root '.local-data'
$logs = Join-Path $data 'logs'
$stateFile = Join-Path $data 'windows.local.json'
$composeFile = Join-Path $root 'docker-compose.yml'
$services = [ordered]@{
    'auth-service' = 8083
    'partners-service' = 8081
    'documents-service' = 8084
    'alerts-service' = 8082
    'as2-adapter' = 8085
    'gateway' = 8765
}

function Save-State($state) {
    $state | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $stateFile -Encoding UTF8
}

function Find-Process($entry) {
    $process = Get-Process -Id $entry.pid -ErrorAction SilentlyContinue
    if ($process -and $process.StartTime.ToFileTimeUtc() -eq $entry.started) {
        return $process
    }
}

function Stop-Services($state) {
    foreach ($entry in $state.processes) {
        $process = Find-Process $entry
        if ($process) {
            Stop-Process -InputObject $process
            if (!$process.WaitForExit(10000)) { throw "No se detuvo $($entry.name)." }
            Write-Host "Detenido $($entry.name)."
        }
    }
}

function Assert-Docker {
    if (!(Get-Command docker.exe -ErrorAction SilentlyContinue)) {
        throw 'Docker no esta instalado. Instala e inicia Docker Desktop.'
    }
    try {
        & docker.exe info *> $null
        $available = $LASTEXITCODE -eq 0
    } catch {
        $available = $false
    }
    if (!$available) { throw 'Docker Desktop no responde. Inicialo y vuelve a ejecutar dev-start.bat.' }
}

function Assert-DatabaseOwner($project) {
    $ids = @(& docker.exe compose -p $project -f $composeFile ps --all -q db)
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo consultar la base de desarrollo.' }
    if ($ids.Count -eq 0) { return }
    $labels = & docker.exe inspect --format '{{json .Config.Labels}}' $ids[0] | ConvertFrom-Json
    if ($LASTEXITCODE -ne 0 -or $labels.'com.docker.compose.project.config_files' -ne $composeFile) {
        throw 'La base de Docker pertenece a otro checkout. Usa un proyecto de desarrollo aislado.'
    }
}

function Stop-Database($state) {
    Assert-Docker
    $env:AS2_DEV_DB_NAME = $state.database.name
    $env:DB_PORT = $state.database.port
    Assert-DatabaseOwner $state.database.project
    & docker.exe compose -p $state.database.project -f $composeFile stop db
    if ($LASTEXITCODE -ne 0) { throw 'Docker no pudo detener la base de desarrollo.' }
}

function Initialize-LocalKeys {
    $localKeys = Join-Path $data 'keys.local.json'
    if (!(Test-Path -LiteralPath $localKeys)) {
        $keys = [ordered]@{}
        $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
        try {
            foreach ($name in 'ALERTS_SECRET_KEY', 'PARTNERS_SECRET_KEY', 'AUTH_MFA_SECRET_KEY', 'AS2_KEYSTORE_PASSWORD') {
                $bytes = New-Object byte[] 32
                $rng.GetBytes($bytes)
                $keys[$name] = [Convert]::ToBase64String($bytes)
            }
        } finally {
            $rng.Dispose()
        }
        $keys | ConvertTo-Json | Set-Content -Encoding UTF8 -LiteralPath $localKeys
    }

    $keys = Get-Content -Raw -LiteralPath $localKeys | ConvertFrom-Json
    foreach ($name in 'ALERTS_SECRET_KEY', 'PARTNERS_SECRET_KEY', 'AUTH_MFA_SECRET_KEY') {
        if (![Environment]::GetEnvironmentVariable($name)) {
            [Environment]::SetEnvironmentVariable($name, $keys.$name)
        }
    }
    if (!$env:AS2_KEYSTORE_PATH) {
        $env:AS2_KEYSTORE_PATH = Join-Path $data 'as2-dev.p12'
        $env:AS2_KEY_ALIAS = 'as2-dev'
        $env:AS2_KEYSTORE_PASSWORD = $keys.AS2_KEYSTORE_PASSWORD
        if (!(Test-Path -LiteralPath $env:AS2_KEYSTORE_PATH)) {
            $keytool = Join-Path (Split-Path -Parent $env:JAVA) 'keytool.exe'
            $arguments = @('-genkeypair', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '3650',
                '-storetype', 'PKCS12', '-alias', $env:AS2_KEY_ALIAS, '-dname', 'CN=as2-dev.example',
                '-keystore', $env:AS2_KEYSTORE_PATH, '-storepass:env', 'AS2_KEYSTORE_PASSWORD')
            & $keytool @arguments
            if ($LASTEXITCODE -ne 0) { throw 'No se pudo generar la identidad AS2 de desarrollo.' }
        }
    }
}

# Un JAR que falta o es mas viejo que el codigo de su modulo (o que el pom raiz) arrancaria una version
# anterior a la de la consola: se compila todo antes de arrancar.
function Update-Jars {
    $rootPom = (Get-Item -LiteralPath (Join-Path $root 'pom.xml')).LastWriteTimeUtc
    $stale = @()
    foreach ($name in $services.Keys) {
        $jar = Join-Path $root "$name\target\$name-1.0-SNAPSHOT.jar"
        if (!(Test-Path -LiteralPath $jar)) { $stale += "$name (falta)"; continue }
        $built = (Get-Item -LiteralPath $jar).LastWriteTimeUtc
        $sources = @(Get-Item -LiteralPath (Join-Path $root "$name\pom.xml")) +
            @(Get-ChildItem -LiteralPath (Join-Path $root "$name\src\main") -Recurse -File)
        $newest = ($sources | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1).LastWriteTimeUtc
        if ($newest -gt $built -or $rootPom -gt $built) { $stale += $name }
    }
    if ($stale.Count -eq 0) { return }

    Write-Host "Compilando: JAR desactualizado o ausente en $($stale -join ', ')..."
    if (!(Get-Command mvn.cmd -ErrorAction SilentlyContinue)) {
        throw 'Maven no esta en el PATH. Instala Maven 3.9 o ejecuta scripts\win\dev-build.bat.'
    }
    $env:JAVA_HOME = Split-Path -Parent (Split-Path -Parent $env:JAVA)
    Push-Location -LiteralPath $root
    try {
        & mvn.cmd -B -q clean package -DskipTests
        if ($LASTEXITCODE -ne 0) { throw 'La compilacion fallo. Revisa la salida de Maven.' }
    } finally { Pop-Location }
    Write-Host 'Compilacion OK.'
}

function Start-TrackedProcess($name, $program, $arguments, $directory, $state) {
    $options = @{
        FilePath = $program
        ArgumentList = $arguments
        WorkingDirectory = $directory
        RedirectStandardOutput = Join-Path $logs "$name.log"
        RedirectStandardError = Join-Path $logs "$name.error.log"
        WindowStyle = 'Hidden'
        PassThru = $true
    }
    $process = Start-Process @options
    $entry = @{ name = $name; pid = $process.Id; started = $process.StartTime.ToFileTimeUtc() }
    $state.processes += $entry
    Save-State $state
    return $entry
}

function Wait-Ready($entry, $url, [switch]$Health) {
    $clock = [Diagnostics.Stopwatch]::StartNew()
    while ($clock.Elapsed.TotalSeconds -lt 120) {
        if (!(Find-Process $entry)) { break }
        $response = & curl.exe --noproxy '*' --silent --fail --max-time 3 $url
        if ($LASTEXITCODE -eq 0 -and (!$Health -or ($response | ConvertFrom-Json).status -eq 'UP')) { return }
        Start-Sleep -Seconds 1
    }
    throw "$($entry.name) no quedo listo. Revisa .local-data\logs\$($entry.name).log y su .error.log."
}

$lock = $null
$state = $null
$rollbackDatabase = $false
try {
    if ($Action -eq 'stop' -and !(Test-Path -LiteralPath $data)) {
        Write-Host 'No hay procesos registrados por dev-start.bat para este checkout.'
        exit 0
    }
    $null = New-Item -ItemType Directory -Path $data -Force
    $lock = [IO.File]::Open((Join-Path $data 'windows.lock'), 'OpenOrCreate', 'ReadWrite', 'None')
    if (Test-Path -LiteralPath $stateFile) {
        $previous = Get-Content -Raw -LiteralPath $stateFile | ConvertFrom-Json
    }

    if ($Action -eq 'stop') {
        if ($previous) {
            Stop-Services $previous
            Stop-Database $previous
            Remove-Item -LiteralPath $stateFile
        }
        Write-Host 'Entorno Windows detenido. Se conservan los datos locales.'
        exit 0
    }

    Assert-Docker
    if ($previous) {
        foreach ($entry in $previous.processes) {
            if (Find-Process $entry) { throw 'El entorno ya esta iniciado. Usa dev-stop.bat antes de reiniciarlo.' }
        }
    }
    $ports = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port
    foreach ($port in @($services.Values) + 5173) {
        if ($port -in $ports) { throw "El puerto $port esta ocupado. Libera ese puerto antes de iniciar." }
    }
    Update-Jars

    $frontend = Join-Path $root 'frontend'
    $node = (Get-Command node.exe).Source
    $vite = Join-Path $frontend 'node_modules\vite\bin\vite.js'
    if (!(Test-Path -LiteralPath $vite)) {
        Push-Location -LiteralPath $frontend
        try {
            & npm.cmd ci
            if ($LASTEXITCODE -ne 0) { throw 'No se pudieron instalar las dependencias de la consola.' }
        } finally { Pop-Location }
    }
    $null = New-Item -ItemType Directory -Path $logs -Force
    $folders = @{ AS2_STORAGE_ROOT = 'partners'; AS2_SHARED_ROOT = 'erp'; AS2_DATA_ROOT = 'documents' }
    foreach ($name in $folders.Keys) {
        $folder = [Environment]::GetEnvironmentVariable($name)
        if (!$folder) {
            $folder = Join-Path $data $folders[$name]
            [Environment]::SetEnvironmentVariable($name, $folder)
        }
        $null = New-Item -ItemType Directory -Path $folder -Force
    }
    Initialize-LocalKeys

    $project = if ($env:COMPOSE_PROJECT_NAME) { $env:COMPOSE_PROJECT_NAME } else { 'as2-platform-dev' }
    if ($project -eq 'as2-platform') { throw 'El modo Windows requiere un proyecto Docker de desarrollo.' }
    if (!$env:AS2_DEV_DB_NAME) { $env:AS2_DEV_DB_NAME = 'as2platform-dev-db' }
    if (!$env:DB_PORT) { $env:DB_PORT = '5432' }
    Assert-DatabaseOwner $project
    $runningDb = & docker.exe compose -p $project -f $composeFile ps --status running -q db
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo consultar la base de desarrollo.' }
    $state = @{ processes = @(); database = @{ project = $project; name = $env:AS2_DEV_DB_NAME; port = $env:DB_PORT } }
    Save-State $state
    $rollbackDatabase = !$runningDb
    Write-Host 'Esperando a PostgreSQL...'
    & docker.exe compose -p $project -f $composeFile up -d --wait --wait-timeout 120 db
    if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL no quedo listo. Revisa docker compose logs db.' }

    if (!$env:LOG_FORMAT -or $env:LOG_FORMAT -eq 'json') { $env:LOG_FORMAT = 'logstash' }
    if (!$env:AS2_PUBLIC_URL) { $env:AS2_PUBLIC_URL = 'http://localhost:8765/as2/receive' }
    if (!$env:AS2_MDN_CALLBACK_URL) {
        $env:AS2_MDN_CALLBACK_URL = 'http://localhost:8765/internal/as2/mdn-callback'
    }
    foreach ($name in $services.Keys) {
        $env:SERVER_PORT = [string]$services[$name]
        $env:SERVER_ADDRESS = '127.0.0.1'
        if ($name -in 'auth-service', 'partners-service', 'documents-service', 'alerts-service') {
            $db = $name.Replace('-service', '')
            $env:DB_URL = "jdbc:postgresql://127.0.0.1:$($env:DB_PORT)/$db"
            $env:DB_USERNAME = $db
            $env:DB_PASSWORD = $db
        }
        Write-Host "Iniciando $name..."
        $entry = Start-TrackedProcess $name $env:JAVA "-jar $name\target\$name-1.0-SNAPSHOT.jar" $root $state
        Wait-Ready $entry "http://127.0.0.1:$($services[$name])/actuator/health" -Health
        Write-Host "$name listo."
    }

    $console = Start-TrackedProcess 'frontend' $node 'node_modules/vite/bin/vite.js --host localhost --port 5173 --strictPort --open' $frontend $state
    Wait-Ready $console 'http://localhost:5173'
    Write-Host 'Consola lista en http://localhost:5173. Registros en .local-data\logs.'
    Write-Host 'Usuario inicial: admin / admin123 (o ADMIN_PASSWORD si lo definiste antes del primer inicio).'
    Write-Host 'Usa scripts\win\dev-stop.bat al terminar.'
    exit 0
} catch {
    Write-Host "ERROR: $($_.Exception.Message)"
    if ($Action -eq 'start' -and $state) {
        try {
            Stop-Services $state
            if ($rollbackDatabase) { Stop-Database $state }
            Remove-Item -LiteralPath $stateFile
        } catch {
            Write-Host "No se completo la detencion. Usa dev-stop.bat. $($_.Exception.Message)"
        }
    }
    exit 1
} finally {
    if ($lock) { $lock.Dispose() }
}
