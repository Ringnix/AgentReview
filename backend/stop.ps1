#requires -Version 7.4
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot '../scripts/service-process.ps1')

Invoke-ServiceLock 'backend' {
    try {
        Stop-ServiceRun 'backend'
    } finally {
        Stop-ServiceRun 'ai-service'
    }
}
