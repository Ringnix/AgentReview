#requires -Version 7.4
param(
    [switch] $Dev,
    [ValidateRange(1, 65535)] [int] $Port,
    [uri] $ApiTarget = $(if ($env:AGENTREVIEW_API_TARGET) { $env:AGENTREVIEW_API_TARGET } else { 'http://127.0.0.1:8080' })
)

$arguments = @('-Component', 'Frontend', '-Mode', 'start')
foreach ($option in $PSBoundParameters.GetEnumerator()) {
    if ($option.Value -is [switch]) {
        if ($option.Value) { $arguments += "-$($option.Key)" }
    } else {
        $arguments += "-$($option.Key)", [string] $option.Value
    }
}
$pauseSetting = $env:AGENTREVIEW_NO_PAUSE
try {
    $env:AGENTREVIEW_NO_PAUSE = '1'
    & (Join-Path $PSScriptRoot '../AgentReview.bat') @arguments
    if ($LASTEXITCODE -ne 0) { throw "AgentReview exited with code $LASTEXITCODE." }
} finally {
    $env:AGENTREVIEW_NO_PAUSE = $pauseSetting
}
