# Preserve one terminal KUMA service failure before continuing the official runner.
# This local operation performs no network request and never changes Judge outcomes.
param(
    [Parameter(Mandatory=$true)][ValidatePattern('^run_[0-9a-f]{32}$')][string]$RunId,
    [Parameter(Mandatory=$true)][ValidatePattern('^[0-9a-f]{32}$')][string]$SupportId
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$careerOfficial = Join-Path $PSScriptRoot 'results/official'
$careerCase = Join-Path $careerOfficial ($RunId + '-case.json')
$careerArchive = Join-Path $careerOfficial ('service-failures/' + $RunId)
if (!(Test-Path -LiteralPath $careerCase -PathType Leaf)) { throw 'The original incomplete Case file was not found.' }
if ((Test-Path (Join-Path $careerOfficial ($RunId + '.json'))) -or
    (Test-Path (Join-Path $careerOfficial ($RunId + '-execution.json'))) -or
    (Test-Path (Join-Path $careerOfficial ('.kuma/reports/' + $RunId + '.json')))) {
    throw 'A saved report or completion receipt exists. Preserve completed outcomes; do not archive this run.'
}
if (Test-Path -LiteralPath $careerArchive) { throw 'The archive already exists. Inspect it before taking another recovery action.' }
$careerCaseData = Get-Content -LiteralPath $careerCase -Raw | ConvertFrom-Json
if ($careerCaseData.origin -ne 'official') { throw 'Only an original official Case may be archived.' }
$careerRequests = @(Get-ChildItem -LiteralPath (Join-Path $careerOfficial '.kuma/requests') -Filter '*.json' -File |
    ForEach-Object { Get-Content -LiteralPath $_.FullName -Raw | ConvertFrom-Json } |
    Where-Object { $_.request_type -eq 'judgment' -and $_.run_id -eq $RunId })
if ($careerRequests.Count -ne 1 -or $careerRequests[0].status -ne 'failed') {
    throw 'Exactly one terminal failed judgment must match this Run ID. Active or ambiguous requests require SDK recovery.'
}
$careerRequest = $careerRequests[0]
if ($careerRequest.error_code -ne 'service_busy') { throw 'This helper only handles a recorded service_busy failure.' }
$careerLogs = @(Get-ChildItem -LiteralPath $careerOfficial -Filter 'invocation-*.log' -File | Where-Object {
    $careerText = Get-Content -LiteralPath $_.FullName -Raw
    $careerText.Contains($SupportId) -and $careerText.Contains('SB003')
})
if ($careerLogs.Count -ne 1) { throw 'Exactly one original log containing SB003 and the supplied support ID is required.' }
$careerCopies = @{}
$careerCopies[$careerLogs[0].Name] = $careerLogs[0].FullName
foreach ($careerName in @('run-manifest.json','agent-profile.md','catalog.json')) {
    $careerSource = Join-Path $careerOfficial $careerName
    if (Test-Path -LiteralPath $careerSource -PathType Leaf) { $careerCopies[$careerName] = $careerSource }
}
$careerEvidence = Join-Path $careerOfficial ('.kuma/runs/' + $RunId)
if (Test-Path -LiteralPath $careerEvidence -PathType Container) {
    foreach ($careerFile in @(Get-ChildItem -LiteralPath $careerEvidence -Recurse -Force -File)) {
        $careerRelative = $careerFile.FullName.Substring($careerEvidence.Length).TrimStart([char[]]@('/','\'))
        $careerCopies[('run-evidence/' + $careerRelative)] = $careerFile.FullName
    }
}
New-Item -ItemType Directory -Path $careerArchive | Out-Null
$careerHashes = @()
foreach ($careerRelative in @($careerCopies.Keys | Sort-Object)) {
    $careerSource = $careerCopies[$careerRelative]
    $careerDestination = Join-Path $careerArchive $careerRelative
    New-Item -ItemType Directory -Path (Split-Path -Parent $careerDestination) -Force | Out-Null
    Copy-Item -LiteralPath $careerSource -Destination $careerDestination
    $careerHash = (Get-FileHash -LiteralPath $careerSource -Algorithm SHA256).Hash
    if ((Get-FileHash -LiteralPath $careerDestination -Algorithm SHA256).Hash -ne $careerHash) { throw 'Archive copy verification failed; the original Case remains in place.' }
    $careerHashes += [ordered]@{path=($careerRelative -replace '\\','/');sha256=$careerHash.ToLowerInvariant()}
}
$careerCaseHash = (Get-FileHash -LiteralPath $careerCase -Algorithm SHA256).Hash.ToLowerInvariant()
$careerHashes += [ordered]@{path=($RunId + '-case.json');sha256=$careerCaseHash}
$careerExporterHash = $null
$careerExporterPath = Join-Path $PSScriptRoot 'export_evidence.py'
if (Test-Path -LiteralPath $careerExporterPath -PathType Leaf) { $careerExporterHash = (Get-FileHash -LiteralPath $careerExporterPath -Algorithm SHA256).Hash.ToLowerInvariant() }
$careerSummary = [ordered]@{
    status='service_failure'; counted_as_completed=$false; run_id=$RunId;
    case_id=$careerRequest.case_id; client_request_id=$careerRequest.client_request_id;
    operation_id=$careerRequest.operation_id; judgment_status=$careerRequest.status;
    error_code=$careerRequest.error_code; support_code='SB003'; support_id=$SupportId;
    recovery_script_sha256=(Get-FileHash -LiteralPath $PSCommandPath -Algorithm SHA256).Hash.ToLowerInvariant();
    review_exporter_sha256=$careerExporterHash;
    recovery='Original incomplete Case moved after terminal failure validation; original SDK ledger, submissions and logs retained.';
    files=$careerHashes
}
[IO.File]::WriteAllText((Join-Path $careerArchive 'failure.json'), ($careerSummary | ConvertTo-Json -Depth 12), [Text.UTF8Encoding]::new($false))
# The Case is moved last. SDK ledgers, original submissions, logs and completed runs stay in place.
if ((Get-FileHash -LiteralPath $careerCase -Algorithm SHA256).Hash.ToLowerInvariant() -ne $careerCaseHash) { throw 'The Case changed during recovery. Inspect the archive before continuing.' }
[IO.File]::Move($careerCase, (Join-Path $careerArchive ($RunId + '-case.json')))
Write-Host ('Preserved terminal service failure in ' + $careerArchive)
Write-Host 'Recovery complete. The original runner can continue toward ten completed Cases. This attempt is not counted.'
