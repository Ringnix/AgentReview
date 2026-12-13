param(
    [string] $BaseUrl = 'http://127.0.0.1:4173',
    [string] $OpenApiUrl = 'http://127.0.0.1:8080/api-docs',
    [switch] $IncludeAi
)

$ErrorActionPreference = 'Stop'
$frontend = Invoke-WebRequest -Uri $BaseUrl -TimeoutSec 10
$detail = Invoke-WebRequest -Uri "$BaseUrl/projects/1" -TimeoutSec 10
if ($frontend.Content -notmatch 'AgentReview' -or $frontend.Content -ne $detail.Content) {
    throw '前端入口或详情页回退验证失败。'
}
$assetPaths = [regex]::Matches($frontend.Content, '(?:src|href)="(/assets/[^"]+)"')
if ($assetPaths.Count -eq 0) {
    throw '前端入口没有引用构建后的资源。'
}
foreach ($asset in $assetPaths) {
    Invoke-WebRequest -Uri "$BaseUrl$($asset.Groups[1].Value)" -TimeoutSec 10 | Out-Null
}
$openApi = Invoke-RestMethod -Uri $OpenApiUrl -TimeoutSec 10
if (!$openApi.paths.'/api/review-tasks/{taskId}/retry') {
    throw 'OpenAPI 缺少任务重试接口。'
}

$headers = @{}
function Invoke-ReviewApi($method, $path, $payload = $null) {
    $request = @{
        Method = $method
        Uri = "$BaseUrl/api$path"
        Headers = $headers
        TimeoutSec = 20
    }
    if ($null -ne $payload) {
        $request.ContentType = 'application/json; charset=utf-8'
        $request.Body = ConvertTo-Json -InputObject $payload -Compress
    }
    $response = Invoke-RestMethod @request
    if ($response.code -ne 0) {
        throw "接口 ${path} 返回 $($response.code)：$($response.message)"
    }
    $response.data
}

$account = @{
    username = 'pack' + [guid]::NewGuid().ToString('N').Substring(0, 12)
    password = [guid]::NewGuid().ToString('N').Substring(0, 20) + 'A!'
}
Invoke-ReviewApi POST '/auth/register' $account | Out-Null
$session = Invoke-ReviewApi POST '/auth/login' $account
$headers.Authorization = "Bearer $($session.token)"
$project = Invoke-ReviewApi POST '/projects' @{ name = '运行包验收' }
$submission = Invoke-ReviewApi POST '/submissions/snippet' @{
    projectId = $project.id
    fileName = 'Sample.java'
    code = 'public class Sample { public void parse() { try { Integer.parseInt("x"); } catch (NumberFormatException e) {} } }'
}

$modes = @('RULE')
if ($IncludeAi) { $modes += 'AI' }
foreach ($mode in $modes) {
    $task = Invoke-ReviewApi POST '/review-tasks' @{
        projectId = $project.id
        submissionId = $submission.submissionId
        reviewMode = $mode
    }
    $deadline = [DateTime]::UtcNow.AddSeconds(90)
    do {
        $progress = Invoke-ReviewApi GET "/review-tasks/$($task.taskId)"
        if ($progress.status -in @('COMPLETED', 'FAILED', 'CANCELLED')) { break }
        Start-Sleep -Milliseconds 600
    } while ([DateTime]::UtcNow -lt $deadline)
    $states = @($progress.agents | ForEach-Object { $_.status })
    if ($progress.status -ne 'COMPLETED' -or $states.Count -ne 4 -or
        @($states | Where-Object { $_ -ne 'SUCCESS' }).Count -ne 0) {
        throw "$mode 任务 $($task.taskId) 状态 $($progress.status)，四维状态 $($states -join ',')"
    }
    $report = Invoke-ReviewApi GET "/reports/$($task.taskId)"
    $export = Invoke-WebRequest -Uri "$BaseUrl/api/reports/$($task.taskId)/export?format=md" -Headers $headers -TimeoutSec 20
    if ($export.Headers['Content-Type'] -notmatch 'text/markdown' -or $export.RawContentLength -le 0) {
        throw "$mode Markdown 导出验证失败。"
    }
    Write-Output "$mode 任务 $($task.taskId) 已完成，4 个 Agent 成功，$($report.statistics.total) 条问题，Markdown 导出成功。"
}
Write-Output '前端静态资源、详情页回退与 OpenAPI 验证成功。'
