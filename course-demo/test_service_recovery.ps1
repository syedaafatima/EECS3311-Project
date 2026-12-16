# Synthetic local recovery fixtures. No Docker, model or KUMA service is called.
$ErrorActionPreference = 'Stop'
$careerTestRoot = Join-Path ([IO.Path]::GetTempPath()) ('career-recovery-test-' + [Guid]::NewGuid().ToString('N'))
$careerRunId = 'run_' + ('a' * 32)
$careerSupportId = 'b' * 32
function New-CareerRecoveryFixture([string]$Name) {
    $careerCourse = Join-Path $careerTestRoot ($Name + '/course-demo')
    $careerOfficial = Join-Path $careerCourse 'results/official'
    New-Item -ItemType Directory -Path (Join-Path $careerOfficial '.kuma/requests') -Force | Out-Null
    New-Item -ItemType Directory -Path (Join-Path $careerOfficial ('.kuma/runs/' + $careerRunId + '/submissions')) -Force | Out-Null
    Copy-Item (Join-Path $PSScriptRoot 'archive-service-failure.ps1') $careerCourse
    [IO.File]::WriteAllText((Join-Path $careerOfficial ($careerRunId + '-case.json')), '{"origin":"official","scope":"synthetic test only"}')
    [IO.File]::WriteAllText((Join-Path $careerOfficial 'invocation-unit.log'), ('ServiceBusyError SB003 Support ID: ' + $careerSupportId), [Text.Encoding]::Unicode)
    [IO.File]::WriteAllText((Join-Path $careerOfficial ('.kuma/runs/' + $careerRunId + '/submissions/step-0001.json')), '{"output":"synthetic test evidence"}')
    [IO.File]::WriteAllText((Join-Path $careerOfficial 'run_completed.json'), '{"status":"issue","scope":"synthetic completed verdict"}')
    $careerRecord = @{request_type='judgment';status='failed';run_id=$careerRunId;case_id='case_synthetic';client_request_id='kreq_synthetic';operation_id='synthetic';error_code='service_busy'}
    [IO.File]::WriteAllText((Join-Path $careerOfficial '.kuma/requests/request-unit.json'), ($careerRecord | ConvertTo-Json))
    return @{Course=$careerCourse;Official=$careerOfficial;Record=$careerRecord}
}
try {
    $careerFixture = New-CareerRecoveryFixture 'success'
    $careerBefore = @{}
    foreach ($careerFile in Get-ChildItem -LiteralPath $careerFixture.Official -Recurse -Force -File) {
        $careerBefore[$careerFile.FullName] = (Get-FileHash $careerFile.FullName -Algorithm SHA256).Hash
    }
    & (Join-Path $careerFixture.Course 'archive-service-failure.ps1') -RunId $careerRunId -SupportId $careerSupportId
    $careerArchive = Join-Path $careerFixture.Official ('service-failures/' + $careerRunId)
    foreach ($careerSource in $careerBefore.Keys) {
        $careerActual = $careerSource
        if ($careerSource -eq (Join-Path $careerFixture.Official ($careerRunId + '-case.json'))) { $careerActual = Join-Path $careerArchive ($careerRunId + '-case.json') }
        if ((Get-FileHash $careerActual -Algorithm SHA256).Hash -ne $careerBefore[$careerSource]) { throw 'Original evidence changed during recovery.' }
    }
    $careerFailure = Get-Content (Join-Path $careerArchive 'failure.json') -Raw | ConvertFrom-Json
    if ($careerFailure.counted_as_completed -ne $false -or $careerFailure.judgment_status -ne 'failed') { throw 'Failure was counted or relabelled.' }
    Write-Host 'PASS: terminal service failure is archived byte-for-byte; verdicts, ledger and submissions are preserved.'
    foreach ($careerMode in @('completed','running','wrong-error','wrong-support','existing-archive')) {
        $careerFixture = New-CareerRecoveryFixture $careerMode
        switch ($careerMode) {
            'completed' { [IO.File]::WriteAllText((Join-Path $careerFixture.Official ($careerRunId + '.json')), '{"status":"issue"}') }
            'running' { $careerFixture.Record.status='running' }
            'wrong-error' { $careerFixture.Record.error_code='invalid_response' }
            'wrong-support' { [IO.File]::WriteAllText((Join-Path $careerFixture.Official 'invocation-unit.log'), 'SB003 different support ID') }
            'existing-archive' { New-Item -ItemType Directory -Path (Join-Path $careerFixture.Official ('service-failures/' + $careerRunId)) -Force | Out-Null }
        }
        [IO.File]::WriteAllText((Join-Path $careerFixture.Official '.kuma/requests/request-unit.json'), ($careerFixture.Record | ConvertTo-Json))
        $careerStopped = $false
        try { & (Join-Path $careerFixture.Course 'archive-service-failure.ps1') -RunId $careerRunId -SupportId $careerSupportId }
        catch { $careerStopped=$true }
        if (!$careerStopped -or !(Test-Path (Join-Path $careerFixture.Official ($careerRunId + '-case.json')))) { throw ('Unsafe recovery was not blocked: ' + $careerMode) }
        Write-Host ('PASS: recovery refuses ' + $careerMode + ' and leaves the original Case in place.')
    }
}
finally {
    if (Test-Path -LiteralPath $careerTestRoot) { Remove-Item -LiteralPath $careerTestRoot -Recurse -Force }
}
