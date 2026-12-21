@echo off
setlocal DisableDelayedExpansion
set "AGENTREVIEW_LAUNCHER=%~f0"
set "PWSH="
call :check_pwsh "%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe"
if not defined PWSH call :check_pwsh "%ProgramFiles%\PowerShell\7\pwsh.exe"
if not defined PWSH for /f "delims=" %%I in ('where.exe pwsh.exe 2^>nul') do if not defined PWSH call :check_pwsh "%%I"
if not defined PWSH (
    echo No compatible PowerShell was found. Enable Windows PowerShell 5.1 or install PowerShell 7.
    set "RESULT=1"
    goto hold
)

set "RUNNER=%TEMP%\agentreview-%RANDOM%-%RANDOM%-%RANDOM%.ps1"
"%PWSH%" -NoLogo -NoProfile -Command "$source = [IO.File]::ReadAllText($env:AGENTREVIEW_LAUNCHER); $marker = '(?m)^:__AGENTREVIEW_' + 'POWERSHELL__\r?$'; $parts = $source -split $marker, 2; if ($parts.Length -ne 2) { throw 'Embedded launcher is missing.' }; $file = [IO.File]::Open($env:RUNNER, 'CreateNew'); $writer = [IO.StreamWriter]::new($file); try { $writer.Write($parts[1]) } finally { $writer.Dispose() }"
if errorlevel 1 (
    set "RESULT=1"
    goto hold
)
"%PWSH%" -NoLogo -NoProfile -ExecutionPolicy RemoteSigned -File "%RUNNER%" %*
set "RESULT=%ERRORLEVEL%"
del /q "%RUNNER%" >nul 2>&1
if "%RESULT%"=="0" (
    echo Command completed successfully.
) else (
    echo Command failed ^(exit code %RESULT%^). See the message above.
)

:hold
echo.
if not defined AGENTREVIEW_NO_PAUSE pause
exit /b %RESULT%

:check_pwsh
if not exist "%~1" exit /b 0
"%~1" -NoLogo -NoProfile -Command "if ($PSVersionTable.PSVersion -lt [version]'5.1') { exit 1 }" >nul 2>&1
if not errorlevel 1 set "PWSH=%~1"
exit /b 0

:__AGENTREVIEW_POWERSHELL__
#requires -Version 5.1
param(
    [ValidateSet('start', 'stop', 'toggle')] [string] $Mode = 'toggle',
    [ValidateSet('All', 'Backend', 'Frontend')] [string] $Component = 'All',
    [switch] $WithAi,
    [switch] $Build,
    [switch] $Dev,
    [ValidateRange(0, 65535)] [int] $Port,
    [ValidateRange(1, 65535)] [int] $AiPort = 8000,
    [uri] $ApiTarget = $(if ($env:AGENTREVIEW_API_TARGET) { $env:AGENTREVIEW_API_TARGET } else { 'http://127.0.0.1:8080' })
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $env:AGENTREVIEW_LAUNCHER
$backendDir = Join-Path $root 'backend'
$frontendDir = Join-Path $root 'frontend'


$script:RuntimeDirectory = Join-Path $root 'logs/services'

function Invoke-ServiceLock {
    param([string] $Group, [scriptblock] $Action)

    New-Item -ItemType Directory -Path $script:RuntimeDirectory -Force | Out-Null
    $path = Join-Path $script:RuntimeDirectory "$Group.lock"
    try {
        $lock = [IO.File]::Open($path, 'OpenOrCreate', 'ReadWrite', 'None')
    } catch [IO.IOException] {
        throw "Another $Group start or stop is in progress. Try again after it finishes."
    }
    try {
        & $Action
    } finally {
        $lock.Dispose()
    }
}

function Get-ServiceRun {
    param([string] $Name)

    $path = Join-Path $script:RuntimeDirectory "$Name.json"
    if (!(Test-Path -LiteralPath $path)) { return }
    $record = Get-Content -LiteralPath $path -Raw | ConvertFrom-Json
    $process = Get-Process -Id $record.pid -ErrorAction SilentlyContinue
    if (!$process -or [string] $process.StartTime.ToUniversalTime().Ticks -ne $record.startTicks) {
        Remove-Item -LiteralPath $path
        return
    }
    [pscustomobject] @{ Record = $record; Process = $process }
}

function Stop-ServiceRun {
    param([string] $Name)

    $run = Get-ServiceRun $Name
    if (!$run) {
        Write-Host "$Name is not running under these scripts."
        return
    }
    Stop-ServiceProcess $run.Process
    Remove-Item -LiteralPath (Join-Path $script:RuntimeDirectory "$Name.json")
    Write-Host "Stopped $Name."
}

function Stop-ServiceProcess {
    param([Diagnostics.Process] $Process)

    if ($Process.HasExited) { return }
    try {
        & "$env:SystemRoot\System32\taskkill.exe" /PID $Process.Id /T /F 2>&1 | Out-Null
    } catch {
        if (!$Process.HasExited) { throw }
    }
    if (!$Process.WaitForExit(8000)) {
        throw "Process $($Process.Id) did not stop."
    }
}

function Wait-ServiceHttp {
    param([Diagnostics.Process] $Process, [uri] $Url, [int] $TimeoutSeconds)

    $timer = [Diagnostics.Stopwatch]::StartNew()
    do {
        if ($Process.HasExited) { throw "The process exited with code $($Process.ExitCode)." }
        try {
            $request = [Net.WebRequest]::CreateHttp($Url)
            $request.Proxy = $null
            $request.Timeout = 2000
            $response = $request.GetResponse()
            try {
                if ($response.StatusCode -eq 200 -and !$Process.HasExited) { return }
            } finally {
                $response.Dispose()
            }
        } catch [Net.WebException] {
            if ($_.Exception.Response) { $_.Exception.Response.Dispose() }
            # A starting server may refuse the connection until it is ready.
        }
        Start-Sleep -Milliseconds 400
    } while ($timer.Elapsed.TotalSeconds -lt $TimeoutSeconds)
    throw "Timed out waiting for $Url."
}

function Start-ServiceRun {
    param(
        [string] $Name, [string] $FilePath, [string[]] $Arguments, [string] $Directory,
        [uri] $HealthUrl, [string] $Variant, [hashtable] $Environment = @{}, [int] $TimeoutSeconds = 60
    )

    $existing = Get-ServiceRun $Name
    $stdout = Join-Path $script:RuntimeDirectory "$Name.stdout.log"
    $stderr = Join-Path $script:RuntimeDirectory "$Name.stderr.log"
    if ($existing) {
        if ($existing.Record.variant -ne $Variant -or $existing.Record.url -ne $HealthUrl.AbsoluteUri) {
            throw "$Name is already running with different options. Stop it before changing modes or ports."
        }
        Wait-ServiceHttp $existing.Process $HealthUrl 5
        Write-Host "$Name is already running at $($HealthUrl.GetLeftPart('Authority'))."
        return $false
    }

    $portCheck = [Net.Sockets.TcpClient]::new()
    try {
        try {
            $portCheck.Connect('127.0.0.1', $HealthUrl.Port)
            throw "Port $($HealthUrl.Port) is already in use. Choose another port or stop its owner."
        } catch [Net.Sockets.SocketException] {
            if ($_.Exception.SocketErrorCode -ne [Net.Sockets.SocketError]::ConnectionRefused) { throw }
        }
    } finally {
        $portCheck.Dispose()
    }

    $path = Join-Path $script:RuntimeDirectory "$Name.json"
    $previousEnvironment = @{}
    try {
        foreach ($variableName in $Environment.Keys) {
            $previousEnvironment[$variableName] = [Environment]::GetEnvironmentVariable($variableName)
            [Environment]::SetEnvironmentVariable($variableName, $Environment[$variableName])
        }
        $process = Start-Process -FilePath $FilePath -ArgumentList $Arguments -WorkingDirectory $Directory `
            -WindowStyle Hidden -PassThru -RedirectStandardOutput $stdout -RedirectStandardError $stderr
    } finally {
        foreach ($variableName in $previousEnvironment.Keys) {
            [Environment]::SetEnvironmentVariable($variableName, $previousEnvironment[$variableName])
        }
    }
    try {
        @{
            pid = $process.Id
            startTicks = [string] $process.StartTime.ToUniversalTime().Ticks
            url = $HealthUrl.AbsoluteUri
            variant = $Variant
        } | ConvertTo-Json -Compress | Set-Content -LiteralPath $path
        Wait-ServiceHttp $process $HealthUrl $TimeoutSeconds
    } catch {
        $failure = $_.Exception.Message
        Stop-ServiceProcess $process
        if (Test-Path -LiteralPath $path) { Remove-Item -LiteralPath $path }
        throw "$Name startup failed. $failure Logs: $stdout and $stderr"
    }
    Write-Host "Started $Name at $($HealthUrl.GetLeftPart('Authority')). Logs: $script:RuntimeDirectory"
    return $true
}

function Test-BackendJar {
    param([string] $Path)

    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) { return $false }
    if ($PSVersionTable.PSEdition -eq 'Desktop') { Add-Type -AssemblyName System.IO.Compression.FileSystem }
    try {
        $archive = [IO.Compression.ZipFile]::OpenRead($Path)
        try {
            $manifest = $archive.GetEntry('META-INF/MANIFEST.MF')
            if (!$manifest) { return $false }
            $reader = [IO.StreamReader]::new($manifest.Open())
            try {
                $header = $reader.ReadToEnd()
            } finally {
                $reader.Dispose()
            }
            return ($header -match '(?m)^Main-Class: org\.springframework\.boot\.loader\.launch\.JarLauncher\r?$' -and
                $null -ne $archive.GetEntry('BOOT-INF/classes/com/agentreview/AgentReviewApplication.class'))
        } finally {
            $archive.Dispose()
        }
    } catch [IO.InvalidDataException] {
        return $false
    }
}


function Start-Backend {
    param([switch] $WithAi, [switch] $Build, [int] $Port, [int] $AiPort)

    Invoke-ServiceLock 'backend' {
        $variant = if ($WithAi) { "AI:$AiPort" } else { 'RULE' }
        $healthUrl = "http://127.0.0.1:$Port/api-docs"
        $running = Get-ServiceRun 'backend'
        if ($running) {
            if ($Build -or $running.Record.variant -ne $variant -or $running.Record.url -ne $healthUrl) {
                throw 'Stop the backend before rebuilding or changing its mode or ports.'
            }
            Wait-ServiceHttp $running.Process $healthUrl 5
            if ($WithAi) {
                $ai = Get-ServiceRun 'ai-service'
                if (!$ai) { throw 'The AI service stopped. Run backend/stop.ps1 before restarting in AI mode.' }
                Wait-ServiceHttp $ai.Process "http://127.0.0.1:$AiPort/internal/health" 5
            }
            Write-Host "Backend is already running at http://127.0.0.1:$Port."
            return
        }

        $config = @{ DB_HOST = '127.0.0.1'; DB_PORT = '3306'; DB_NAME = 'agent_review' }
        $modelKeys = 'GLM_API_KEY', 'DEEPSEEK_API_KEY', 'OPENAI_API_KEY'
        foreach ($name in @('DB_HOST', 'DB_PORT', 'DB_NAME', 'MYSQL_USERNAME', 'MYSQL_PASSWORD',
            'JWT_SECRET', 'AI_SERVICE_SHARED_SECRET', 'STORAGE_ROOT', 'GLM_BASE_URL', 'GLM_MODEL', 'REVIEW_CREDENTIAL_SECRET') + $modelKeys) {
            foreach ($level in 'Process', 'User', 'Machine') {
                $value = [Environment]::GetEnvironmentVariable($name, $level)
                if ($null -ne $value) {
                    $config[$name] = $value
                    break
                }
            }
        }
        foreach ($name in 'MYSQL_USERNAME', 'JWT_SECRET', 'AI_SERVICE_SHARED_SECRET', 'STORAGE_ROOT') {
            if ([string]::IsNullOrWhiteSpace($config[$name])) {
                throw "Set $name in the environment before starting the backend."
            }
        }
        if (!$config.ContainsKey('MYSQL_PASSWORD')) {
            throw 'Set MYSQL_PASSWORD in the environment before starting the backend.'
        }
        if ($WithAi -and $Port -eq $AiPort) {
            throw 'The Java and AI services need different ports.'
        }

        $java = (Get-Command java.exe -ErrorAction Stop).Source
        $jar = Join-Path $backendDir 'agent-review-backend.jar'
        $pom = Join-Path $backendDir 'pom.xml'
        if ((Test-Path -LiteralPath $pom) -or $Build -or !(Test-BackendJar $jar)) {
            $jar = Join-Path $backendDir 'target/agent-review-backend-0.1.0-SNAPSHOT.jar'
            $needsBuild = $Build -or !(Test-BackendJar $jar)
            if (!$needsBuild -and (Test-Path -LiteralPath $pom)) {
                $jarTime = (Get-Item -LiteralPath $jar).LastWriteTimeUtc
                $needsBuild = (Get-Item -LiteralPath $pom).LastWriteTimeUtc -gt $jarTime -or $null -ne (
                    Get-ChildItem -LiteralPath (Join-Path $backendDir 'src/main') -File -Recurse |
                        Where-Object LastWriteTimeUtc -gt $jarTime | Select-Object -First 1)
            }
            if ($needsBuild) {
                if (!(Test-Path -LiteralPath $pom)) {
                    throw 'The backend JAR is missing or incomplete. Extract a fresh runtime package, or build from the source project.'
                }
                Write-Host 'Building an executable backend JAR with Maven...'
                & mvn.cmd -f $pom -DskipTests package
                if ($LASTEXITCODE -ne 0) { throw 'Maven could not build the backend.' }
            }
        }
        if (!(Test-BackendJar $jar)) { throw 'The backend build did not produce an executable Spring Boot JAR.' }

        $aiStarted = $false
        try {
            if ($WithAi) {
                $aiDir = (Resolve-Path (Join-Path $root 'ai-service')).Path
                $python = Join-Path $aiDir '.venv/Scripts/python.exe'
                if (!(Test-Path -LiteralPath $python)) {
                    throw 'Create the ai-service/.venv and install requirements.txt before using -WithAi.'
                }
                $aiConfig = @{}
                foreach ($name in @('AI_SERVICE_SHARED_SECRET', 'STORAGE_ROOT', 'GLM_BASE_URL', 'GLM_MODEL') + $modelKeys) {
                    if ($config.ContainsKey($name)) { $aiConfig[$name] = $config[$name] }
                }
                $aiStarted = Start-ServiceRun -Name 'ai-service' -FilePath $python -Directory $aiDir `
                    -Arguments @('-m', 'uvicorn', 'app.main:app', '--host', '127.0.0.1', '--port', "$AiPort") `
                    -HealthUrl "http://127.0.0.1:$AiPort/internal/health" -Variant 'AI' -Environment $aiConfig
                $config['AI_SERVICE_BASE_URL'] = "http://127.0.0.1:$AiPort"
            } else {
                foreach ($name in $modelKeys) { $config[$name] = $null }
            }

            Start-ServiceRun -Name 'backend' -FilePath $java -Directory $backendDir `
                -Arguments @('-jar', ('"' + $jar + '"'), '--server.address=127.0.0.1', "--server.port=$Port") `
                -HealthUrl $healthUrl -Variant $variant -Environment $config -TimeoutSeconds 85 | Out-Null
        } catch {
            if ($aiStarted) { Stop-ServiceRun 'ai-service' }
            throw
        }
    }
}

function Start-Frontend {
    param([switch] $Dev, [int] $Port, [uri] $ApiTarget)

    if (!$Port) {
        $Port = if ($Dev) { 5173 } else { 4173 }
    }
    if (!$ApiTarget.IsAbsoluteUri -or $ApiTarget.Scheme -notin 'http', 'https' -or $ApiTarget.UserInfo) {
        throw 'ApiTarget must be an absolute HTTP(S) address without credentials.'
    }

    Invoke-ServiceLock 'frontend' {
        $vite = Join-Path $frontendDir 'node_modules/vite/bin/vite.js'
        if ($Dev -and !(Test-Path -LiteralPath (Join-Path $frontendDir 'index.html'))) {
            throw 'Use preview mode for the packaged frontend. Development mode requires the source.'
        }
        if (!(Test-Path -LiteralPath $vite)) {
            Write-Host 'Installing frontend dependencies for the first run...'
            Push-Location $frontendDir
            try {
                & npm.cmd ci
                if ($LASTEXITCODE -ne 0) { throw 'npm could not install the frontend dependencies.' }
            } finally {
                Pop-Location
            }
        }
        if (!$Dev -and !(Test-Path -LiteralPath (Join-Path $frontendDir 'dist/index.html'))) {
            Push-Location $frontendDir
            try {
                & npm.cmd run build
                if ($LASTEXITCODE -ne 0) { throw 'Vite could not build the frontend.' }
            } finally {
                Pop-Location
            }
        }
        $command = if ($Dev) { 'dev' } else { 'preview' }
        $node = (Get-Command node.exe -ErrorAction Stop).Source
        Start-ServiceRun -Name 'frontend' -FilePath $node -Directory $frontendDir `
            -Arguments @(('"' + $vite + '"'), $command, '--host', '127.0.0.1', '--port', "$Port", '--strictPort') `
            -HealthUrl "http://127.0.0.1:$Port/" -Variant "$command $($ApiTarget.AbsoluteUri)" `
            -Environment @{ AGENTREVIEW_API_TARGET = $ApiTarget.AbsoluteUri } | Out-Null
    }
}

function Get-LocalSetting {
    param([string[]] $Names)
    foreach ($name in $Names) {
        foreach ($scope in 'Process', 'User', 'Machine') {
            $value = [Environment]::GetEnvironmentVariable($name, $scope)
            if ($null -ne $value) { return $value }
        }
    }
}

function Set-DatabaseEnvironment {
    $url = Get-LocalSetting DB_URL
    $db = if ($url) { [Uri]($url -replace '^jdbc:', '') }
    $hostName = if ($db) { $db.Host } else { Get-LocalSetting DB_HOST }
    if ($hostName -and $hostName -notin '127.0.0.1', 'localhost') { throw 'The all-in-one launcher requires local MySQL.' }
    $env:DB_HOST = '127.0.0.1'
    $env:DB_PORT = if ($db.Port -gt 0) { "$($db.Port)" } elseif ($portValue = Get-LocalSetting DB_PORT) { $portValue } else { '3306' }
    $env:DB_NAME = if ($name = Get-LocalSetting DB_NAME) { $name } else { 'agent_review' }
    $env:MYSQL_HOME = Get-LocalSetting MYSQL_HOME
    if (!$env:MYSQL_HOME -and ($mysqlCommand = Get-Command mysql.exe -ErrorAction SilentlyContinue)) {
        $env:MYSQL_HOME = Split-Path -Parent (Split-Path -Parent $mysqlCommand.Source)
    }
    $env:MYSQL_USERNAME = Get-LocalSetting MYSQL_USERNAME, DB_USERNAME
    $env:MYSQL_PASSWORD = Get-LocalSetting MYSQL_PASSWORD, DB_PASSWORD
    if (!$env:MYSQL_USERNAME -or $null -eq $env:MYSQL_PASSWORD) {
        throw 'Set the local MySQL username and password in the environment.'
    }
}

function Test-DatabasePort {
    $socket = [Net.Sockets.TcpClient]::new()
    try {
        $socket.Connect($env:DB_HOST, [int] $env:DB_PORT)
        return $true
    } catch [Net.Sockets.SocketException] {
        if ($_.Exception.SocketErrorCode -ne [Net.Sockets.SocketError]::ConnectionRefused) { throw }
        return $false
    } finally {
        $socket.Dispose()
    }
}

function Get-MySqlConfiguration {
    param([string] $MySqlExecutable)

    $configured = Get-LocalSetting MYSQL_DEFAULTS_FILE
    if ($configured) {
        if (!(Test-Path -LiteralPath $configured -PathType Leaf)) {
            throw "MYSQL_DEFAULTS_FILE does not point to a file: $configured"
        }
        $configured = (Get-Item -LiteralPath $configured).FullName
    }

    $registered = @(
        Get-CimInstance Win32_Service -Filter "PathName LIKE '%mysqld.exe%'" -ErrorAction SilentlyContinue |
            ForEach-Object {
                if ($_.PathName -match '^\s*(?:"([^"]+)"|([^"]+?\.exe))\s+(.*)$') {
                    $executable = if ($Matches[1]) { $Matches[1] } else { $Matches[2] }
                    $arguments = $Matches[3]
                    if ([Environment]::ExpandEnvironmentVariables($executable) -eq $MySqlExecutable -and
                        $arguments -match '(?:^|\s)"?--defaults-file=(?:"([^"]+)"|([^"]+)"(?=\s|$)|([^\s"]+))') {
                        $path = $Matches[1], $Matches[2], $Matches[3] | Where-Object { $_ } | Select-Object -First 1
                        $path = [Environment]::ExpandEnvironmentVariables($path)
                        if (Test-Path -LiteralPath $path -PathType Leaf) {
                            $path = (Get-Item -LiteralPath $path).FullName
                            if (!$configured -or $path -eq $configured) {
                                [pscustomobject] @{ Path = $path; ServiceName = $_.Name; State = $_.State; StartMode = $_.StartMode }
                            }
                        }
                    }
                }
            }
    )
    if ($registered.Count -gt 1) {
        throw 'Multiple MySQL configurations match this installation. Set MYSQL_DEFAULTS_FILE to the configuration for this database.'
    }
    if ($registered.Count -eq 1) { return $registered[0] }
    if ($configured) { return [pscustomobject] @{ Path = $configured } }

    $paths = @((Join-Path $env:MYSQL_HOME 'my.ini'))
    if ($env:ProgramData) {
        $paths += Join-Path $env:ProgramData "MySQL/$(Split-Path $env:MYSQL_HOME -Leaf)/my.ini"
    }
    foreach ($path in $paths) {
        if (Test-Path -LiteralPath $path -PathType Leaf) { return [pscustomobject] @{ Path = $path } }
    }
    throw "No MySQL configuration was found. Set MYSQL_DEFAULTS_FILE to the existing my.ini. Checked: $($paths -join ', ')"
}

function Start-WindowsMySqlService {
    param($Configuration)

    $name = $Configuration.ServiceName
    if ($Configuration.State -ne 'Running' -and $Configuration.State -ne 'Start Pending') {
        if ($Configuration.StartMode -eq 'Disabled') { throw "The Windows MySQL service $name is disabled." }
        try {
            Start-Service -Name $name -ErrorAction Stop
        } catch {
            $principal = [Security.Principal.WindowsPrincipal]::new([Security.Principal.WindowsIdentity]::GetCurrent())
            if ($principal.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) { throw }
            Write-Host "Approve the Windows prompt to start the MySQL service $name."
            try {
                $sc = Join-Path ([Environment]::SystemDirectory) 'sc.exe'
                $result = Start-Process -FilePath $sc -ArgumentList 'start', ('"' + $name + '"') -Verb RunAs -WindowStyle Hidden -PassThru -Wait
            } catch {
                throw "Could not start the Windows MySQL service $name. Approve the administrator prompt or start it in Windows Services. $($_.Exception.Message)"
            }
            # 1056 means another process started the service in the meantime.
            if ($result.ExitCode -notin 0, 1056) {
                throw "Windows could not start the MySQL service $name (error $($result.ExitCode)). Configuration: $($Configuration.Path)."
            }
        }
    }
    for ($attempt = 0; $attempt -lt 40; $attempt++) {
        if (Test-DatabasePort) { Write-Host "Windows MySQL service $name is ready."; return }
        if ((Get-Service -Name $name).Status -eq 'Stopped') { break }
        Start-Sleep -Milliseconds 500
    }
    throw "Windows MySQL service $name did not listen on port $env:DB_PORT. Check the service configuration: $($Configuration.Path)."
}

function Start-LocalDatabase {
    if (Test-DatabasePort) { return }
    if (!$env:MYSQL_HOME) { throw 'Set MYSQL_HOME to start local MySQL.' }
    $mysql = Join-Path $env:MYSQL_HOME 'bin/mysqld.exe'
    if (!(Test-Path -LiteralPath $mysql -PathType Leaf)) { throw "MySQL server executable was not found: $mysql" }
    $mysql = (Get-Item -LiteralPath $mysql).FullName
    $configuration = Get-MySqlConfiguration $mysql
    if ($configuration.ServiceName) {
        Start-WindowsMySqlService $configuration
        return
    }
    $myIni = $configuration.Path
    Write-Host "Starting local MySQL with $myIni"
    $log = Join-Path $root 'logs/mysql-local'
    $process = Start-Process -FilePath $mysql -PassThru -WindowStyle Hidden `
        -ArgumentList ('"--defaults-file=' + $myIni + '"'), '--standalone', '--console', '--bind-address=127.0.0.1', "--port=$env:DB_PORT" `
        -RedirectStandardOutput "$log.out" -RedirectStandardError "$log.err"
    @{
        pid = $process.Id
        startTicks = [string] $process.StartTime.ToUniversalTime().Ticks
    } | ConvertTo-Json -Compress | Set-Content -LiteralPath $mysqlRecord
    for ($attempt = 0; $attempt -lt 40; $attempt++) {
        if ($process.HasExited) {
            Remove-Item -LiteralPath $mysqlRecord -ErrorAction SilentlyContinue
            throw "MySQL exited with code $($process.ExitCode). Configuration: $myIni. Logs: $log.err and $log.out."
        }
        if (Test-DatabasePort) { Write-Host 'Started local MySQL.'; return }
        Start-Sleep -Milliseconds 500
    }
    throw "MySQL did not listen on port $env:DB_PORT within 20 seconds. Logs: $log.err and $log.out."
}

function Stop-LocalDatabase {
    $run = Get-ServiceRun 'local-mysql'
    if (!$run) { return }
    # The Windows MySQL launcher can create a child mysqld that owns the listener.
    $ownedPids = @($run.Process.Id)
    $ownedPids += @(Get-CimInstance Win32_Process -Filter "Name='mysqld.exe' AND ParentProcessId=$($run.Process.Id)" |
        Where-Object CreationDate -ge $run.Process.StartTime | ForEach-Object ProcessId)
    $listener = Get-NetTCPConnection -LocalPort ([int] $env:DB_PORT) -State Listen -ErrorAction SilentlyContinue |
        Where-Object OwningProcess -in $ownedPids
    if (!$listener) { throw 'The managed MySQL process is not listening on the configured port.' }
    if (!$env:MYSQL_HOME) { throw 'Set MYSQL_HOME to shut down managed MySQL.' }
    $mysqlAdmin = Join-Path $env:MYSQL_HOME 'bin/mysqladmin.exe'
    $previous = $env:MYSQL_PWD
    try {
        $env:MYSQL_PWD = $env:MYSQL_PASSWORD
        & $mysqlAdmin "--host=$env:DB_HOST" "--port=$env:DB_PORT" "--user=$env:MYSQL_USERNAME" --connect-timeout=5 shutdown
        if ($LASTEXITCODE -ne 0 -or !$run.Process.WaitForExit(15000)) { throw 'MySQL did not shut down cleanly.' }
    } finally {
        $env:MYSQL_PWD = $previous
    }
    Remove-Item -LiteralPath $mysqlRecord
    Write-Host 'Stopped local MySQL.'
}

function Set-ApplicationEnvironment {
    Import-Module (Join-Path $PSHOME 'Modules/Microsoft.PowerShell.Security/Microsoft.PowerShell.Security.psd1')
    $java = @((Get-LocalSetting JAVA21_HOME), (Get-LocalSetting JDK21_HOME), (Get-LocalSetting JAVA_HOME), 'C:/Program Files/Java/jdk-21.0.12.1') |
        Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ 'bin/java.exe')) } | Select-Object -First 1
    if (!$java) { throw 'JDK 21 was not found. Set JAVA21_HOME.' }
    $env:JAVA_HOME = $java
    $env:PATH = (Join-Path $java 'bin') + ';' + $env:PATH
    $env:STORAGE_ROOT = (New-Item -Path (Join-Path $root 'storage') -ItemType Directory -Force).FullName
    $secretDir = (New-Item -Path (Join-Path $root 'secrets') -ItemType Directory -Force).FullName
    foreach ($name in 'JWT_SECRET', 'AI_SERVICE_SHARED_SECRET', 'REVIEW_CREDENTIAL_SECRET') {
        $secretPath = Join-Path $secretDir "$name.dpapi"
        if (!(Test-Path -LiteralPath $secretPath)) {
            $bytes = New-Object byte[] 48
            $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
            try { $generator.GetBytes($bytes) }
            finally { $generator.Dispose() }
            $secret = [Convert]::ToBase64String($bytes)
            $secret | ConvertTo-SecureString -AsPlainText -Force | ConvertFrom-SecureString |
                Set-Content -LiteralPath $secretPath
        }
        $secure = Get-Content -LiteralPath $secretPath | ConvertTo-SecureString
        [Environment]::SetEnvironmentVariable($name, [Net.NetworkCredential]::new('', $secure).Password)
    }
}


function Stop-Backend {
    try { Stop-ServiceRun 'backend' }
    finally { Stop-ServiceRun 'ai-service' }
}

$mysqlRecord = Join-Path $script:RuntimeDirectory 'local-mysql.json'
Invoke-ServiceLock 'local-runtime' {
    if ($Component -eq 'Frontend') {
        if ($Mode -eq 'stop') { Stop-ServiceRun 'frontend' }
        else { Start-Frontend -Dev:$Dev -Port $Port -ApiTarget $ApiTarget }
        return
    }
    if ($Component -eq 'Backend') {
        if ($Mode -eq 'stop') { Stop-Backend }
        else {
            $backendPort = if ($Port) { $Port } else { 8080 }
            Start-Backend -WithAi:$WithAi -Build:$Build -Port $backendPort -AiPort $AiPort
        }
        return
    }

    $names = 'frontend', 'backend', 'ai-service', 'local-mysql'
    $active = @($names | Where-Object { Get-ServiceRun $_ })
    $operation = $Mode
    if ($operation -eq 'toggle') {
        $operation = if ($active.Count) { 'stop' } else { 'start' }
    }
    if ($operation -eq 'stop') {
        try { Stop-ServiceRun 'frontend' }
        finally {
            try { Stop-Backend }
            finally {
                if (Get-ServiceRun 'local-mysql') {
                    Set-DatabaseEnvironment
                    Stop-LocalDatabase
                }
            }
        }
        return
    }

    Set-DatabaseEnvironment
    Set-ApplicationEnvironment
    try {
        Start-LocalDatabase
        Start-Backend -WithAi -Build:$Build -Port 8080 -AiPort 8000
        $useDevFrontend = Test-Path -LiteralPath (Join-Path $frontendDir 'index.html')
        $frontendPort = if ($useDevFrontend) { 5173 } else { 4173 }
        Start-Frontend -Dev:$useDevFrontend -Port $frontendPort -ApiTarget 'http://127.0.0.1:8080'
        Write-Host "AgentReview is ready at http://127.0.0.1:$frontendPort/"
    } catch {
        foreach ($name in $names) {
            if ($name -in $active -or !(Get-ServiceRun $name)) { continue }
            try {
                if ($name -eq 'local-mysql') { Stop-LocalDatabase }
                else { Stop-ServiceRun $name }
            } catch { Write-Warning "Could not roll back ${name}: $($_.Exception.Message)" }
        }
        throw
    }
}
