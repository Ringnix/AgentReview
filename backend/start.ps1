#requires -Version 7.4
param(
    [switch] $WithAi,
    [switch] $Build,
    [ValidateRange(1, 65535)] [int] $Port = 8080,
    [ValidateRange(1, 65535)] [int] $AiPort = 8000
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '../scripts/service-process.ps1')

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
    foreach ($name in 'DB_HOST', 'DB_PORT', 'DB_NAME', 'MYSQL_USERNAME', 'MYSQL_PASSWORD',
        'JWT_SECRET', 'AI_SERVICE_SHARED_SECRET', 'STORAGE_ROOT', 'GLM_API_KEY', 'GLM_BASE_URL', 'GLM_MODEL') {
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
    if ($WithAi -and [string]::IsNullOrWhiteSpace($config['GLM_API_KEY'])) {
        throw 'Set GLM_API_KEY in the environment before using -WithAi.'
    }
    if ($WithAi -and $Port -eq $AiPort) {
        throw 'The Java and AI services need different ports.'
    }

    $java = (Get-Command java.exe -ErrorAction Stop).Source
    $jar = Join-Path $PSScriptRoot 'agent-review-backend.jar'
    if ($Build -or !(Test-Path -LiteralPath $jar)) {
        $jar = Join-Path $PSScriptRoot 'target/agent-review-backend-0.1.0-SNAPSHOT.jar'
        if ($Build -or !(Test-Path -LiteralPath $jar)) {
            $pom = Join-Path $PSScriptRoot 'pom.xml'
            if (!(Test-Path -LiteralPath $pom)) { throw 'The source build requires backend/pom.xml.' }
            & mvn.cmd -f $pom -DskipTests package
            if ($LASTEXITCODE -ne 0) { throw 'Maven could not build the backend.' }
        }
    }

    $aiStarted = $false
    try {
        if ($WithAi) {
            $aiDir = (Resolve-Path (Join-Path $PSScriptRoot '../ai-service')).Path
            $python = Join-Path $aiDir '.venv/Scripts/python.exe'
            if (!(Test-Path -LiteralPath $python)) {
                throw 'Create the ai-service/.venv and install requirements.txt before using -WithAi.'
            }
            $aiConfig = @{}
            foreach ($name in 'AI_SERVICE_SHARED_SECRET', 'STORAGE_ROOT', 'GLM_API_KEY', 'GLM_BASE_URL', 'GLM_MODEL') {
                if ($config.ContainsKey($name)) { $aiConfig[$name] = $config[$name] }
            }
            $aiStarted = Start-ServiceRun -Name 'ai-service' -FilePath $python -Directory $aiDir `
                -Arguments @('-m', 'uvicorn', 'app.main:app', '--host', '127.0.0.1', '--port', "$AiPort") `
                -HealthUrl "http://127.0.0.1:$AiPort/internal/health" -Variant 'AI' -Environment $aiConfig
            $config['AI_SERVICE_BASE_URL'] = "http://127.0.0.1:$AiPort"
        } else {
            $config['GLM_API_KEY'] = $null
        }

        Start-ServiceRun -Name 'backend' -FilePath $java -Directory $PSScriptRoot `
            -Arguments @('-jar', ('"' + $jar + '"'), '--server.address=127.0.0.1', "--server.port=$Port") `
            -HealthUrl $healthUrl -Variant $variant -Environment $config -TimeoutSeconds 85 | Out-Null
    } catch {
        if ($aiStarted) { Stop-ServiceRun 'ai-service' }
        throw
    }
}
