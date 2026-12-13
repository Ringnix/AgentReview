$script:RuntimeDirectory = Join-Path (Split-Path $PSScriptRoot -Parent) 'logs/services'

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

    try {
        $Process.Kill($true)
    } catch [InvalidOperationException] {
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
            $response = Invoke-WebRequest -Uri $Url -TimeoutSec 2 -NoProxy -ErrorAction Stop
            if ($response.StatusCode -eq 200 -and !$Process.HasExited) { return }
        } catch {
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
    $process = Start-Process -FilePath $FilePath -ArgumentList $Arguments -WorkingDirectory $Directory `
        -Environment $Environment -WindowStyle Hidden -PassThru -RedirectStandardOutput $stdout `
        -RedirectStandardError $stderr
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
