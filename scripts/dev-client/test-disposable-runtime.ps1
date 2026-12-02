param(
    [string]$WorkspaceRoot = (Resolve-Path "$PSScriptRoot\..\..").Path,
    [Parameter(Mandatory = $true)]
    [string]$WrapperScript
)

$ErrorActionPreference = 'Stop'
$root = Join-Path $WorkspaceRoot ("build/reports/dev-client-regression/disposable-runtime/" + [guid]::NewGuid().ToString('N'))
$runtime = Join-Path $root 'fresh-runtime'
$null = New-Item -ItemType Directory -Force -Path $root
$startScript = Join-Path $PSScriptRoot 'start-and-ready.ps1'
$buildScript = Join-Path $WorkspaceRoot 'workspace/build.gradle'
$wrapper = $WrapperScript
$cases = @()

try {
    foreach ($scriptPath in $startScript, $wrapper) {
        $parseErrors = $null
        [System.Management.Automation.Language.Parser]::ParseFile($scriptPath, [ref]$null, [ref]$parseErrors) | Out-Null
        if ($parseErrors.Count) { throw "PowerShell parser rejected ${scriptPath}: $($parseErrors[0].Message)" }
    }
    $cases += 'powershell-parser'

    $result = & $startScript -WorkspaceRoot $WorkspaceRoot -DisposableRuntimeDirectory $runtime -PreflightOnly
    $manifestPath = Join-Path $runtime 'dev-client-disposable-runtime.json'
    $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    if (-not $result.ok -or $result.launched -or $result.discoveryPath -ne (Join-Path $runtime 'dev-client-automation.json') -or
            $manifest.id -notmatch '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' -or
            $manifest.path -ne [System.IO.Path]::GetFullPath($runtime) -or -not $manifest.worldName -or $manifest.state -ne 'active' -or
            (Get-Content -LiteralPath (Join-Path $runtime 'options.txt') -Raw) -cne 'onboardAccessibility:false') {
        throw 'Disposable runtime preflight did not create the required fresh manifest and aligned discovery path.'
    }
    $cases += 'fresh-manifest-and-discovery'

    $manualWorkspace = Join-Path $root 'manual-workspace'
    $manualPreflight = & $startScript -WorkspaceRoot $manualWorkspace -PreflightOnly
    if (-not $manualPreflight.ok -or (Test-Path -LiteralPath (Join-Path $manualWorkspace 'workspace/run/options.txt'))) {
        throw 'Manual runtime preflight changed its options configuration.'
    }
    $cases += 'manual-options-unchanged'

    $rejected = $false
    try { & $startScript -WorkspaceRoot $WorkspaceRoot -DisposableRuntimeDirectory $runtime -PreflightOnly } catch { $rejected = $_.Exception.Message -match 'must not already exist' }
    if (-not $rejected) { throw 'Disposable runtime reuse was not rejected.' }
    $cases += 'reuse-rejected'

    $rejected = $false
    try { & $startScript -WorkspaceRoot $WorkspaceRoot -DisposableRuntimeDirectory 'relative-runtime' -PreflightOnly } catch { $rejected = $_.Exception.Message -match 'absolute path' }
    if (-not $rejected) { throw 'Relative disposable runtime was not rejected.' }
    $cases += 'relative-path-rejected'

    $build = Get-Content -LiteralPath $buildScript -Raw
    foreach ($required in 'dev_client_regression_game_directory', 'devclientautomation.disposableRuntimeDirectory', 'devclientautomation.disposableRuntimeId', 'devclientautomation.disposableWorldName') {
        if ($build -notmatch [regex]::Escape($required)) { throw "Regression client is missing $required." }
    }
    $manualClientBlocks = @(
        ($build -split '(?m)^\s*client2\s*\{')[0] -split '(?m)^\s*client\s*\{' | Select-Object -Last 1
        (($build -split '(?m)^\s*client2\s*\{')[1] -split '(?m)^\s*regressionClient\s*\{' | Select-Object -First 1)
    )
    if (@($manualClientBlocks | Where-Object { $_ -match 'dev_client_regression_game_directory|devclientautomation\.disposable' }).Count) {
        throw 'Disposable runtime configuration changed a manual client.'
    }
    $cases += 'regression-client-only'

    $launchHarness = Join-Path $root 'ownership-fallback'
    $null = New-Item -ItemType Directory -Force -Path "$launchHarness/scripts/dev-client"
    Copy-Item -LiteralPath $startScript -Destination "$launchHarness/scripts/dev-client/start-and-ready.ps1"
    @'
function Start-Process {
    param($FilePath, $ArgumentList, $WorkingDirectory, $WindowStyle, $PassThru, $RedirectStandardOutput, $RedirectStandardError)
    $process = [pscustomobject]@{ HasExited = $false }
    $process | Add-Member -MemberType ScriptProperty -Name Id -Value { throw 'injected identity getter failure' }
    $process | Add-Member -MemberType ScriptProperty -Name StartTime -Value { throw 'injected identity getter failure' }
    $process | Add-Member -MemberType ScriptMethod -Name Kill -Value {
        param($EntireProcessTree)
        Add-Content -LiteralPath $env:DCA_RAW_STOP_LOG -Value "kill:$EntireProcessTree"
        $this.HasExited = $true
    }
    $process | Add-Member -MemberType ScriptMethod -Name WaitForExit -Value {
        param($Milliseconds)
        Add-Content -LiteralPath $env:DCA_RAW_STOP_LOG -Value "wait:$Milliseconds"
        return $true
    }
    return $process
}
function Assert-ClientLaunchAvailable {
    param($DiscoveryPath)
    if (Test-Path -LiteralPath $DiscoveryPath) { throw 'Fixture discovery path is already occupied.' }
}
function New-ClientOwnership { param($Launcher) throw 'injected ownership construction failure' }
function Stop-OwnedClient {
    param($Ownership, $KeepClientOpen, $WaitForRegression)
    throw 'raw fallback must not construct ownership'
}
'@ | Set-Content -LiteralPath "$launchHarness/scripts/dev-client/client-lifecycle.ps1" -Encoding utf8
    $env:DCA_RAW_STOP_LOG = Join-Path $launchHarness 'raw-stop.log'
    $fallbackRejected = $false
    try { & "$launchHarness/scripts/dev-client/start-and-ready.ps1" -WorkspaceRoot $launchHarness -TimeoutSeconds 1 } catch {
        $fallbackRejected = $true
        $fallback = $_.Exception.Data['ClientLifecycle']
        if (-not $fallback.ok -or -not $fallback.rawLauncher -or
                ((Get-Content -LiteralPath $env:DCA_RAW_STOP_LOG) -join ',') -ne 'kill:True,wait:5000' -or
                $_.Exception.Data.Contains('ClientOwnership')) {
            throw 'Ownership construction failure did not stop the raw launcher without identity reads.'
        }
    }
    if (-not $fallbackRejected) { throw 'Injected ownership construction failure did not fail startup.' }
    Remove-Item Env:DCA_RAW_STOP_LOG -ErrorAction SilentlyContinue
    $cases += 'raw-ownership-fallback-stop'

    $cleanupHarness = Join-Path $root 'established-ownership'
    $null = New-Item -ItemType Directory -Force -Path "$cleanupHarness/scripts/dev-client"
    Copy-Item -LiteralPath $startScript -Destination "$cleanupHarness/scripts/dev-client/start-and-ready.ps1"
    @'
function Start-Process {
    param($FilePath, $ArgumentList, $WorkingDirectory, $WindowStyle, $PassThru, $RedirectStandardOutput, $RedirectStandardError)
    [pscustomobject]@{ Id = 4244; StartTime = [datetime]::UtcNow; HasExited = $false }
}
function Assert-ClientLaunchAvailable {
    param($DiscoveryPath)
    if (Test-Path -LiteralPath $DiscoveryPath) { throw 'Fixture discovery path is already occupied.' }
}
function Start-Sleep { param($Seconds, $Milliseconds) }
function New-ClientOwnership {
    param($Launcher)
    [pscustomobject]@{ launcherProcessId = $Launcher.Id; launcherStartedAtUtc = $Launcher.StartTime.ToString('o'); processId = 0; processStartedAtUtc = $null; baseUrl = $null }
}
function Stop-OwnedClient {
    param($Ownership, $KeepClientOpen, $WaitForRegression)
    [pscustomobject]@{ ok = $true; status = 'stopped'; ownership = $Ownership; errors = @() }
}
'@ | Set-Content -LiteralPath "$cleanupHarness/scripts/dev-client/client-lifecycle.ps1" -Encoding utf8
    $cleanupFailure = $null
    try { & "$cleanupHarness/scripts/dev-client/start-and-ready.ps1" -WorkspaceRoot $cleanupHarness -TimeoutSeconds 0 } catch { $cleanupFailure = $_ }
    if ($null -eq $cleanupFailure -or $cleanupFailure.Exception.Message -notmatch 'Timed out waiting for dev-client automation bridge' -or
            $null -eq $cleanupFailure.Exception.Data['ClientLifecycle'] -or -not $cleanupFailure.Exception.Data['ClientLifecycle'].ok) {
        throw 'Bridge readiness failure lost its original exception or established-owner cleanup lifecycle.'
    }
    $cases += 'established-ownership-cleanup-lifecycle'

    $worldLoadHarness = Join-Path $root 'world-load-rejection'
    $null = New-Item -ItemType Directory -Force -Path "$worldLoadHarness/scripts/dev-client"
    Copy-Item -LiteralPath $startScript -Destination "$worldLoadHarness/scripts/dev-client/start-and-ready.ps1"
    @'
function Start-Process {
    param($FilePath, $ArgumentList, $WorkingDirectory, $WindowStyle, $PassThru, $RedirectStandardOutput, $RedirectStandardError)
    $runDirectory = Join-Path $WorkingDirectory 'workspace/run'
    New-Item -ItemType Directory -Force -Path $runDirectory | Out-Null
    @{ host = 'fixture'; port = 1; processId = 0 } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runDirectory 'dev-client-automation.json') -Encoding utf8
    [pscustomobject]@{ Id = 4245; StartTime = [datetime]::UtcNow; HasExited = $false }
}
function Assert-ClientLaunchAvailable {
    param($DiscoveryPath)
    if (Test-Path -LiteralPath $DiscoveryPath) { throw 'Fixture discovery path is already occupied.' }
}
function Start-Sleep { param($Seconds, $Milliseconds) }
function New-ClientOwnership {
    param($Launcher)
    [pscustomobject]@{ launcherProcessId = $Launcher.Id; launcherStartedAtUtc = $Launcher.StartTime.ToString('o'); processId = 0; processStartedAtUtc = $null; baseUrl = $null }
}
function Set-OwnedClientDiscovery {
    param($Ownership, $Discovery)
    $Ownership.baseUrl = 'http://fixture'
}
function Stop-OwnedClient {
    param($Ownership, $KeepClientOpen, $WaitForRegression)
    [pscustomobject]@{ ok = $true; status = 'stopped'; errors = @() }
}
function Invoke-RestMethod {
    param($Method, $Uri, $ContentType, $Body, $TimeoutSec)
    if ($Uri -like '*/state') { return [pscustomobject]@{ playerLoaded = $false; screenSimpleName = 'TitleScreen' } }
    if ($Uri -like '*/capabilities') { return [pscustomobject]@{ ok = $true; protocolVersion = 1; loader = 'neoforge'; backgroundInput = $true } }
    if ($Uri -like '*/world/load') { return [pscustomobject]@{ ok = $false; message = 'unsafe bridge detail' } }
    throw "Unexpected fixture request: $Uri"
}
'@ | Set-Content -LiteralPath "$worldLoadHarness/scripts/dev-client/client-lifecycle.ps1" -Encoding utf8
    $worldLoadFailure = $null
    try { & "$worldLoadHarness/scripts/dev-client/start-and-ready.ps1" -WorkspaceRoot $worldLoadHarness -TimeoutSeconds 1 } catch { $worldLoadFailure = $_ }
    if ($null -eq $worldLoadFailure -or $worldLoadFailure.Exception.Message -cne 'Dev-client world load request was rejected.' -or
            $worldLoadFailure.Exception.Message -match 'fixture|unsafe' -or $null -eq $worldLoadFailure.Exception.Data['ClientLifecycle']) {
        throw 'World-load rejection was not immediate, safe, or lifecycle-backed.'
    }
    $cases += 'world-load-rejection'

    $rawWrapperHarness = Join-Path $root 'raw-wrapper-harness'
    $null = New-Item -ItemType Directory -Force -Path "$rawWrapperHarness/scripts/dev-client"
    Copy-Item -LiteralPath $startScript -Destination "$rawWrapperHarness/scripts/dev-client/start-and-ready.ps1"
    Copy-Item -LiteralPath "$launchHarness/scripts/dev-client/client-lifecycle.ps1" -Destination "$rawWrapperHarness/scripts/dev-client/client-lifecycle.ps1"
    $rawWrapperArtifacts = Join-Path $root 'raw-wrapper'
    $env:DCA_RAW_STOP_LOG = Join-Path $rawWrapperHarness 'raw-stop.log'
    $rawWrapperFailed = $false
    try { $null = & $wrapper -WorkspaceRoot $rawWrapperHarness -ArtifactDirectory $rawWrapperArtifacts -CandidateIdentity candidate -RuntimeBuildIdentity runtime -TestIdsCsv 'raw-case' } catch { $rawWrapperFailed = $true }
    $rawSummary = Get-Content -LiteralPath (Join-Path $rawWrapperArtifacts 'owned-invocation.json') -Raw | ConvertFrom-Json
    $rawQuarantine = @($rawSummary.cases)[0].quarantine.quarantinedPath
    if (-not $rawWrapperFailed -or ((Get-Content -LiteralPath $env:DCA_RAW_STOP_LOG) -join ',') -ne 'kill:True,wait:5000' -or
            -not (Test-Path -LiteralPath $rawQuarantine) -or
            (Get-Content -LiteralPath (Join-Path $rawQuarantine 'dev-client-disposable-runtime.json') -Raw | ConvertFrom-Json).state -ne 'quarantined') {
        throw 'Raw launcher cleanup did not complete before wrapper quarantine.'
    }
    Remove-Item Env:DCA_RAW_STOP_LOG -ErrorAction SilentlyContinue
    $cases += 'raw-stop-before-quarantine'

    $wrapperHarness = Join-Path $root 'wrapper-harness'
    $harnessScripts = Join-Path $wrapperHarness 'scripts/dev-client'
    $null = New-Item -ItemType Directory -Force -Path $harnessScripts
    @'
param([string]$DisposableRuntimeDirectory, [string]$WorldName)
New-Item -ItemType Directory -Path $DisposableRuntimeDirectory | Out-Null
@{ id = [guid]::NewGuid().ToString(); path = $DisposableRuntimeDirectory; worldName = $WorldName; state = 'active' } |
    ConvertTo-Json | Set-Content -LiteralPath (Join-Path $DisposableRuntimeDirectory 'dev-client-disposable-runtime.json') -Encoding utf8
$env:DCA_DISPOSABLE_RUNTIME = $DisposableRuntimeDirectory
$ownership = [pscustomobject]@{ launcherProcessId = 4243; launcherStartedAtUtc = [datetime]::UtcNow.ToString('o'); processId = 0; processStartedAtUtc = $null; baseUrl = 'http://fixture/token' }
if ($env:DCA_DISPOSABLE_TEST_MODE -eq 'startup-failure') {
    $failure = [InvalidOperationException]::new('injected startup failure')
    $failure.Data['ClientOwnership'] = $ownership
    $failure.Data['ClientLifecycle'] = [pscustomobject]@{ ok = $false; baseUrl = 'http://fixture/token'; errors = @('injected startup cleanup failure') }
    throw $failure
}
[pscustomobject]@{ baseUrl = 'http://fixture/token'; ownership = $ownership }
'@ | Set-Content -LiteralPath (Join-Path $harnessScripts 'start-and-ready.ps1') -Encoding utf8
    @'
param()
[pscustomobject]@{ ok = $true }
'@ | Set-Content -LiteralPath (Join-Path $harnessScripts 'regression.ps1') -Encoding utf8
    @'
function Stop-OwnedClient {
    param($Ownership, $KeepClientOpen, $WaitForRegression, $TimeoutSeconds)
    Set-Content -LiteralPath (Join-Path $env:DCA_DISPOSABLE_RUNTIME 'stop-complete.txt') -Value 'stopped'
    [pscustomobject]@{ ok = $true; baseUrl = 'http://fixture/token'; errors = @() }
}
'@ | Set-Content -LiteralPath (Join-Path $harnessScripts 'client-lifecycle.ps1') -Encoding utf8

    $blankArtifacts = Join-Path $root 'blank-ids'
    $blankRejected = $false
    try { & $wrapper -WorkspaceRoot $wrapperHarness -ArtifactDirectory $blankArtifacts -CandidateIdentity candidate -RuntimeBuildIdentity runtime -TestIdsCsv '' } catch { $blankRejected = $_.Exception.Message -match 'one explicit test ID' }
    if (-not $blankRejected -or (Test-Path -LiteralPath $blankArtifacts)) { throw 'Blank TestIdsCsv reached wrapper startup.' }
    $cases += 'blank-ids-rejected-before-startup'

    foreach ($mode in 'startup-failure', 'success') {
        $caseArtifacts = Join-Path $root "wrapper-$mode"
        $env:DCA_DISPOSABLE_TEST_MODE = $mode
        $env:DCA_DISPOSABLE_RUNTIME = $null
        $expectedFailure = $mode -eq 'startup-failure'
        $threw = $false
        try { $null = & $wrapper -WorkspaceRoot $wrapperHarness -ArtifactDirectory $caseArtifacts -CandidateIdentity candidate -RuntimeBuildIdentity runtime -TestIdsCsv 'only-case' } catch { $threw = $true }
        if ($threw -ne $expectedFailure) { throw "$mode wrapper outcome was incorrect." }
        $summary = Get-Content -LiteralPath (Join-Path $caseArtifacts 'owned-invocation.json') -Raw | ConvertFrom-Json
        $case = @($summary.cases)[0]
        $quarantine = $case.quarantine.quarantinedPath
        if (-not (Test-Path -LiteralPath $quarantine) -or
                (Get-Content -LiteralPath (Join-Path $quarantine 'dev-client-disposable-runtime.json') -Raw | ConvertFrom-Json).state -ne 'quarantined' -or
                -not (Test-Path -LiteralPath (Join-Path $quarantine 'stop-complete.txt'))) {
            throw "$mode did not stop before terminal runtime quarantine."
        }
        if ($mode -eq 'startup-failure') {
            if (-not (Test-Path -LiteralPath (Join-Path $case.artifactDirectory 'startup-lifecycle.json')) -or
                    @($summary.failures | Where-Object phase -eq 'startup-cleanup').Count -ne 1 -or
                    @($summary.failures | Where-Object phase -eq 'case').Count -ne 1 -or
                    (Get-Content -LiteralPath (Join-Path $case.artifactDirectory 'startup-lifecycle.json') -Raw) -match 'http://fixture') {
                throw 'Startup lifecycle failure was lost, merged, or not sanitized.'
            }
        }
    }
    Remove-Item Env:DCA_DISPOSABLE_TEST_MODE -ErrorAction SilentlyContinue
    Remove-Item Env:DCA_DISPOSABLE_RUNTIME -ErrorAction SilentlyContinue
    $cases += 'startup-lifecycle-and-quarantine'

    [pscustomobject]@{ ok = $true; cases = $cases; artifacts = $root }
} finally {
    if (Test-Path -LiteralPath $runtime) {
        $manifestPath = Join-Path $runtime 'dev-client-disposable-runtime.json'
        if (Test-Path -LiteralPath $manifestPath) {
            $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
            $manifest.state = 'quarantined'
            $manifest | ConvertTo-Json | Set-Content -LiteralPath $manifestPath -Encoding utf8 -NoNewline
        }
        Move-Item -LiteralPath $runtime -Destination "$runtime.quarantined"
    }
}
