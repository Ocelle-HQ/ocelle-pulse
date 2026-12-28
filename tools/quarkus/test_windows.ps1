# SPDX-License-Identifier: EUPL-1.2
# Offline controls for the trust boundary and sanitized job summary.
. "$PSScriptRoot/windows.ps1"
function Assert-Rejected([scriptblock]$Action) {
    try { & $Action } catch { return }
    throw 'Negative control was accepted'
}

$run = @{path='.github/workflows/release.yml'; event='workflow_dispatch'; head_branch='main'
    head_sha='abc'; conclusion='success'; run_attempt=1}
Confirm-LinuxRun $run abc
foreach ($key in $run.Keys) {
    $changed = $run.Clone()
    $changed[$key] = 'unexpected'
    Assert-Rejected { Confirm-LinuxRun $changed abc }
}
$previous = $env:GITHUB_STEP_SUMMARY
$env:GITHUB_STEP_SUMMARY = [IO.Path]::GetTempFileName()
try {
    $rows = @('standard-user','verified-archive','memory-start','memory-http','memory-rotation',
        'memory-producer','memory-stop','sqlite-start','sqlite-http','sqlite-rotation',
        'sqlite-producer','sqlite-stop','restart-start','restart-recovery','restart-stop') |
        ForEach-Object { "PASS $_" }
    Write-Matrix $rows
    Assert-Rejected { Write-Matrix @() }
    Assert-Rejected { Write-Matrix $rows[0..13] }
    Assert-Rejected { Write-Matrix ($rows + 'private-marker') }
    $rows[4] = 'FAIL private-marker'
    Assert-Rejected { Write-Matrix $rows }
    $text = Get-Content $env:GITHUB_STEP_SUMMARY -Raw
    if ($text.Contains('private-marker') -or !$text.Contains('| memory-rotation | FAIL |') -or
        !$text.Contains('| restart-stop | NOT RUN |')) { throw 'Unsafe or misleading summary' }
} finally {
    Remove-Item -LiteralPath $env:GITHUB_STEP_SUMMARY
    $env:GITHUB_STEP_SUMMARY = $previous
}
'Linux run and Windows result controls passed'
