# SPDX-License-Identifier: EUPL-1.2
[CmdletBinding()]
param([switch]$Preflight, [switch]$Child)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

function Confirm-LinuxRun($Run, $Revision) {
    if ($Run.path -cne '.github/workflows/release.yml' -or
        $Run.event -cne 'workflow_dispatch' -or $Run.head_branch -cne 'main' -or
        $Run.head_sha -cne $Revision -or $Run.conclusion -cne 'success' -or
        "$($Run.run_attempt)" -cnotmatch '^[1-9][0-9]*$') {
        throw 'Expected a successful main release rehearsal for this commit'
    }
}

function Invoke-StandardCheck {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $config = Get-Content "$PSScriptRoot/settings.json" -Raw | ConvertFrom-Json
    $drive = [IO.DriveInfo]::new([IO.Path]::GetPathRoot($PSScriptRoot))
    if ($identity.User.Value -ne $config.sid -or
        $identity.Groups.Value -contains 'S-1-5-32-544' -or
        [Runtime.InteropServices.RuntimeInformation]::OSArchitecture -ne 'X64' -or
        $drive.DriveType -ne 'Fixed' -or $drive.DriveFormat -ne 'NTFS') {
        'FAIL standard-user' | Set-Content "$PSScriptRoot/work/result.txt"
        exit 1
    }
    Set-Location "$PSScriptRoot/work"
    $env:JAVA_HOME = $config.java
    $env:TEMP = $env:TMP = (New-Item -ItemType Directory temp).FullName
    'PASS standard-user' | Set-Content result.txt
    & $config.python -B ../tools/quarkus/candidate.py ../candidate $config.digest $config.sha --extract app *> $null
    if ($LASTEXITCODE -ne 0) {
        'FAIL verified-archive' | Add-Content result.txt
        exit 1
    }
    'PASS verified-archive' | Add-Content result.txt
    New-Item -ItemType Directory 'private state' | Out-Null
    Set-Location 'private state'
    & $config.python -B ../../tools/quarkus/windows_host.py ../app 2>$null | Add-Content ../result.txt
    exit $LASTEXITCODE
}

function Write-Matrix([string[]]$Rows) {
    $checks = @('standard-user','verified-archive','memory-start','memory-http','memory-rotation',
        'memory-producer','memory-stop','sqlite-start','sqlite-http','sqlite-rotation',
        'sqlite-producer','sqlite-stop','restart-start','restart-recovery','restart-stop')
    $i = 0
    foreach ($check in $checks) {
        $state = 'NOT RUN'
        if ($i -lt $Rows.Count) {
            $state = if ($Rows[$i] -ceq "PASS $check") { 'PASS' } else { 'FAIL' }
        }
        "| $check | $state |" >> $env:GITHUB_STEP_SUMMARY
        $i++
    }
    if ($Rows.Count -ne $checks.Count -or ($Rows -join ',') -cne
        (($checks | ForEach-Object { "PASS $_" }) -join ',')) { throw 'Incomplete Windows evidence' }
}

if ($MyInvocation.InvocationName -eq '.') { return }
if ($Child) {
    try { Invoke-StandardCheck } catch { exit 1 }
}
if ($Preflight) {
    if ($env:LINUX_RUN -cnotmatch '\A[1-9][0-9]{0,18}\z' -or $env:ZIP_SHA -cnotmatch '\A[a-f0-9]{64}\z') {
        throw 'Expected a numeric run ID and lowercase SHA-256'
    }
    $run = gh api "repos/$env:GITHUB_REPOSITORY/actions/runs/$env:LINUX_RUN" | ConvertFrom-Json
    if ($LASTEXITCODE -ne 0) { throw 'Cannot load Linux evidence' }
    Confirm-LinuxRun $run $env:GITHUB_SHA
    "attempt=$($run.run_attempt)" >> $env:GITHUB_OUTPUT
    exit 0
}

# On the ephemeral hosted VM only. Give the worker read access to the staged
# inputs and write access solely to its own disposable working tree.
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:HOST_TYPE -ne 'github-hosted' -or
    $env:RUNNER_OS -ne 'Windows' -or $env:RUNNER_ARCH -ne 'X64') { throw 'Hosted Windows x64 only' }
$clock = [Diagnostics.Stopwatch]::StartNew()
$account = 'pulse' + [guid]::NewGuid().ToString('N').Substring(0,12)
$root = Join-Path $env:ProgramData $account
$worker = $null
$user = $null
$rows = @()
$ok = $false
try {
    $password = ConvertTo-SecureString ('Qa9!' + [guid]::NewGuid().ToString('N')) -AsPlainText -Force
    $user = New-LocalUser -Name $account -Password $password
    Add-LocalGroupMember -SID 'S-1-5-32-545' -Member $user
    $sid = $user.SID.Value
    New-Item -ItemType Directory $root | Out-Null
    icacls.exe $root /inheritance:r /grant:r '*S-1-5-32-544:(OI)(CI)F' '*S-1-5-18:(OI)(CI)F' "*${sid}:(OI)(CI)RX" *> $null
    if ($LASTEXITCODE -ne 0) { throw 'Staging ACL' }
    New-Item -ItemType Directory "$root/work" | Out-Null
    icacls.exe "$root/work" /grant:r "*${sid}:(OI)(CI)F" *> $null
    if ($LASTEXITCODE -ne 0) { throw 'Worker ACL' }
    Copy-Item candidate,tools -Destination $root -Recurse
    Copy-Item $PSCommandPath -Destination $root
    @{sid=$sid; sha=$env:GITHUB_SHA; digest=$env:ZIP_SHA; java=$env:JAVA_HOME
      python=(Get-Command python.exe).Source} | ConvertTo-Json | Set-Content "$root/settings.json"
    $credential = [pscredential]::new("$env:COMPUTERNAME\$account", $password)
    $worker = Start-Process -FilePath "$PSHOME/pwsh.exe" -Credential $credential -LoadUserProfile -PassThru `
        -WorkingDirectory $root -ArgumentList '-NoProfile -NonInteractive -File windows.ps1 -Child'
    if (!$worker.WaitForExit(360000)) {
        $worker.Kill($true)
        throw 'Timeout'
    }
    $ok = $worker.ExitCode -eq 0

} catch {
    $ok = $false
} finally {
    if ($user) { Remove-LocalUser -SID $user.SID }
    if (Test-Path "$root/work/result.txt") { $rows = @(Get-Content "$root/work/result.txt") }
    if (Test-Path $root) { Remove-Item -LiteralPath $root -Recurse -Force }
    $minutes = [math]::Round($clock.Elapsed.TotalMinutes, 3)
    @"
### Windows x64 rehearsal on $([Environment]::OSVersion.Version), Temurin 25.0.5+8
Commit $env:GITHUB_SHA · ZIP SHA-256 $env:ZIP_SHA
[Linux]($env:GITHUB_SERVER_URL/$env:GITHUB_REPOSITORY/actions/runs/$env:LINUX_RUN) · [Windows]($env:GITHUB_SERVER_URL/$env:GITHUB_REPOSITORY/actions/runs/$env:GITHUB_RUN_ID)
Single worker step elapsed and summed runner minutes $minutes (excludes setup and teardown).

| Check | Result |
| --- | --- |
"@ >> $env:GITHUB_STEP_SUMMARY
    Write-Matrix $rows
}
if (!$ok) { throw 'Windows worker failed' }
