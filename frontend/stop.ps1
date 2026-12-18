#requires -Version 7.4

$arguments = @('-Component', 'Frontend', '-Mode', 'stop')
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
