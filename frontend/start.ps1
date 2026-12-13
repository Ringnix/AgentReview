#requires -Version 7.4
param(
    [switch] $Dev,
    [ValidateRange(1, 65535)] [int] $Port,
    [uri] $ApiTarget = $(if ($env:AGENTREVIEW_API_TARGET) { $env:AGENTREVIEW_API_TARGET } else { 'http://127.0.0.1:8080' })
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '../scripts/service-process.ps1')

if (!$PSBoundParameters.ContainsKey('Port')) {
    $Port = if ($Dev) { 5173 } else { 4173 }
}
if (!$ApiTarget.IsAbsoluteUri -or $ApiTarget.Scheme -notin 'http', 'https' -or $ApiTarget.UserInfo) {
    throw 'ApiTarget must be an absolute HTTP(S) address without credentials.'
}

Invoke-ServiceLock 'frontend' {
    $vite = Join-Path $PSScriptRoot 'node_modules/vite/bin/vite.js'
    if ($Dev -and !(Test-Path -LiteralPath (Join-Path $PSScriptRoot 'index.html'))) {
        throw 'Use preview mode for the packaged frontend. Development mode requires the source.'
    }
    if (!(Test-Path -LiteralPath $vite)) {
        Write-Host 'Installing frontend dependencies for the first run...'
        Push-Location $PSScriptRoot
        try {
            & npm.cmd ci
            if ($LASTEXITCODE -ne 0) { throw 'npm could not install the frontend dependencies.' }
        } finally {
            Pop-Location
        }
    }
    if (!$Dev -and !(Test-Path -LiteralPath (Join-Path $PSScriptRoot 'dist/index.html'))) {
        Push-Location $PSScriptRoot
        try {
            & npm.cmd run build
            if ($LASTEXITCODE -ne 0) { throw 'Vite could not build the frontend.' }
        } finally {
            Pop-Location
        }
    }
    $command = if ($Dev) { 'dev' } else { 'preview' }
    $node = (Get-Command node.exe -ErrorAction Stop).Source
    Start-ServiceRun -Name 'frontend' -FilePath $node -Directory $PSScriptRoot `
        -Arguments @(('"' + $vite + '"'), $command, '--host', '127.0.0.1', '--port', "$Port", '--strictPort') `
        -HealthUrl "http://127.0.0.1:$Port/" -Variant "$command $($ApiTarget.AbsoluteUri)" `
        -Environment @{ AGENTREVIEW_API_TARGET = $ApiTarget.AbsoluteUri } | Out-Null
}
