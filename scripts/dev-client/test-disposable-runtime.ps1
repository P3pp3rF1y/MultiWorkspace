param(
    [string]$WorkspaceRoot = (Resolve-Path "$PSScriptRoot\..\..").Path,
    [Parameter(Mandatory = $true)] [string]$ScratchDirectory,
    [Parameter(Mandatory = $true)] [string]$JavaHome,
    [Parameter(Mandatory = $true)] [string]$GradleHome,
    [Parameter(Mandatory = $true)] [string]$GradleUserHome
)

$ErrorActionPreference = 'Stop'
$runnerScript = Join-Path $PSScriptRoot 'run-regression.ps1'
foreach ($directory in $ScratchDirectory, $JavaHome, $GradleHome, $GradleUserHome) {
    if (-not [IO.Path]::IsPathFullyQualified($directory) -or -not [IO.Directory]::Exists($directory)) {
        throw 'Disposable-runtime harness requires existing absolute scratch, Java, Gradle and offline cache directories.'
    }
}
$gradleJar = Join-Path $GradleHome 'lib/gradle-gradle-cli-main-9.1.0.jar'
$java = Join-Path $JavaHome 'bin/java.exe'
if (-not [IO.File]::Exists($java) -or -not [IO.File]::Exists($gradleJar) -or
        [IO.File]::ReadAllText((Join-Path $JavaHome 'release')) -notmatch '(?m)^JAVA_VERSION="25(?:[."+])' -or
        -not [IO.Directory]::Exists((Join-Path $GradleUserHome 'caches'))) {
    throw 'Disposable-runtime harness requires Java 25, installed Gradle 9.1.0 and an offline cache.'
}
foreach ($credentialFile in 'gradle.properties','init.gradle','init.gradle.kts','init.d') {
    if (Test-Path -LiteralPath (Join-Path $GradleUserHome $credentialFile)) {
        throw 'Use an isolated credential-free Gradle home without user properties or init scripts.'
    }
}
$root = Join-Path $ScratchDirectory ("disposable-runtime-" + [guid]::NewGuid().ToString('N'))
$runtime = Join-Path $root 'fresh-runtime'
$null = New-Item -ItemType Directory -Force -Path $root
$startScript = Join-Path $PSScriptRoot 'start-and-ready.ps1'
$buildScript = Join-Path $WorkspaceRoot 'workspace/build.gradle'
$cases = @()
$originalTemp = $env:TEMP

function Finish-HarnessInvocation {
    [CmdletBinding()]
    param([scriptblock]$Run, [scriptblock]$Teardown, $Capture, [int]$DrainMilliseconds = 5000)
    $failure = $null
    try { & $Run } catch { $failure = $_ }
    try { & $Teardown } catch {
        if ($null -eq $failure) { $failure = $_ } else { Write-Warning "Separate fixture teardown failure: $($_.Exception.Message)" }
    }
    try {
        if ($Capture.copies.Count -and -not [Threading.Tasks.Task]::WaitAll($Capture.copies.ToArray(), $DrainMilliseconds)) {
            throw 'Isolated harness output drain timed out; partial logs were retained.'
        }
    } catch {
        if ($null -eq $failure) { $failure = $_ } else { Write-Warning "Separate output drain failure: $($_.Exception.Message)" }
    }
    try {
        # Never dispose a stream or process underneath an unfinished async copy.
        if (-not @($Capture.copies | Where-Object { -not $_.IsCompleted }).Count) {
            foreach ($file in $Capture.files) { $file.Dispose() }
            if ($null -ne $Capture.process) { $Capture.process.Dispose() }
        }
    } catch {
        if ($null -eq $failure) { $failure = $_ } else { Write-Warning "Separate capture disposal failure: $($_.Exception.Message)" }
    }
    if ($null -ne $failure) { throw $failure }
}

function Get-PinnedHarnessProcess {
    param([string]$Path)
    $identity = [IO.File]::ReadAllText($Path) | ConvertFrom-Json
    if (($identity.id -isnot [int] -and $identity.id -isnot [long]) -or $identity.id -le 0 -or $identity.id -gt [int]::MaxValue -or
            $identity.startedUtcTicks -isnot [long] -or $identity.startedUtcTicks -le 0) {
        throw 'Invalid private fixture identity.'
    }
    $process = Get-Process -Id ([int]$identity.id) -ErrorAction Stop
    try {
        $null = $process.Handle
        if ($process.HasExited -or $process.StartTime.ToUniversalTime().Ticks -ne $identity.startedUtcTicks) {
            throw 'Private fixture identity no longer matches.'
        }
        return $process
    } catch { $process.Dispose(); throw }
}

function Receive-HarnessIdentities {
    param($Fixture, [switch]$Final)
    $failure = $null
    foreach ($role in 'launcher','client') {
        $path = Join-Path $Fixture.directory "$role.identity.json"
        if ($null -eq $Fixture.handles[$role] -and [IO.File]::Exists($path)) {
            try {
                $Fixture.handles[$role] = Get-PinnedHarnessProcess $path
                if (-not $Final) {
                    $ack = [IO.File]::Open("$path.pinned", [IO.FileMode]::CreateNew)
                    $ack.Dispose()
                }
            } catch { if ($null -eq $failure) { $failure = $_ } }
        }
    }
    if ($null -ne $failure) { throw $failure }
}

function Invoke-IsolatedHarnessProcess {
    param([string]$Executable, [string[]]$Arguments, [string]$Log, $Fixture)
    $start = [Diagnostics.ProcessStartInfo]::new($Executable)
    $start.UseShellExecute = $false
    $start.RedirectStandardOutput = $true
    $start.RedirectStandardError = $true
    $start.WorkingDirectory = $WorkspaceRoot
    $start.Environment.Clear()
    $windows = [Environment]::GetFolderPath('Windows')
    foreach ($entry in @{
        SystemRoot = $windows; WINDIR = $windows; ComSpec = (Join-Path $windows 'System32/cmd.exe')
        Path = "$PSHOME;$JavaHome\bin;$windows\System32"; JAVA_HOME = $JavaHome; GRADLE_USER_HOME = $GradleUserHome
        TEMP = $ScratchDirectory; TMP = $ScratchDirectory
    }.GetEnumerator()) { $start.Environment[$entry.Key] = $entry.Value }
    foreach ($argument in $Arguments) { $start.ArgumentList.Add($argument) }
    $capture = @{ process = $null; attempted = $false; exit = $null
        copies = [Collections.Generic.List[Threading.Tasks.Task]]::new()
        files = [Collections.Generic.List[IO.FileStream]]::new() }
    Finish-HarnessInvocation -Capture $capture -Run {
        foreach ($path in "$Log.stdout","$Log.stderr") {
            $capture.files.Add([IO.File]::Open($path, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::Read))
        }
        $capture.attempted = $true
        $process = $capture.process = [Diagnostics.Process]::Start($start)
        $null = $process.Handle
        $capture.stdoutEncoding = $process.StandardOutput.CurrentEncoding
        $capture.stderrEncoding = $process.StandardError.CurrentEncoding
        $capture.copies.Add($process.StandardOutput.BaseStream.CopyToAsync($capture.files[0]))
        $capture.copies.Add($process.StandardError.BaseStream.CopyToAsync($capture.files[1]))
        $wait = [Diagnostics.Stopwatch]::StartNew()
        do {
            $remaining = 360000 - [int]$wait.ElapsedMilliseconds
            if ($process.WaitForExit([Math]::Max(0, [Math]::Min(50, $remaining)))) {
                $capture.exit = $process.ExitCode
                [IO.File]::WriteAllText("$Log.exit", [string]$capture.exit)
                return
            }
            if ($remaining -gt 0 -and $null -ne $Fixture) { Receive-HarnessIdentities $Fixture }
        } while ($remaining -gt 0)
        throw 'Isolated harness process timed out.'
    } -Teardown {
        $process = $capture.process
        $exitLogFailure = $null
        if ($null -eq $capture.exit -and $capture.attempted) {
            if ($null -eq $process) { throw 'Controller execution is unknown; fixture snapshots are not final.' }
            if (-not $process.HasExited) { $process.Kill($null -eq $Fixture) }
            if (-not $process.WaitForExit(5000)) { throw 'Controller exit is unconfirmed; fixture snapshots are not final.' }
            $capture.exit = $process.ExitCode
            try { [IO.File]::WriteAllText("$Log.exit", [string]$capture.exit) } catch { $exitLogFailure = $_ }
        }
        if ($null -ne $Fixture) {
            try {
                # Final snapshot only after the controller can no longer start anything.
                $identityFailure = $null
                try { Receive-HarnessIdentities $Fixture -Final } catch { $identityFailure = $_ }
                $incomplete = $false
                $survivors = @()
                foreach ($role in 'client','launcher') {
                    $handle = $Fixture.handles[$role]
                    if ($null -eq $handle) { $incomplete = $true; continue }
                    if (-not $handle.HasExited) { $survivors += $handle }
                }
                $needsPrivateExit = $Fixture.mode -ceq 'receipt-write-failure'
                $cleanupFailed = $false
                foreach ($handle in $survivors) {
                    try {
                        if (-not $handle.HasExited) { $handle.Kill($false) }
                        if (-not $handle.WaitForExit(5000)) { $cleanupFailed = $true }
                    } catch { $cleanupFailed = $true }
                }
                if ($null -ne $identityFailure) { Write-Warning "Separate private fixture identity failure: $($identityFailure.Exception.Message)" }
                if ($cleanupFailed -or $null -ne $identityFailure -or ($Fixture.expectsStart -and $incomplete) -or
                        (-not $Fixture.expectsStart -and $Fixture.handles.Count) -or
                        ($needsPrivateExit -and $survivors.Count -ne 2) -or
                        (-not $needsPrivateExit -and $survivors.Count)) {
                    throw 'Private fixture exit or expected controller cleanup was not proven.'
                }
            } finally {
                foreach ($handle in $Fixture.handles.Values) { $handle.Dispose() }
            }
        }
        if ($null -ne $exitLogFailure) { throw $exitLogFailure }
    }
    if ($capture.copies.Count -ne 2 -or $null -eq $capture.exit) { throw 'Incomplete isolated harness capture.' }
    [IO.File]::WriteAllText($Log, [IO.File]::ReadAllText("$Log.stdout", $capture.stdoutEncoding) +
        "`n" + [IO.File]::ReadAllText("$Log.stderr", $capture.stderrEncoding))
    return $capture.exit
}

try {
    $drainOrder = [Collections.Generic.List[string]]::new()
    $drainProbe = @{ process = $null; files = @(); copies = [Collections.Generic.List[Threading.Tasks.Task]]::new() }
    $incompleteCopy = [Threading.Tasks.TaskCompletionSource[bool]]::new()
    $drainProbe.copies.Add($incompleteCopy.Task)
    $observedDrainError = $null
    $observedPrimary = $null
    try {
        Finish-HarnessInvocation -Capture $drainProbe -DrainMilliseconds 0 -Run {
            $drainOrder.Add('run')
            throw 'synthetic original capture failure'
        } -Teardown {
            if ($incompleteCopy.Task.IsCompleted) { throw 'Probe copy completed before teardown.' }
            $drainOrder.Add('teardown')
            Write-Warning 'synthetic teardown boundary'
        } -WarningVariable observedDrainError -WarningAction SilentlyContinue
    } catch { $observedPrimary = $_ }
    if ($observedPrimary.Exception.Message -cne 'synthetic original capture failure' -or
            ($drainOrder -join ',') -cne 'run,teardown' -or
            ($observedDrainError -join "`n") -notmatch '^synthetic teardown boundary\nSeparate output drain failure: .*timed out') {
        throw 'Harness teardown/drain ordering or primary-failure preservation changed.'
    }
    $null = $incompleteCopy.TrySetCanceled()
    $cases += 'bounded-output-drain-order'

    $launcherTemp = Join-Path $root 'temp'
    $null = New-Item -ItemType Directory -Path $launcherTemp
    $env:TEMP = $launcherTemp
    foreach ($scriptPath in $startScript, $runnerScript) {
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
            (Test-Path -LiteralPath (Join-Path $runtime 'options.txt'))) {
        throw 'Disposable runtime preflight did not create the required fresh manifest and aligned discovery path with untouched options.'
    }
    $cases += 'fresh-manifest-and-discovery'

    $manualWorkspace = Join-Path $root 'manual-workspace'
    $manualPreflight = & $startScript -WorkspaceRoot $manualWorkspace -PreflightOnly
    if (-not $manualPreflight.ok -or (Test-Path -LiteralPath (Join-Path $manualWorkspace 'workspace/run/options.txt'))) {
        throw 'Manual runtime preflight changed its options configuration.'
    }
    $manualRun = Join-Path $manualWorkspace 'workspace/run'
    $null = New-Item -ItemType Directory -Force -Path $manualRun
    $manualOptions = Join-Path $manualRun 'options.txt'
    Set-Content -LiteralPath $manualOptions -Value 'tutorialStep:movement' -NoNewline
    $null = & $startScript -WorkspaceRoot $manualWorkspace -PreflightOnly
    if ((Get-Content -LiteralPath $manualOptions -Raw) -cne 'tutorialStep:movement') {
        throw 'Manual runtime preflight overwrote existing options.'
    }
    $cases += 'manual-options-unchanged'

    foreach ($viewer in 'emi', 'rei') {
        $rejectedRuntime = Join-Path $root "rejected-$viewer"
        $rejected = $false
        try { & $startScript -WorkspaceRoot $WorkspaceRoot -DisposableRuntimeDirectory $rejectedRuntime -RecipeViewer $viewer } catch {
            $rejected = $_.Exception.Message -match "$viewer is unsupported on Minecraft 26\.4"
        }
        if (-not $rejected -or (Test-Path -LiteralPath $rejectedRuntime) -or
                (Test-Path -LiteralPath (Join-Path $runtime 'launcher-logs')) -or @(Get-ChildItem -LiteralPath $launcherTemp -Force).Count) {
            throw "Preflight or rejected $viewer selection created launcher state."
        }
        $cases += "preflight-and-unsupported-$viewer-do-not-create-launcher-logs"
    }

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

    $settings = Join-Path $root 'profile.jfc'
    Set-Content -LiteralPath $settings -Value '<configuration version="2.0"/>'
    $profileRuntime = Join-Path $root 'unlaunched-profile'
    $profileReports = Join-Path $root 'unwritten-profile-reports'
    $profileReport = Join-Path $root 'unwritten-profile-report.json'
    $rejectionWorkspace = Join-Path $root 'flight-rejection-harness'
    $rejectionScripts = Join-Path $rejectionWorkspace 'scripts/dev-client'
    $rejectionRun = Join-Path $rejectionWorkspace 'workspace/run'
    $null = New-Item -ItemType Directory -Force -Path $rejectionScripts, $rejectionRun
    Copy-Item $startScript, (Join-Path $PSScriptRoot 'run-regression.ps1') -Destination $rejectionScripts
    'function Assert-ClientLaunchAvailable { throw "Flight rejection unexpectedly reached launcher preflight" }' |
        Set-Content -LiteralPath (Join-Path $rejectionScripts 'client-lifecycle.ps1')
    $discovery = Join-Path $rejectionRun 'dev-client-automation.json'
    Set-Content -LiteralPath $discovery -Value 'unchanged discovery' -NoNewline
    $profileStart = @{ WorkspaceRoot = $rejectionWorkspace; FlightRecordingSettings = $settings; DisposableRuntimeDirectory = $profileRuntime
        MinimalRuntime = $true; SkipRecipeViewerReady = $true; CloseOnExit = $true }
    $profileRun = @{ WorkspaceRoot = $rejectionWorkspace; FlightRecordingSettings = $settings; DisposableRuntimeDirectory = $profileRuntime
        RegressionSuite = @('proof-first'); ArtifactDirectory = $profileReports }
    $runScript = Join-Path $rejectionScripts 'run-regression.ps1'
    $launcherRejections = @(
        @{ PreflightOnly = $true }, @{ KeepClientOpen = $true }, @{ RecipeViewer = 'none' }, @{ LoadWorld = $false },
        @{ Loader = 'fabric' }, @{ MinimalRuntime = $false }, @{ SkipRecipeViewerReady = $false }, @{ CloseOnExit = $false }
    )
    $controllerRejections = @(
        @{ BaseUrl = '' }, @{ BaseUrl = 'http://127.0.0.1:1' }, @{ KeepClientOpen = $true }, @{ RegressionSuite = @() },
        @{ RegressionSuite = @(',') },
        @{ Loader = 'fabric' }, @{ List = $true }, @{ Suite = @('proof-first') }, @{ Group = @('proof') },
        @{ Tier = 'fast' }, @{ ReportPath = $profileReport }, @{ ContinueOnFailure = $true },
        @{ ValidationRunDirectory = '' }, @{ ValidationInitScript = '' }
    )
    $pathRejections = @(
        @{ FlightRecordingSettings = '' }, @{ FlightRecordingSettings = $root },
        @{ FlightRecordingSettings = (Join-Path $root 'missing.jfc') }, @{ FlightRecordingSettings = (Join-Path $root 'bad.txt') },
        @{ DisposableRuntimeDirectory = '' }, @{ DisposableRuntimeDirectory = $runtime },
        @{ DisposableRuntimeDirectory = "$profileRuntime/missing/child" }, @{ DisposableRuntimeDirectory = 'relative-runtime' },
        @{ DisposableRuntimeDirectory = '\\server\share\runtime' }, @{ DisposableRuntimeDirectory = '\\?\D:\runtime' }
    )
    $invalidPathParent = Join-Path $root 'invalid-path-children'
    $null = New-Item -ItemType Directory -Path $invalidPathParent
    [IO.File]::WriteAllText((Join-Path $root 'bad.txt'), '<configuration version="2.0"/>')
    foreach ($invalid in 'with space','with,comma','with%percent','with!bang','with"quote','with&shell','NUL.jfc','COM1','LPT9','dir.','.', '..') {
        $pathRejections += @{ DisposableRuntimeDirectory = "$invalidPathParent/$invalid" }
    }
    foreach ($entry in @(
        @{ script = (Join-Path $rejectionScripts 'start-and-ready.ps1'); defaults = $profileStart; rejects = $launcherRejections + $pathRejections },
        @{ script = $runScript; defaults = $profileRun; rejects = $controllerRejections + $pathRejections }
    )) {
        foreach ($invalid in $entry.rejects) {
            $params = $entry.defaults.Clone()
            foreach ($key in $invalid.Keys) { $params[$key] = $invalid[$key] }
            $rejected = $false
            try { & $entry.script @params } catch { $rejected = $_.Exception.Message -match 'FlightRecordingSettings requires|Flight recording requires|DisposableRuntimeDirectory requires' }
            if (-not $rejected) { throw "Flight recording accepted incompatible arguments: $($invalid | ConvertTo-Json -Compress)" }
        }
        $oldValidation = $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT
        $defaults = $entry.defaults
        try {
            $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT = 'inherited-validation'
            $rejected = $false
            try { & $entry.script @defaults } catch { $rejected = $_.Exception.Message -match 'FlightRecordingSettings requires|DisposableRuntimeDirectory requires' }
            if (-not $rejected) { throw 'Flight recording accepted inherited validation state.' }
        } finally { $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT = $oldValidation }
    }
    if (@($profileRuntime, $profileReports, $profileReport | Where-Object { Test-Path -LiteralPath $_ }).Count -or
            @(Get-ChildItem -LiteralPath $launcherTemp -Force).Count -or (Test-Path -LiteralPath (Join-Path $runtime 'flight-recordings')) -or
            (Get-Content -LiteralPath $discovery -Raw) -cne 'unchanged discovery') {
        throw 'Rejected flight recording or ordinary preflight created runtime, report, or launcher state.'
    }
    $regressionBlock = [regex]::Match($build, '(?ms)^\s*regressionClient \{.*?(?=^\s*server \{)').Value
    if ([regex]::Matches($build, 'StartFlightRecording').Count -ne 1 -or
            $regressionBlock -notmatch 'jvmArgument "-XX:StartFlightRecording=settings=\$\{settingsPath\},disk=true,dumponexit=true,filename=\$\{recordingsPath\}/client-%p\.jfr"' -or
            $regressionBlock -match 'mkdir|createDirector') {
        throw 'Flight recording must use one regression-client JVM arg and must not allocate directories in Gradle.'
    }
    $cases += 'flight-recording-rejections-before-state', 'flight-recording-regression-client-arg-only'

    $gradleRuntime = Join-Path $root 'gradle-profile'
    $otherRuntime = Join-Path $root 'other-profile'
    $recordings = Join-Path $gradleRuntime 'flight-recordings'
    $gradleManifest = Join-Path $gradleRuntime 'dev-client-disposable-runtime.json'
    $quarantine = Join-Path $gradleRuntime 'dev-client-disposable-runtime.quarantined'
    $null = New-Item -ItemType Directory -Path $gradleRuntime, $otherRuntime
    $null = New-Item -ItemType Directory -Path (Join-Path $root 'dir')
    Copy-Item -LiteralPath $settings -Destination (Join-Path $root 'dir/profile.jfc')
    foreach ($shape in 'missing-directory','valid','wrong-game-directory','wrong-manifest-path','wrong-id','wrong-world','inactive','quarantined','bad-settings-path') {
        $identity = [ordered]@{ id = 'profile-id'; path = $gradleRuntime; worldName = 'Profile world'; state = 'active' }
        $gameDirectory = $gradleRuntime
        $settingsArgument = $settings
        switch ($shape) {
            'valid' { $null = New-Item -ItemType Directory -Path $recordings }
            'wrong-game-directory' { $gameDirectory = $otherRuntime }
            'wrong-manifest-path' { $identity.path = $otherRuntime }
            'wrong-id' { $identity.id = 'other-id' }
            'wrong-world' { $identity.worldName = 'Other world' }
            'inactive' { $identity.state = 'quarantined' }
            'quarantined' { Set-Content -LiteralPath $quarantine -Value 'quarantined' }
            'bad-settings-path' { $settingsArgument = "$root/dir./profile.jfc" }
        }
        $identity | ConvertTo-Json | Set-Content -LiteralPath $gradleManifest -Encoding utf8
        $gradleLog = Join-Path $root "gradle-flight-$shape.log"
        $projectCache = Join-Path $root "gradle-project-cache-$shape"
        $gradleArgs = @('-jar',$gradleJar,'-p',$WorkspaceRoot,':workspace:help','--offline','--no-daemon','--console=plain',
            '--project-cache-dir',$projectCache,
            '-Pdev_client_minimal_runtime=true', "-Pdev_client_flight_recording_settings=$settingsArgument",
            "-Pdev_client_regression_game_directory=$gameDirectory", "-Pdev_client_disposable_runtime_directory=$gradleRuntime",
            '-Pdev_client_disposable_runtime_id=profile-id', '-Pdev_client_disposable_world_name=Profile world')
        $gradleExit = Invoke-IsolatedHarnessProcess $java $gradleArgs $gradleLog
        if ($shape -eq 'quarantined') { Remove-Item -LiteralPath $quarantine }
        if ($shape -eq 'valid') {
            if ($gradleExit -ne 0 -or @(Get-ChildItem -LiteralPath $recordings -Force).Count) { throw "Gradle failed valid profile configuration or wrote recording data: $gradleLog" }
        } elseif ($gradleExit -eq 0 -or (Get-Content -LiteralPath $gradleLog -Raw) -notmatch 'Flight recording requires') {
            throw "Gradle did not reject the requested $shape guard: $gradleLog"
        }
        if ($shape -eq 'missing-directory' -and (Test-Path -LiteralPath $recordings)) { throw 'Gradle created the missing flight-recordings directory.' }
    }
    $cases += 'flight-recording-gradle-ownership-guards'

    $launchHarness = Join-Path $root 'ownership-fallback'
    $null = New-Item -ItemType Directory -Force -Path "$launchHarness/scripts/dev-client"
    Copy-Item -LiteralPath $startScript -Destination "$launchHarness/scripts/dev-client/start-and-ready.ps1"
    @'
function Start-Process {
    param($FilePath, $ArgumentList, $WorkingDirectory, $WindowStyle, $PassThru, $RedirectStandardOutput, $RedirectStandardError)
    if ((Split-Path -Leaf (Split-Path -Parent $RedirectStandardOutput)) -eq 'launcher-logs') {
        $options = Join-Path (Split-Path -Parent (Split-Path -Parent $RedirectStandardOutput)) 'options.txt'
        Set-Content -LiteralPath (Join-Path (Split-Path -Parent $options) 'launch-attempted.txt') -Value 'attempted'
        if ((Get-Content -LiteralPath $options -Raw) -cne "version:5136`ntutorialStep:none`n") {
            throw 'Owned runtime was not seeded before client launch.'
        }
    }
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
    if ((Split-Path -Leaf (Split-Path -Parent $DiscoveryPath)) -eq 'occupied-options') {
        Set-Content -LiteralPath (Join-Path (Split-Path -Parent $DiscoveryPath) 'options.txt') -Value 'tutorialStep:movement' -NoNewline
    }
}
function New-ClientOwnership { param($Launcher) throw 'injected ownership construction failure' }
function Stop-OwnedClient {
    param($Ownership, $KeepClientOpen, $WaitForRegression)
    throw 'raw fallback must not construct ownership'
}
'@ | Set-Content -LiteralPath "$launchHarness/scripts/dev-client/client-lifecycle.ps1" -Encoding utf8
    $env:DCA_RAW_STOP_LOG = Join-Path $launchHarness 'raw-stop.log'
    $harnessDefaultRun = Join-Path $launchHarness 'workspace/run'
    $null = New-Item -ItemType Directory -Force -Path $harnessDefaultRun
    $harnessDefaultOptions = Join-Path $harnessDefaultRun 'options.txt'
    Set-Content -LiteralPath $harnessDefaultOptions -Value 'tutorialStep:movement' -NoNewline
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
    if (-not $fallbackRejected -or (Get-Content -LiteralPath $harnessDefaultOptions -Raw) -cne 'tutorialStep:movement') {
        throw 'Default startup did not preserve its options or handle the injected failure.'
    }
    Remove-Item Env:DCA_RAW_STOP_LOG -ErrorAction SilentlyContinue
    $cases += 'raw-ownership-fallback-stop'

    $env:DCA_RAW_STOP_LOG = Join-Path $launchHarness 'owned-raw-stop.log'
    $ownedRuntime = Join-Path $launchHarness 'owned-launch'
    $ownedFailure = $null
    try { & "$launchHarness/scripts/dev-client/start-and-ready.ps1" -WorkspaceRoot $launchHarness -DisposableRuntimeDirectory $ownedRuntime } catch { $ownedFailure = $_ }
    if ($null -eq $ownedFailure -or -not $ownedFailure.Exception.Data['ClientLifecycle'].rawLauncher -or
            (Get-Content -LiteralPath $harnessDefaultOptions -Raw) -cne 'tutorialStep:movement') {
        throw 'Owned launch did not seed only its own runtime before starting.'
    }
    $env:DCA_RAW_STOP_LOG = Join-Path $launchHarness 'occupied-raw-stop.log'
    $occupiedRuntime = Join-Path $launchHarness 'occupied-options'
    $occupiedFailure = $null
    try { & "$launchHarness/scripts/dev-client/start-and-ready.ps1" -WorkspaceRoot $launchHarness -DisposableRuntimeDirectory $occupiedRuntime } catch { $occupiedFailure = $_ }
    if ($null -eq $occupiedFailure -or (Test-Path -LiteralPath (Join-Path $occupiedRuntime 'launch-attempted.txt')) -or
            (Get-Content -LiteralPath (Join-Path $occupiedRuntime 'options.txt') -Raw) -cne 'tutorialStep:movement') {
        throw 'Owned launch did not fail closed when options already existed.'
    }
    Remove-Item Env:DCA_RAW_STOP_LOG -ErrorAction SilentlyContinue
    $cases += 'owned-launch-tutorial-seed-only'

    $cleanupHarness = Join-Path $root 'established-ownership'
    $null = New-Item -ItemType Directory -Force -Path "$cleanupHarness/scripts/dev-client"
    Copy-Item -LiteralPath $startScript -Destination "$cleanupHarness/scripts/dev-client/start-and-ready.ps1"
    @'
function Start-Process {
    param($FilePath, $ArgumentList, $WorkingDirectory, $WindowStyle, $PassThru, $RedirectStandardOutput, $RedirectStandardError)
    Set-Content -LiteralPath $RedirectStandardOutput -Value ($ArgumentList -join ' ') -NoNewline
    Set-Content -LiteralPath $RedirectStandardError -Value 'fixture stderr' -NoNewline
    [pscustomobject]@{ Id = 4244; StartTime = [datetime]::UtcNow; HasExited = $false }
}
function Assert-ClientLaunchAvailable {
    param($DiscoveryPath)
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
    $beforeRejectedLaunch = @(Get-ChildItem -LiteralPath $launcherTemp -Directory | ForEach-Object FullName)
    $rejected = $false
    try { & "$cleanupHarness/scripts/dev-client/start-and-ready.ps1" -WorkspaceRoot $cleanupHarness -TimeoutSeconds 0 -RecipeViewer rei } catch {
        $rejected = $_.Exception.Message -match 'REI is unsupported on Minecraft 26\.4'
    }
    if (-not $rejected -or (Test-Path -LiteralPath "$cleanupHarness/workspace") -or
            @(Get-ChildItem -LiteralPath $launcherTemp -Directory | Where-Object FullName -NotIn $beforeRejectedLaunch).Count) {
        throw 'Rejected ordinary REI selection attempted launch or created launcher state.'
    }
    $cases += 'unsupported-rei-ordinary-launch-rejected'

    foreach ($viewer in '', 'jei', 'none') {
        $before = @(Get-ChildItem -LiteralPath $launcherTemp -Directory | ForEach-Object FullName)
        $cleanupFailure = $null
        try {
            & "$cleanupHarness/scripts/dev-client/start-and-ready.ps1" -WorkspaceRoot $cleanupHarness -TimeoutSeconds 0 -RecipeViewer $viewer
        } catch { $cleanupFailure = $_ }
        $created = @(Get-ChildItem -LiteralPath $launcherTemp -Directory | Where-Object FullName -NotIn $before)
        if ($created.Count -ne 1) { throw 'Each ordinary launch must allocate its own launcher log directory.' }
        $stdout = Join-Path $created[0].FullName 'launcher.stdout.log'
        $stderr = Join-Path $created[0].FullName 'launcher.stderr.log'
        if ($null -eq $cleanupFailure -or $cleanupFailure.Exception.Message -notmatch 'Timed out waiting for dev-client automation bridge' -or
                -not $cleanupFailure.Exception.Message.Contains($stdout) -or -not $cleanupFailure.Exception.Message.Contains($stderr) -or
                $null -eq $cleanupFailure.Exception.Data['ClientLifecycle'] -or -not $cleanupFailure.Exception.Data['ClientLifecycle'].ok -or
                (Get-Content -LiteralPath $stderr -Raw) -cne 'fixture stderr') {
            throw 'Bridge readiness failure lost launcher logs or its established-owner cleanup lifecycle.'
        }
        $launchCommand = Get-Content -LiteralPath $stdout -Raw
        if (($viewer -and $launchCommand -notmatch "-Precipe_viewer=$viewer -Pdev_client_minimal_runtime=true") -or
                (-not $viewer -and $launchCommand -match '-Precipe_viewer=')) {
            throw "Ordinary startup changed recipe-viewer selection '$viewer'."
        }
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

    function Add-IsolatedFault {
        param([string]$Path, [string]$Anchor, [string]$Replacement)
        $source = [IO.File]::ReadAllText($Path)
        $pattern = (($Anchor -split '\r?\n') | ForEach-Object { [regex]::Escape($_) }) -join '\r?\n'
        $matches = [regex]::Matches($source, $pattern)
        if ($matches.Count -ne 1) { throw "Non-unique fixture boundary in $Path" }
        $match = $matches[0]
        [IO.File]::WriteAllText($Path, $source.Remove($match.Index, $match.Length).Insert($match.Index, $Replacement))
    }

    $publishIdentity = @'
function Publish-PrivateHarnessIdentity($Process, [string]$Path) {
    $null = $Process.Handle
    $identity = @{ id = [long]$Process.Id; startedUtcTicks = $Process.StartTime.ToUniversalTime().Ticks }
    [IO.File]::WriteAllText("$Path.pending", ($identity | ConvertTo-Json -Compress))
    [IO.File]::Move("$Path.pending", $Path)
    $clock = [Diagnostics.Stopwatch]::StartNew()
    while (-not [IO.File]::Exists("$Path.pinned") -and $clock.ElapsedMilliseconds -lt 10000) {
        Start-Sleep -Milliseconds 20
    }
    if (-not [IO.File]::Exists("$Path.pinned")) { throw 'Private fixture identity was not pinned.' }
}
'@

    foreach ($mode in 'missing-selection','blank-selection','empty-selection','multiple-selection','borrowed','occupied-initial',
            'partial-allocation','definite-prelaunch','start-attempt-nohandle','raw-tree','raw-launcher-only','success','startup-recovery',
            'receipt-write-failure','identity-mismatch','client-refuses-exit','occupied-final','rename-fault','failed-case') {
        $isolated = Join-Path $root $mode
        $scripts = Join-Path $isolated 'scripts/dev-client'
        $owned = Join-Path $isolated 'owned'
        $reports = Join-Path $isolated 'reports'
        $moved = "$owned.quarantined"
        $null = New-Item -ItemType Directory -Force -Path $scripts
        Copy-Item -LiteralPath $runnerScript, $startScript, "$PSScriptRoot/regression.ps1", "$PSScriptRoot/client-lifecycle.ps1" -Destination $scripts
        $isolatedRunner = Join-Path $scripts 'run-regression.ps1'
        $isolatedStart = Join-Path $scripts 'start-and-ready.ps1'
        $fixture = Join-Path $scripts 'lifecycle-client.ps1'
        Copy-Item -LiteralPath "$PSScriptRoot/test-fixtures/lifecycle-client.ps1" -Destination $fixture
        $anchor = '$PID | Set-Content -LiteralPath (Join-Path $Directory ''client.pid'')'
        Add-IsolatedFault $fixture $anchor ($publishIdentity + "`n" +
            'Publish-PrivateHarnessIdentity ([Diagnostics.Process]::GetCurrentProcess()) (Join-Path $Directory ''client.identity.json'')' + "`n" + $anchor)
        $bridge = switch ($mode) {
            { $_ -in 'startup-recovery','receipt-write-failure' } { 'invalid-startup' }
            { $_ -in 'raw-tree','raw-launcher-only' } { 'no-bridge' }
            'client-refuses-exit' { 'shutdown-failure' }
            'failed-case' { 'assertion' }
            default { 'success' }
        }
        @(
            "@set `"DCA_LIFECYCLE_ARTIFACT_DIRECTORY=$reports`""
            "@`"$PSHOME/pwsh.exe`" -NoProfile -File `"$fixture`" -Directory `"$isolated`" -Mode $bridge -RuntimeDirectory `"$owned`""
        ) |
            Set-Content -LiteralPath (Join-Path $isolated 'gradlew.bat') -Encoding ascii
        switch ($mode) {
            'partial-allocation' {
                $anchor = 'if ($null -ne $Allocation) { $Allocation.directoryCreated = $true }'
                Add-IsolatedFault $isolatedStart $anchor ($anchor + "`n    throw 'synthetic manifest-write boundary failure'")
            }
            'definite-prelaunch' {
                $anchor = 'Assert-ClientLaunchAvailable -DiscoveryPath $discoveryPath'
                Add-IsolatedFault $isolatedStart $anchor "throw 'synthetic prelaunch availability failure'"
            }
            'start-attempt-nohandle' {
                Add-IsolatedFault $isolatedStart '$launcher = Start-Process @startProcessParameters' "throw 'synthetic Start-Process failure'"
            }
            { $_ -in 'raw-tree','raw-launcher-only' } {
                $anchor = 'if ($QuarantineDisposableRuntime -or $ObserveWrapperReturn) { $null = $launcher.Handle }'
                Add-IsolatedFault $isolatedStart $anchor ($anchor + "`n" + @'
$clock = [Diagnostics.Stopwatch]::StartNew()
$childIdentity = Join-Path $WorkspaceRoot 'client.identity.json'
while (-not [IO.File]::Exists("$childIdentity.pinned") -and $clock.ElapsedMilliseconds -lt 5000) { Start-Sleep -Milliseconds 20 }
if (-not [IO.File]::Exists("$childIdentity.pinned")) { throw 'Raw fixture identity was not pinned' }
$privateChild = Get-PinnedHarnessProcess $childIdentity
$privateLauncher = Get-PinnedHarnessProcess (Join-Path $WorkspaceRoot 'launcher.identity.json')
if ($privateLauncher.Id -ne $launcher.Id -or $privateLauncher.StartTime.ToUniversalTime().Ticks -ne $launcher.StartTime.ToUniversalTime().Ticks) {
    throw 'Raw fixture launcher is not the original stamped process'
}
$privateLauncher.Dispose()
'@)
                $anchor = '$launcher.Kill($true)'
                $killTree = if ($mode -eq 'raw-tree') { '$true' } else { '$false' }
                Add-IsolatedFault $isolatedStart $anchor @"
Add-Content -LiteralPath (Join-Path `$WorkspaceRoot 'raw-observed.log') 'kill:$($mode -eq 'raw-tree')'
                `$launcher.Kill($killTree)
                Add-Content -LiteralPath (Join-Path `$WorkspaceRoot 'raw-observed.log') 'wait:5000'
"@
                $anchor = '$cleanup.ok = $cleanup.errors.Count -eq 0'
                Add-IsolatedFault $isolatedStart $anchor (@'
if (-not $launcher.HasExited) { throw 'Fixture launcher did not exit' }
$childExited = $privateChild.WaitForExit(1000)
Add-Content -LiteralPath (Join-Path $WorkspaceRoot 'raw-observed.log') "childExited:$childExited"
if (-not $childExited) {
    $privateChild.Kill($false)
    if (-not $privateChild.WaitForExit(5000)) { throw 'Private raw fixture child exit unconfirmed' }
}
'@ + "`n        " + $anchor)
            }
            { $_ -in 'startup-recovery','receipt-write-failure' } {
                Add-IsolatedFault $isolatedStart 'throw "Dev-client automation bridge does not support protocol version 1."' "throw 'synthetic original capability rejection password=synthetic-original'"
                $anchor = '$cleanup = & $stopOriginalQuarantineProcesses $client $launcher $ownership 10'
                Add-IsolatedFault $isolatedStart $anchor "throw 'synthetic startup cleanup boundary with http://fixture/token password=synthetic-secret'"
                if ($mode -eq 'receipt-write-failure') {
                    $anchor = '$file = [IO.File]::Open($Path, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)'
                    Add-IsolatedFault $isolatedRunner $anchor ('if ([IO.Path]::GetFileName($Path) -ceq ''startup-lifecycle.json'') { [IO.Directory]::CreateDirectory($Path) | Out-Null }' + "`n    " + $anchor)
                } else {
                    $anchor = 'try { $recovery = & $handoff.stopOriginal $handoff.client $handoff.launcher $handoff.ownership 10 }'
                    Add-IsolatedFault $isolatedRunner $anchor (@'
$durableStartup = Get-Content -LiteralPath (Join-Path $directory 'startup-lifecycle.json') -Raw | ConvertFrom-Json
$originalAllocation = Get-Content -LiteralPath (Join-Path $handoff.runtime.directory 'dev-client-disposable-runtime.json') -Raw | ConvertFrom-Json
if ($durableStartup.runtimePath -cne $originalAllocation.path -or $durableStartup.runtimeId -cne $originalAllocation.id -or
        $durableStartup.worldName -cne $originalAllocation.worldName -or $durableStartup.startupCause -cne 'bridge-capabilities' -or
        $durableStartup.initialCleanupCause -cne 'initial-stop-threw') { throw 'Startup receipt missing exact identity or distinct causes before recovery' }
'@ + "`n                        " + $anchor)
                }
            }
            'identity-mismatch' {
                $anchor = @'
            $validated = New-ClientOwnership $launcher
            Set-OwnedClientDiscovery -Ownership $validated -Discovery $discovery
'@
                Add-IsolatedFault $isolatedStart $anchor ($anchor + "`n            " + '$validated.processStartedAtUtc = [datetime]::UtcNow.AddDays(-1).ToString(''o'')')
            }
            'occupied-initial' {
                $null = New-Item -ItemType Directory -Path $moved
                [IO.File]::WriteAllText((Join-Path $moved 'existing.txt'), 'preserve')
            }
            'occupied-final' {
                $anchor = '$manifest = Read-MatchingAllocation'
                Add-IsolatedFault $isolatedRunner $anchor ('$null = New-Item -ItemType Directory -Path $Destination; [IO.File]::WriteAllText((Join-Path $Destination ''existing.txt''), ''preserve'')' + "`n    " + $anchor)
            }
            'rename-fault' {
                Add-IsolatedFault $isolatedRunner '[IO.Directory]::Move($Handoff.runtime.directory, $Destination)' "throw 'synthetic exclusive rename boundary failure'"
            }
        }
        if ($mode -ne 'start-attempt-nohandle') {
            $anchor = '$launcher = Start-Process @startProcessParameters'
            $pinFunction = 'function Get-PinnedHarnessProcess {' + "`n" + ${function:Get-PinnedHarnessProcess}.ToString() + "`n}"
            Add-IsolatedFault $isolatedStart $anchor ($publishIdentity + "`n" + $pinFunction + "`n" + $anchor + "`n" +
                'Publish-PrivateHarnessIdentity $launcher (Join-Path $WorkspaceRoot ''launcher.identity.json'')')
        }
        if ($mode -in 'success','failed-case','occupied-final','rename-fault') {
            $anchor = @'
    $null = Read-MatchingAllocation
    $normalExit = $StopProof -cne 'start-not-attempted'
'@
            Add-IsolatedFault $isolatedRunner $anchor (@'
if (-not (Test-QuarantineOwner $Handoff -Exited)) { throw 'Original handles did not stop before mutation' }
if (Test-Path -LiteralPath (Join-Path $Handoff.runtime.directory 'dev-client-disposable-runtime.quarantined')) { throw 'Runtime was disabled before stop proof' }
Get-ChildItem -LiteralPath $Directory -Recurse -File | Where-Object Name -In 'proof-first.json','proof-first.junit.xml' |
    Get-FileHash | Select-Object Path, Hash | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $Directory 'fixture-producer-hashes.json')
'@ + "`n" + $anchor)
        }

        $selection = switch ($mode) {
            'blank-selection' { '{"proof-first":[" "]}' }
            'empty-selection' { '{"proof-first":[]}' }
            'multiple-selection' { '{"proof-first":["one","two"]}' }
            default { '{"proof-first":["one"]}' }
        }
        $arguments = @('-NoProfile','-File',$isolatedRunner,'-WorkspaceRoot',$isolated,'-RegressionSuite','proof-first',
            '-DisposableRuntimeDirectory',$owned,'-QuarantineDisposableRuntime','-ArtifactDirectory',$reports,
            '-CandidateIdentity','candidate-proof','-RuntimeBuildIdentity','runtime-proof','-TimeoutSeconds','5')
        if ($mode -ne 'missing-selection') { $arguments += @('-RegressionSelection',$selection) }
        if ($mode -eq 'borrowed') { $arguments += @('-BaseUrl','') }
        $private = @{ directory = $isolated; mode = $mode; handles = @{}
            expectsStart = $mode -notin 'missing-selection','blank-selection','empty-selection','multiple-selection','borrowed',
                'occupied-initial','partial-allocation','definite-prelaunch','start-attempt-nohandle' }
        $exitCode = Invoke-IsolatedHarnessProcess "$PSHOME/pwsh.exe" $arguments (Join-Path $isolated 'controller.log') $private
            if (($exitCode -eq 0) -ne ($mode -eq 'success')) { throw "${mode}: wrong runner exit status ($exitCode)." }
            if ($mode -in 'missing-selection','blank-selection','empty-selection','multiple-selection','borrowed','occupied-initial') {
                if ((Test-Path -LiteralPath $owned) -or (Test-Path -LiteralPath $reports) -or (Test-Path -LiteralPath "$isolated/client.pid")) {
                    throw "${mode}: rejected invocation touched state."
                }
                if ($mode -eq 'occupied-initial' -and [IO.File]::ReadAllText("$moved/existing.txt") -cne 'preserve') { throw 'Occupied destination was modified.' }
                $cases += $mode
                continue
            }
            $proofDir = @(Get-ChildItem -LiteralPath $reports -Directory)
            if ($proofDir.Count -ne 1) { throw "${mode}: expected one external artifact directory." }
            $receipt = $proofDir[0].FullName
            $requests = if (Test-Path -LiteralPath "$isolated/requests.jsonl") {
                @(Get-Content -LiteralPath "$isolated/requests.jsonl" | ForEach-Object { ConvertFrom-Json $_ })
            }
            $shouldMove = $mode -in 'definite-prelaunch','success','startup-recovery','failed-case'
            if ((Test-Path -LiteralPath "$receipt/quarantine-complete.json") -ne $shouldMove -or
                    (Test-Path -LiteralPath $owned) -eq $shouldMove) { throw "${mode}: wrong quarantine disposition." }
            if ($shouldMove -or $mode -eq 'rename-fault') {
                $terminal = if ($shouldMove) { $moved } else { $owned }
                $manifest = Get-Content -LiteralPath "$terminal/dev-client-disposable-runtime.json" -Raw | ConvertFrom-Json
                if (-not (Test-Path -LiteralPath "$terminal/dev-client-disposable-runtime.quarantined") -or
                        $manifest.state -cne 'quarantined' -or $manifest.path -cne $owned -or
                         -not (Test-Path -LiteralPath "$receipt/quarantine-intent.json")) { throw "${mode}: missing original allocation or pre-move evidence." }
            } elseif (Test-Path -LiteralPath "$owned/dev-client-disposable-runtime.quarantined") {
                throw "${mode}: unproven runtime was disabled."
            }
            if ($mode -in 'success','failed-case','occupied-final','rename-fault','client-refuses-exit') {
                $native = @($requests | Where-Object path -CEQ '/regression/run')
                if ($native.Count -ne 1 -or $native[0].suiteId -cne 'proof-first' -or -not $native[0].ownershipBeforeCase) { throw "${mode}: wrong request or missing pre-case ownership." }
                if (@($requests | Where-Object path -CEQ '/client/stop').Count -ne 1) { throw "${mode}: expected one actual stop request." }
                $shutdown = Get-Content -LiteralPath "$receipt/client-lifecycle.json" -Raw | ConvertFrom-Json
                if ($shutdown.forced -ne ($mode -eq 'client-refuses-exit') -or $shutdown.ok -eq ($mode -eq 'client-refuses-exit')) {
                    throw "${mode}: forced stop or shutdown outcome did not match."
                }
                $json = @(Get-ChildItem -LiteralPath $receipt -Recurse -File -Filter 'proof-first.json')
                $junit = @(Get-ChildItem -LiteralPath $receipt -Recurse -File -Filter 'proof-first.junit.xml')
                if ($json.Count -ne 1 -or $junit.Count -ne 1) { throw "${mode}: native producer did not emit JSON and JUnit." }
                $suite = Get-Content -LiteralPath $json[0].FullName -Raw | ConvertFrom-Json
                [xml]$xml = Get-Content -LiteralPath $junit[0].FullName -Raw
                $expected = if ($mode -eq 'failed-case') { 'failed' } else { 'passed' }
                if ($suite.suiteId -cne 'proof-first' -or $suite.outcome -cne $expected -or
                        $suite.accounting.selected -ne 1 -or $suite.accounting.attempted -ne 1 -or
                        @($suite.selection.testIds).Count -ne 1 -or $suite.selection.testIds[0] -cne 'one' -or
                        $suite.results.Count -ne 1 -or $suite.results[0].testId -cne 'one' -or
                        $suite.bindings.candidateIdentity -cne 'candidate-proof' -or $suite.bindings.runtimeBuildIdentity -cne 'runtime-proof' -or
                        @($xml.SelectNodes('//testcase')).Count -ne 1 -or
                         @($xml.SelectNodes('//failure')).Count -ne [int]($mode -eq 'failed-case')) { throw "${mode}: altered native accounting, bindings or JUnit." }
                if ($mode -ne 'client-refuses-exit') {
                    $preMove = @(Get-Content -LiteralPath "$receipt/fixture-producer-hashes.json" -Raw | ConvertFrom-Json)
                    if ($preMove.Count -ne 2 -or @($preMove | Where-Object { (Get-FileHash -LiteralPath $_.Path).Hash -cne $_.Hash }).Count) {
                        throw "${mode}: native producer bytes changed during disposition."
                    }
                    $intent = Get-Content -LiteralPath "$receipt/quarantine-intent.json" -Raw | ConvertFrom-Json
                    if ($intent.stopProof -cne 'original-handles-normal-exit' -or $intent.client.id -le 0 -or
                            $intent.launcher.id -le 0 -or $intent.client.exitCode -ne 0 -or $intent.launcher.exitCode -ne 0) {
                        throw "${mode}: durable intent does not bind both original zero-exit handles."
                    }
                }
            }
            if ($mode -in 'raw-tree','raw-launcher-only') {
                $tree = $mode -eq 'raw-tree'
                if ((Get-Content -LiteralPath "$isolated/raw-observed.log") -join ',' -cne "kill:$tree,wait:5000,childExited:$tree") {
                    throw "${mode}: missing raw call order, exact launcher exit, or separate child survival evidence."
                }
            }
            if ($mode -in 'startup-recovery','receipt-write-failure','partial-allocation','definite-prelaunch','start-attempt-nohandle','identity-mismatch','raw-tree','raw-launcher-only') {
                if (@($requests | Where-Object path -CEQ '/regression/run').Count) { throw "${mode}: startup failure ran a case." }
                if ($mode -eq 'receipt-write-failure') {
                    if (-not [IO.Directory]::Exists("$receipt/startup-lifecycle.json")) { throw 'Receipt write fault did not reach its filesystem boundary.' }
                    if (Test-Path -LiteralPath "$receipt/startup-recovery.json") { throw 'Recovery ran despite receipt write failure.' }
                    if (@($requests | Where-Object path -CEQ '/client/stop').Count) { throw 'Receipt write failure allowed controller stop.' }
                } else {
                    $startup = Get-Content -LiteralPath "$receipt/startup-lifecycle.json" -Raw
                    if ($startup -match 'http|synthetic-secret|synthetic-original|password=') { throw 'Startup receipt copied unsanitized fields.' }
                    $startup = $startup | ConvertFrom-Json
                    if (-not $startup.startupFailed -or
                            $startup.manifestComplete -eq ($mode -eq 'partial-allocation') -or
                            $startup.startAttempted -eq ($mode -in 'partial-allocation','definite-prelaunch')) { throw "${mode}: incorrect allocation or launch phase." }
                    if ($mode -eq 'startup-recovery') {
                        $recovery = Get-Content -LiteralPath "$receipt/startup-recovery.json" -Raw | ConvertFrom-Json
                        if ($startup.runtimePath -cne $manifest.path -or $startup.runtimeId -cne $manifest.id -or $startup.worldName -cne $manifest.worldName -or
                                $startup.startupCause -cne 'bridge-capabilities' -or $startup.initialCleanupCause -cne 'initial-stop-threw' -or
                                $startup.initialCleanupOk -or $startup.initialCleanupErrorCount -ne 1 -or -not $recovery.ok -or $recovery.forced -or
                                @($requests | Where-Object path -CEQ '/client/stop').Count -ne 1) { throw 'Initial cleanup failure and normal recovery were not separately proven.' }
                    }
                }
            }
            if ($mode -eq 'occupied-final' -and [IO.File]::ReadAllText("$moved/existing.txt") -cne 'preserve') { throw 'Occupied destination was overwritten.' }
            $cases += $mode
    }

    [pscustomobject]@{ ok = $true; cases = $cases; artifacts = $root }
} finally {
    $env:TEMP = $originalTemp
}
