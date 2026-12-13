# Isolated synthetic runner-contract tests. No Docker process or KUMA request is made.
$ErrorActionPreference = 'Stop'
$careerTestRoot = Join-Path ([IO.Path]::GetTempPath()) ('career-runner-test-' + [Guid]::NewGuid().ToString('N'))
$careerTestCourse = Join-Path $careerTestRoot 'course-demo'
$careerTestBindings = @('KUMA_API_KEY','GROQ_API_KEY','LLM_PROVIDER')
$careerOriginalBindings = @{}
foreach ($careerName in $careerTestBindings) { $careerOriginalBindings[$careerName] = [Environment]::GetEnvironmentVariable($careerName,'Process') }
$global:careerRunnerFixture = @{ OfficialCalls=0; Mode='preflight-failure'; Course=$careerTestCourse }
function global:docker {
    $careerArguments = @($args | ForEach-Object { [string]$_ })
    $global:LASTEXITCODE = 0
    if ($careerArguments -contains 'configure_strategy.py') {
        $careerConfig = Join-Path $global:careerRunnerFixture.Course 'results/config'
        New-Item -ItemType Directory -Path $careerConfig -Force | Out-Null
        [IO.File]::WriteAllText((Join-Path $careerConfig 'strategy-selection.json'), '{"max_steps":3,"id":"synthetic-unit-group","version":"1"}')
        [IO.File]::WriteAllText((Join-Path $careerConfig 'catalog.json'), '{"scope":"synthetic unit test only"}')
    }
    if ($careerArguments -contains 'preflight.py' -and $global:careerRunnerFixture.Mode -eq 'preflight-failure') {
        $global:LASTEXITCODE = 17
        Write-Error 'Synthetic provider failure for the runner test.' -ErrorAction Continue
    }
    if ($careerArguments -contains 'KUMA_MAX_STEPS' -and $careerArguments[-1] -eq 'unit-eval:image') {
        $global:careerRunnerFixture.OfficialCalls++
        $careerDirectory = Join-Path $global:careerRunnerFixture.Course 'results/official'
        $careerRunId = 'run_synthetic_runner'
        if ($global:careerRunnerFixture.OfficialCalls -gt 1) { $careerRunId += '_' + $global:careerRunnerFixture.OfficialCalls }
        [IO.File]::WriteAllText((Join-Path $careerDirectory ($careerRunId + '-case.json')), '{"origin":"synthetic unit fixture, not a KUMA Case"}')
        [IO.File]::WriteAllText((Join-Path $careerDirectory ($careerRunId + '.json')), ('{"run_id":"' + $careerRunId + '","status":"issue"}'))
        Write-Output 'Run state: report_ready'
        Write-Error 'Synthetic native warning; execution still succeeded.' -ErrorAction Continue
    }
}
try {
    New-Item -ItemType Directory -Path $careerTestCourse -Force | Out-Null
    New-Item -ItemType Directory -Path (Join-Path $careerTestRoot 'target') -Force | Out-Null
    [IO.File]::WriteAllText((Join-Path $careerTestRoot 'target/career-agent.jar'), 'synthetic file for control-flow testing only')
    [IO.File]::WriteAllText((Join-Path $careerTestCourse 'requirement.md'), 'synthetic profile fixture')
    Copy-Item (Join-Path $PSScriptRoot 'run-official.ps1') (Join-Path $careerTestCourse 'run-official.ps1')
    $env:KUMA_API_KEY='synthetic-test-kuma-key'
    $env:GROQ_API_KEY='synthetic-test-model-key'
    $env:LLM_PROVIDER='groq'
    $careerStopped = $false
    try { & (Join-Path $careerTestCourse 'run-official.ps1') -Count 1 -SourceCommit ('0'*40) -Image 'unit-eval:image' }
    catch { $careerStopped = $true }
    if (!$careerStopped -or $global:careerRunnerFixture.OfficialCalls -ne 0) { throw 'A failed preflight did not stop before official generation.' }
    if ($env:KUMA_API_KEY -ne 'synthetic-test-kuma-key') { throw 'The previous credential environment was not restored.' }
    Write-Host 'PASS: preflight failure stops before any official invocation and restores environment.'
    $global:careerRunnerFixture.Mode='completed-with-warning'
    & (Join-Path $careerTestCourse 'run-official.ps1') -Count 1 -SourceCommit ('0'*40) -Image 'unit-eval:image'
    $careerReceipt = Get-Content (Join-Path $careerTestCourse 'results/official/run_synthetic_runner-execution.json') -Raw | ConvertFrom-Json
    if ($global:careerRunnerFixture.OfficialCalls -ne 1 -or $careerReceipt.judge_status -ne 'issue' -or $careerReceipt.run_state -ne 'report_ready') {
        throw 'The runner did not preserve and count the completed issue result.'
    }
    Write-Host 'PASS: one completed issue is counted once despite a nonfatal native warning.'
    $careerOfficial = Join-Path $careerTestCourse 'results/official'
    $careerOriginalVerdict = [IO.File]::ReadAllBytes((Join-Path $careerOfficial 'run_synthetic_runner.json'))
    $careerFailedId = 'run_' + ('a' * 32)
    $careerSupportId = 'b' * 32
    New-Item -ItemType Directory -Path (Join-Path $careerOfficial '.kuma/requests') -Force | Out-Null
    [IO.File]::WriteAllText((Join-Path $careerOfficial ($careerFailedId + '-case.json')), '{"origin":"official","scope":"synthetic test only"}')
    [IO.File]::WriteAllText((Join-Path $careerOfficial '.kuma/requests/request-synthetic.json'),
        ('{"request_type":"judgment","status":"failed","run_id":"' + $careerFailedId + '","case_id":"case_synthetic","client_request_id":"kreq_synthetic","operation_id":"synthetic","error_code":"service_busy"}'))
    [IO.File]::WriteAllText((Join-Path $careerOfficial 'invocation-service-fixture.log'), ('SB003 Support ID: ' + $careerSupportId))
    Copy-Item (Join-Path $PSScriptRoot 'archive-service-failure.ps1') $careerTestCourse
    & (Join-Path $careerTestCourse 'archive-service-failure.ps1') -RunId $careerFailedId -SupportId $careerSupportId
    & (Join-Path $careerTestCourse 'run-official.ps1') -Count 2 -SourceCommit ('0'*40) -Image 'unit-eval:image'
    $careerActualVerdict = [IO.File]::ReadAllBytes((Join-Path $careerOfficial 'run_synthetic_runner.json'))
    if ($global:careerRunnerFixture.OfficialCalls -ne 2 -or
        [Convert]::ToBase64String($careerActualVerdict) -ne [Convert]::ToBase64String($careerOriginalVerdict) -or
        !(Test-Path (Join-Path $careerOfficial 'run_synthetic_runner_2-execution.json')) -or
        !(Test-Path (Join-Path $careerOfficial ('service-failures/' + $careerFailedId + '/failure.json')))) {
        throw 'Recovery repeated a completed Case, changed its verdict, or lost the failed attempt.'
    }
    Write-Host 'PASS: after service-failure archival, the runner keeps the completed verdict and generates only the remaining Case.'
}
finally {
    Remove-Item function:\docker -ErrorAction SilentlyContinue
    Remove-Variable -Name careerRunnerFixture -Scope Global -ErrorAction SilentlyContinue
    foreach ($careerName in $careerTestBindings) { [Environment]::SetEnvironmentVariable($careerName,$careerOriginalBindings[$careerName],'Process') }
    if (Test-Path $careerTestRoot) { Remove-Item -LiteralPath $careerTestRoot -Recurse -Force }
}
