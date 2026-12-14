#requires -Version 7.4
param([ValidateSet('toggle', 'start', 'stop')] [string] $Mode = 'toggle')

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
. (Join-Path $PSScriptRoot 'service-process.ps1')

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
    $db = [Uri]((Get-LocalSetting DB_URL) -replace '^jdbc:', '')
    if ($db.Host -notin '127.0.0.1', 'localhost') { throw 'DB_URL must point to local MySQL.' }
    $env:DB_HOST = '127.0.0.1'
    $env:DB_PORT = if ($db.Port -gt 0) { "$($db.Port)" } else { '3306' }
    $env:DB_NAME = 'agent_review'
    $env:MYSQL_HOME = Get-LocalSetting MYSQL_HOME
    $env:MYSQL_USERNAME = Get-LocalSetting MYSQL_USERNAME, DB_USERNAME
    $env:MYSQL_PASSWORD = Get-LocalSetting MYSQL_PASSWORD, DB_PASSWORD
    if (!$env:MYSQL_HOME -or !$env:MYSQL_USERNAME -or $null -eq $env:MYSQL_PASSWORD) {
        throw 'Set MYSQL_HOME and the local MySQL username and password in the environment.'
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

function Start-LocalDatabase {
    if (Test-DatabasePort) { return }
    $mysql = Join-Path $env:MYSQL_HOME 'bin/mysqld.exe'
    $myIni = Join-Path $env:MYSQL_HOME 'my.ini'
    $log = Join-Path $root 'logs/mysql-local'
    $process = Start-Process -FilePath $mysql -PassThru -WindowStyle Hidden `
        -ArgumentList ('"--defaults-file=' + $myIni + '"'), '--standalone', '--console', '--bind-address=127.0.0.1', "--port=$env:DB_PORT" `
        -RedirectStandardOutput "$log.out" -RedirectStandardError "$log.err"
    @{
        pid = $process.Id
        startTicks = [string] $process.StartTime.ToUniversalTime().Ticks
    } | ConvertTo-Json -Compress | Set-Content -LiteralPath $mysqlRecord
    for ($attempt = 0; $attempt -lt 40; $attempt++) {
        if ($process.HasExited) { break }
        if (Test-DatabasePort) { Write-Host 'Started local MySQL.'; return }
        Start-Sleep -Milliseconds 500
    }
    throw "MySQL did not start. See $log.err."
}

function Stop-LocalDatabase {
    $run = Get-ServiceRun 'local-mysql'
    if (!$run) { return }
    $listener = Get-NetTCPConnection -LocalPort ([int] $env:DB_PORT) -State Listen -OwningProcess $run.Process.Id -ErrorAction SilentlyContinue
    if (!$listener) { throw 'The managed MySQL process is not listening on the configured port.' }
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
    $java = @((Get-LocalSetting JAVA21_HOME), (Get-LocalSetting JDK21_HOME), 'C:/Program Files/Java/jdk-21.0.12.1') |
        Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ 'bin/java.exe')) } | Select-Object -First 1
    if (!$java) { throw 'JDK 21 was not found. Set JAVA21_HOME.' }
    $env:JAVA_HOME = $java
    $env:PATH = (Join-Path $java 'bin') + ';' + $env:PATH
    $env:STORAGE_ROOT = (New-Item -Path (Join-Path $root 'storage') -ItemType Directory -Force).FullName
    $secretDir = (New-Item -Path (Join-Path $root 'secrets') -ItemType Directory -Force).FullName
    foreach ($name in 'JWT_SECRET', 'AI_SERVICE_SHARED_SECRET', 'REVIEW_CREDENTIAL_SECRET') {
        $secretPath = Join-Path $secretDir "$name.dpapi"
        if (!(Test-Path -LiteralPath $secretPath)) {
            $secret = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(48))
            $secret | ConvertTo-SecureString -AsPlainText -Force | ConvertFrom-SecureString |
                Set-Content -LiteralPath $secretPath
        }
        $secure = Get-Content -LiteralPath $secretPath | ConvertTo-SecureString
        [Environment]::SetEnvironmentVariable($name, [Net.NetworkCredential]::new('', $secure).Password)
    }
}

$mysqlRecord = Join-Path $script:RuntimeDirectory 'local-mysql.json'
Invoke-ServiceLock 'local-runtime' {
    $operation = $Mode
    if ($operation -eq 'toggle') {
        $operation = if ((Get-ServiceRun 'frontend') -or (Get-ServiceRun 'backend') -or (Get-ServiceRun 'ai-service') -or (Get-ServiceRun 'local-mysql')) {
            'stop'
        } else {
            'start'
        }
    }

    Set-DatabaseEnvironment
    if ($operation -eq 'stop') {
        & (Join-Path $root 'frontend/stop.ps1')
        & (Join-Path $root 'backend/stop.ps1')
        Stop-LocalDatabase
        return
    }

    Set-ApplicationEnvironment
    Start-LocalDatabase
    & (Join-Path $root 'backend/start.ps1') -WithAi
    & (Join-Path $root 'frontend/start.ps1') -Dev
    Write-Host 'AgentReview is ready at http://127.0.0.1:5173/'
}
