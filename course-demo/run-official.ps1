param(
    [ValidateRange(1, 10)][int]$Count = 10,
    [string]$SourceCommit = '',
    [string]$Image = 'career-agent-eval:stage3',
    [switch]$Retest
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

function Invoke-CareerDocker {
    param([string[]]$DockerArguments)
    $careerSavedPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        & docker @DockerArguments
        $careerNativeStatus = $LASTEXITCODE
    }
    finally { $ErrorActionPreference = $careerSavedPreference }
    if ($careerNativeStatus -ne 0) { throw 'Docker command failed. Preserve results and inspect the error before retrying.' }
}
function Write-CareerJson {
    param([string]$FilePath, [object]$Value)
    [IO.File]::WriteAllText($FilePath, ($Value | ConvertTo-Json -Depth 50), [Text.UTF8Encoding]::new($false))
}
function Get-CareerCompleted {
    param([string]$Directory)
    $careerIds = @()
    foreach ($careerCaseFile in @(Get-ChildItem -LiteralPath $Directory -Filter '*-case.json' -File)) {
        $careerRunId = $careerCaseFile.Name.Substring(0, $careerCaseFile.Name.Length - 10)
        $careerReportFile = Join-Path $Directory ($careerRunId + '.json')
        $careerReceiptFile = Join-Path $Directory ($careerRunId + '-execution.json')
        if (!(Test-Path $careerReportFile) -or !(Test-Path $careerReceiptFile)) {
            throw 'An incomplete or unreviewed saved run exists. Preserve it and review the failure before buying another Case.'
        }
        $careerReport = Get-Content -LiteralPath $careerReportFile -Raw | ConvertFrom-Json
        $careerReceipt = Get-Content -LiteralPath $careerReceiptFile -Raw | ConvertFrom-Json
        if ($careerReport.run_id -ne $careerRunId -or $careerReceipt.run_state -ne 'report_ready') {
            throw 'A saved Case/report/receipt pair is inconsistent.'
        }
        $careerIds += $careerRunId
    }
    return $careerIds
}

$careerRoot = $PSScriptRoot
$careerRepository = Split-Path -Parent $careerRoot
$careerBindings = @('KUMA_API_KEY','LLM_PROVIDER','GROQ_API_KEY','GROQ_MODEL','OPENAI_API_KEY','OPENAI_MODEL','KUMA_MAX_STEPS','PREFLIGHT_INPUTS')
$careerPrevious = @{}
foreach ($careerName in $careerBindings) { $careerPrevious[$careerName] = [Environment]::GetEnvironmentVariable($careerName, 'Process') }
Push-Location $careerRoot
try {
    Invoke-CareerDocker -DockerArguments @('info','--format','{{.ServerVersion}}')
    $careerJar = Join-Path $careerRepository 'target/career-agent.jar'
    if (!(Test-Path $careerJar)) { throw 'Run mvn package from the repository root first.' }
    if (!$SourceCommit -and (Test-Path (Join-Path $careerRepository '.git'))) {
        $SourceCommit = (& git -C $careerRepository rev-parse HEAD).Trim()
    }
    if (!$SourceCommit) { $SourceCommit = Read-Host 'Full GitHub commit SHA for this source download' }
    if ($SourceCommit -notmatch '^[0-9a-fA-F]{40}$') { throw 'Use the full 40-character source commit SHA.' }
    $careerEnvironment = Join-Path $careerRepository '.env'
    if (Test-Path $careerEnvironment) {
        foreach ($careerLine in Get-Content -LiteralPath $careerEnvironment) {
            if ($careerLine -match '^\s*(LLM_PROVIDER|GROQ_API_KEY|GROQ_MODEL|OPENAI_API_KEY|OPENAI_MODEL)\s*=\s*(.*)\s*$') {
                $careerName = $Matches[1]
                if (![Environment]::GetEnvironmentVariable($careerName, 'Process')) {
                    $careerValue = $Matches[2].Trim().Trim('"').Trim("'")
                    [Environment]::SetEnvironmentVariable($careerName, $careerValue, 'Process')
                }
            }
        }
    }
    if (!$env:LLM_PROVIDER) { $env:LLM_PROVIDER = 'groq' }
    if ($env:LLM_PROVIDER -eq 'groq') { $careerProviderKey = 'GROQ_API_KEY' }
    elseif ($env:LLM_PROVIDER -eq 'openai') { $careerProviderKey = 'OPENAI_API_KEY' }
    else { throw 'LLM_PROVIDER must be groq or openai.' }
    foreach ($careerName in @('KUMA_API_KEY', $careerProviderKey)) {
        $careerExisting = [Environment]::GetEnvironmentVariable($careerName, 'Process')
        if (!$careerExisting -or $careerExisting -eq 'YOUR_LOCAL_API_KEY_HERE') {
            $careerSecure = Read-Host $careerName -AsSecureString
            [Environment]::SetEnvironmentVariable($careerName, [Net.NetworkCredential]::new('', $careerSecure).Password, 'Process')
        }
    }
    $careerResults = Join-Path $careerRoot 'results'
    $careerConfig = Join-Path $careerResults 'config'
    $careerPreflight = Join-Path $careerResults 'preflight-live'
    if ($Retest) { $careerOfficial = Join-Path $careerResults ('retests/' + [Guid]::NewGuid().ToString('N')) }
    else { $careerOfficial = Join-Path $careerResults 'official' }
    foreach ($careerDirectory in @($careerResults,$careerConfig,$careerPreflight,$careerOfficial)) {
        New-Item -ItemType Directory -Path $careerDirectory -Force | Out-Null
    }
    $careerTarget = $Count
    if ($Retest -and !$PSBoundParameters.ContainsKey('Count')) { $careerTarget = 1 }
    $careerDone = @(Get-CareerCompleted $careerOfficial)
    if ($careerDone.Count -ge $careerTarget) { throw 'The requested number of Cases is already complete. Keep the original runs; use -Retest for separate retests.' }
    Copy-Item -LiteralPath $careerJar -Destination (Join-Path $careerRoot 'my-agent.jar') -Force
    Invoke-CareerDocker -DockerArguments @('build','-t',$Image,'.')
    Invoke-CareerDocker -DockerArguments @('run','--rm','-e','KUMA_API_KEY','--mount',"type=bind,source=$careerRoot,target=/config",$Image,
        'python','configure_strategy.py','--profile','/config/requirement.md','--output-dir','/config/results/config')
    $careerSelection = Get-Content -LiteralPath (Join-Path $careerConfig 'strategy-selection.json') -Raw | ConvertFrom-Json
    $env:KUMA_MAX_STEPS = [string]$careerSelection.max_steps
    Invoke-CareerDocker -DockerArguments @('build','-t',$Image,'.')
    $careerProviderOptions = @('-e','LLM_PROVIDER','-e','GROQ_API_KEY','-e','GROQ_MODEL','-e','OPENAI_API_KEY','-e','OPENAI_MODEL')
    $env:PREFLIGHT_INPUTS = '["Create my candidate profile: name Demo Candidate; education BSc Computer Science; experience Java coursework; approved skills Java and Git; interest software development; preferred location Toronto.","Use the profile tool to show the approved skills I just saved."]'
    Invoke-CareerDocker -DockerArguments (@('run','--rm','-e','PREFLIGHT_INPUTS') + $careerProviderOptions +
        @('--mount',"type=bind,source=$careerPreflight,target=/results",$Image,'python','preflight.py'))
    Invoke-CareerDocker -DockerArguments @('run','--rm','--mount',"type=bind,source=$careerPreflight,target=/results",$Image,'python','validate_preflight.py','/results')
    if ($env:LLM_PROVIDER -eq 'groq') { $careerModel = $env:GROQ_MODEL; if (!$careerModel) { $careerModel = 'openai/gpt-oss-20b' } }
    else { $careerModel = $env:OPENAI_MODEL; if (!$careerModel) { $careerModel = 'gpt-4.1-mini' } }
    $careerManifest = [ordered]@{
        source_commit=$SourceCommit; agent_jar_sha256=(Get-FileHash $careerJar -Algorithm SHA256).Hash.ToLowerInvariant();
        profile_sha256=(Get-FileHash (Join-Path $careerRoot 'requirement.md') -Algorithm SHA256).Hash.ToLowerInvariant();
        provider=$env:LLM_PROVIDER; model=$careerModel; kuma_sdk='0.3.10'; difficulty='D1';
        strategy_group=$careerSelection; retest=[bool]$Retest
    }
    Write-CareerJson (Join-Path $careerOfficial 'run-manifest.json') $careerManifest
    Copy-Item (Join-Path $careerRoot 'requirement.md') (Join-Path $careerOfficial 'agent-profile.md') -Force
    Copy-Item (Join-Path $careerConfig 'catalog.json') (Join-Path $careerOfficial 'catalog.json') -Force
    Write-Host 'Official generation and judging consume KUMA credits. All completed Judge outcomes are retained.'
    while ($careerDone.Count -lt $careerTarget) {
        $careerBefore = @(Get-ChildItem -LiteralPath $careerOfficial -Filter '*-case.json' -File | ForEach-Object { $_.Name })
        $careerLog = Join-Path $careerOfficial ('invocation-' + [Guid]::NewGuid().ToString('N') + '.log')
        $careerDockerArguments = @('run','--rm','-e','KUMA_API_KEY','-e','KUMA_MAX_STEPS') + $careerProviderOptions +
            @('--mount',"type=bind,source=$careerOfficial,target=/results",$Image)
        $careerSavedPreference = $ErrorActionPreference
        try {
            $ErrorActionPreference = 'Continue'
            & docker @careerDockerArguments 2>&1 | Tee-Object -FilePath $careerLog
            $careerNativeStatus = $LASTEXITCODE
        }
        finally { $ErrorActionPreference = $careerSavedPreference }
        if ($careerNativeStatus -ne 0) { throw 'Official invocation failed. Existing files and log were preserved. Do not blindly generate a replacement Case.' }
        $careerNew = @(Get-ChildItem -LiteralPath $careerOfficial -Filter '*-case.json' -File | Where-Object { $_.Name -notin $careerBefore })
        if ($careerNew.Count -ne 1 -or (Get-Content $careerLog -Raw) -notmatch '(?m)^Run state:\s+report_ready\s*$') {
            throw 'No single completed report_ready Case was confirmed. Preserve the evidence and inspect it.'
        }
        $careerRunId = $careerNew[0].Name.Substring(0, $careerNew[0].Name.Length - 10)
        $careerReport = Get-Content -LiteralPath (Join-Path $careerOfficial ($careerRunId + '.json')) -Raw | ConvertFrom-Json
        if ($careerReport.run_id -ne $careerRunId -or $careerReport.status -notin @('pass','issue','insufficient_evidence')) { throw 'Unexpected Judge report format.' }
        Write-CareerJson (Join-Path $careerOfficial ($careerRunId + '-execution.json')) ([ordered]@{
            run_id=$careerRunId; run_state='report_ready'; judge_status=$careerReport.status; source_commit=$SourceCommit;
            agent_configuration=$careerManifest; invocation_log=(Split-Path $careerLog -Leaf)
        })
        $careerDone = @(Get-CareerCompleted $careerOfficial)
        Write-Host ('Completed distinct Cases: ' + $careerDone.Count + '/' + $careerTarget)
        $careerSubmissions = Join-Path $careerOfficial ('.kuma/runs/' + $careerRunId + '/submissions')
        if (Test-Path $careerSubmissions) {
            $careerAvailabilityErrors = @(Get-ChildItem $careerSubmissions -Filter 'step-*.json' -File | ForEach-Object {
                $careerStep = Get-Content $_.FullName -Raw | ConvertFrom-Json
                if ([string]$careerStep.output -match 'HTTP 429|quota/rate limit reached|API key rejected|Could not reach the LLM provider') { $_.Name }
            })
            if ($careerAvailabilityErrors.Count -gt 0) {
                throw 'The completed Case is preserved, but its output reports a provider availability problem. Resolve it before generating more Cases; completed runs will still count on resume.'
            }
        }
    }
    Write-Host ('Raw results retained in ' + $careerOfficial + '. Individual review and redacted publication copies are still required.')
    $careerReviewName = 'shareable-review'
    if ($Retest) { $careerReviewName = 'retest-review-' + [Guid]::NewGuid().ToString('N') }
    $careerExportOptions = @('run','--rm','-e','KUMA_API_KEY') + $careerProviderOptions +
        @('--mount',"type=bind,source=$careerOfficial,target=/results",'--mount',"type=bind,source=$careerResults,target=/review",$Image)
    Invoke-CareerDocker -DockerArguments ($careerExportOptions + @('python','export_evidence.py','/results',('/review/' + $careerReviewName),'--count',[string]$careerTarget))
    $careerZipCode = "import shutil; shutil.make_archive('/review/$careerReviewName', 'zip', '/review/$careerReviewName')"
    Invoke-CareerDocker -DockerArguments (@('run','--rm','--mount',"type=bind,source=$careerResults,target=/review",$Image,'python','-c',$careerZipCode))
    Write-Host ('Review archive: ' + (Join-Path $careerResults ($careerReviewName + '.zip')))
}
finally {
    foreach ($careerName in $careerBindings) { [Environment]::SetEnvironmentVariable($careerName, $careerPrevious[$careerName], 'Process') }
    Pop-Location
}
