param(
    [string]$WorkspaceRoot = (Resolve-Path "$PSScriptRoot\..\..").Path,
    [ValidateSet("neoforge", "fabric")]
    [string]$Loader = "neoforge",
    [string]$WorldName = "Dev Client Automation Void Platform",
    [int]$TimeoutSeconds = 300,
    [switch]$ShowLauncherWindow,
    [bool]$LoadWorld = $true,
    # Controls the launcher console, not the client lifetime.
    [switch]$CloseOnExit,
    [switch]$KeepClientOpen,
    [switch]$SkipRecipeViewerReady,
    [switch]$MinimalRuntime,
    [switch]$PreflightOnly,
    [ValidateSet("", "emi", "jei", "rei", "none")]
    [string]$RecipeViewer = "",
    [string]$DisposableRuntimeDirectory,
    [switch]$CraftingTweaksRuntime,
    [switch]$CuriosRuntime,
    [string]$FlightRecordingSettings,
    # Internal handoff for the maintained one-case runner. This script never moves a runtime.
    [switch]$QuarantineDisposableRuntime,
    [switch]$ObserveWrapperReturn,
    [switch]$Peer
)

$ErrorActionPreference = "Stop"
if ($RecipeViewer -eq 'emi') {
    throw 'EMI is unsupported on Minecraft 26.4: the pinned EMI build fails during mixin startup. Use jei or none.'
}
if ($RecipeViewer -eq 'rei') {
    throw 'REI is unsupported on Minecraft 26.4: the pinned REI build calls the removed Mth.clamp(double, double, double) during screen initialization. Use jei or none.'
}
if ($CraftingTweaksRuntime -and ([string]::IsNullOrWhiteSpace($DisposableRuntimeDirectory) -or
        $Loader -ne 'neoforge' -or -not $MinimalRuntime -or $KeepClientOpen -or $PreflightOnly -or
        $env:DEV_CLIENT_VALIDATION_RUN_DIRECTORY -or $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT)) {
    throw 'CraftingTweaksRuntime requires a disposable owned shared regression launch.'
}
if ($CuriosRuntime -and ($Loader -ne 'neoforge' -or -not $MinimalRuntime -or -not $SkipRecipeViewerReady -or
        -not $CloseOnExit -or -not $LoadWorld -or $PreflightOnly -or $KeepClientOpen -or $RecipeViewer -or
        $PSBoundParameters.ContainsKey('CraftingTweaksRuntime') -or $PSBoundParameters.ContainsKey('FlightRecordingSettings') -or
        $env:DEV_CLIENT_VALIDATION_RUN_DIRECTORY -or $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT -or
        -not [IO.Path]::IsPathFullyQualified($DisposableRuntimeDirectory) -or (Test-Path -LiteralPath $DisposableRuntimeDirectory))) {
    throw 'CuriosRuntime requires a fresh owned minimal NeoForge regression launch with world loading and CloseOnExit.'
}
. "$PSScriptRoot\client-lifecycle.ps1"
if ($Peer -and ($LoadWorld -or -not $DisposableRuntimeDirectory)) {
    throw 'A regression peer requires an unloaded, disposable client.'
}

if ($ObserveWrapperReturn) {
    foreach ($option in 'WorldName','RecipeViewer','CuriosRuntime','FlightRecordingSettings','QuarantineDisposableRuntime','ShowLauncherWindow','KeepClientOpen','PreflightOnly') {
        if ($PSBoundParameters.ContainsKey($option) -and ($option -cne 'KeepClientOpen' -or $KeepClientOpen)) {
            throw 'ObserveWrapperReturn does not accept launcher overrides.'
        }
    }
    if ($Loader -cne 'neoforge' -or -not $MinimalRuntime -or -not $CraftingTweaksRuntime -or
            -not $SkipRecipeViewerReady -or -not $CloseOnExit -or -not $LoadWorld -or
            $env:DEV_CLIENT_VALIDATION_RUN_DIRECTORY -or $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT -or $env:GRADLE_EXIT_CONSOLE) {
        throw 'ObserveWrapperReturn requires the owned minimal Crafting Tweaks launch without overrides.'
    }
    if ($env:JAVA_OPTS -or $env:GRADLE_OPTS -or $env:JAVA_TOOL_OPTIONS -or $env:JDK_JAVA_OPTIONS -or $env:_JAVA_OPTIONS) {
        throw 'ObserveWrapperReturn does not accept JVM or Gradle environment overrides.'
    }
    foreach ($path in $WorkspaceRoot, $DisposableRuntimeDirectory, $PSHOME, $env:JAVA_HOME,
            $env:TEMP, $env:TMP, ([Environment]::GetFolderPath('Windows'))) {
        Assert-WrapperReturnPath $path
    }
    if ($env:GRADLE_USER_HOME) { Assert-WrapperReturnPath $env:GRADLE_USER_HOME }
    if (-not [IO.Directory]::Exists($WorkspaceRoot) -or
            -not [IO.Directory]::Exists([IO.Path]::GetDirectoryName($DisposableRuntimeDirectory)) -or
            (Test-Path -LiteralPath $DisposableRuntimeDirectory)) {
        throw 'ObserveWrapperReturn requires an existing workspace and a fresh runtime with an existing parent.'
    }
    Assert-WrapperReturnPath (Join-Path $DisposableRuntimeDirectory 'launcher-logs/wrapper-return.cmd')
}

function Initialize-DisposableRuntime {
    param([Parameter(Mandatory = $true)] [string]$Path, [Parameter(Mandatory = $true)] [string]$RequestedWorldName, [object]$Allocation)

    if (-not [System.IO.Path]::IsPathFullyQualified($Path)) {
        throw 'DisposableRuntimeDirectory must be an absolute path.'
    }
    $runtimeDirectory = [System.IO.Path]::GetFullPath($Path)
    if (Test-Path -LiteralPath $runtimeDirectory) {
        throw "DisposableRuntimeDirectory must not already exist: $runtimeDirectory"
    }
    $runtimeId = [guid]::NewGuid().ToString()
    $worldName = "$RequestedWorldName $runtimeId"
    if ($null -ne $Allocation) {
        $Allocation.path = $runtimeDirectory
        $Allocation.id = $runtimeId
        $Allocation.worldName = $worldName
    }
    $parent = [System.IO.Path]::GetDirectoryName($runtimeDirectory)
    if ([string]::IsNullOrWhiteSpace($parent)) {
        throw "DisposableRuntimeDirectory has no parent directory: $runtimeDirectory"
    }
    $null = New-Item -ItemType Directory -Path $runtimeDirectory -ErrorAction Stop
    if ($null -ne $Allocation) { $Allocation.directoryCreated = $true }
    [ordered]@{
        id = $runtimeId
        path = $runtimeDirectory
        worldName = $worldName
        state = 'active'
    } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runtimeDirectory 'dev-client-disposable-runtime.json') -Encoding utf8 -NoNewline
    if ($null -ne $Allocation) { $Allocation.manifestComplete = $true }
    return [pscustomobject]@{ directory = $runtimeDirectory; id = $runtimeId; worldName = $worldName }
}

$validationDirectory = $env:DEV_CLIENT_VALIDATION_RUN_DIRECTORY
$validationInit = $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT
$recordFlight = $PSBoundParameters.ContainsKey('FlightRecordingSettings')
if ($recordFlight) {
    if ($Loader -ne 'neoforge' -or -not $MinimalRuntime -or -not $SkipRecipeViewerReady -or -not $CloseOnExit -or
            -not $LoadWorld -or $PreflightOnly -or $KeepClientOpen -or $RecipeViewer -or $validationDirectory -or $validationInit) {
        throw 'FlightRecordingSettings requires a fresh owned minimal NeoForge regression launch with world loading.'
    }
    foreach ($path in $FlightRecordingSettings, $DisposableRuntimeDirectory) {
        if ($path -notmatch '\A[A-Za-z]:[\\/][A-Za-z0-9._-]+(?:[\\/][A-Za-z0-9._-]+)*\z' -or
                @($path.Substring(3) -split '[\\/]' | Where-Object { $_.EndsWith('.') -or $_ -match '\A(?:CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9])(?:\.|\z)' }).Count) {
            throw 'Flight recording requires an unambiguous drive-local ASCII settings and runtime path.'
        }
    }
    $FlightRecordingSettings = [IO.Path]::GetFullPath($FlightRecordingSettings)
    $DisposableRuntimeDirectory = [IO.Path]::GetFullPath($DisposableRuntimeDirectory)
    if ([IO.Path]::GetExtension($FlightRecordingSettings) -ne '.jfc' -or -not [IO.File]::Exists($FlightRecordingSettings) -or
            -not [IO.Directory]::Exists([IO.Path]::GetDirectoryName($DisposableRuntimeDirectory)) -or
            (Test-Path -LiteralPath $DisposableRuntimeDirectory)) {
        throw 'Flight recording requires an existing .jfc file and a new runtime with an existing parent.'
    }
}
if ([bool]$validationDirectory -ne [bool]$validationInit) { throw 'Validation runtime directory and init script must be supplied together.' }
if ($validationDirectory -and (-not (Test-Path -LiteralPath $validationDirectory -PathType Container) -or
        -not (Test-Path -LiteralPath $validationInit -PathType Leaf))) { throw 'Validation runtime directory or init script is unavailable.' }
if ($validationDirectory -and $DisposableRuntimeDirectory) { throw 'Validation and disposable runtime directories cannot both own the client.' }
if ($QuarantineDisposableRuntime -and ($Loader -ne 'neoforge' -or -not $MinimalRuntime -or
        -not $SkipRecipeViewerReady -or -not $CloseOnExit -or -not $LoadWorld -or
        $PreflightOnly -or $KeepClientOpen -or $PSBoundParameters.ContainsKey('RecipeViewer') -or $PSBoundParameters.ContainsKey('WorldName') -or
        $PSBoundParameters.ContainsKey('CraftingTweaksRuntime') -or $PSBoundParameters.ContainsKey('CuriosRuntime') -or
        $recordFlight -or $validationDirectory -or $validationInit -or
        [string]::IsNullOrWhiteSpace($DisposableRuntimeDirectory) -or
        -not [IO.Path]::IsPathFullyQualified($DisposableRuntimeDirectory))) {
    throw 'QuarantineDisposableRuntime requires a fresh owned minimal NeoForge regression launch.'
}
$runtime = $null
$launcher = $null
$ownership = $null
$client = $null
$candidate = $null
$established = $false
$startAttempted = $false
$allocation = if ($QuarantineDisposableRuntime) {
    [pscustomobject]@{ path = $null; id = $null; worldName = $null; directoryCreated = $false; manifestComplete = $false }
}
$startupStage = 'allocation'
# Called only with the handles and endpoint captured at successful ownership validation.
$stopOriginalQuarantineProcesses = {
    param($originalClient, $originalLauncher, $originalOwner, [int]$timeoutSeconds)
    $result = [pscustomobject]@{ ok = $false; forced = $false; cause = 'stop-identity-unproven' }
    try {
        if ($originalClient.HasExited -or $originalLauncher.HasExited -or
                $originalClient.Id -ne $originalOwner.processId -or $originalLauncher.Id -ne $originalOwner.launcherProcessId -or
                $originalClient.StartTime.ToUniversalTime().Ticks -ne ([datetime]$originalOwner.processStartedAtUtc).ToUniversalTime().Ticks -or
                $originalLauncher.StartTime.ToUniversalTime().Ticks -ne ([datetime]$originalOwner.launcherStartedAtUtc).ToUniversalTime().Ticks) {
            return $result
        }
    } catch { return $result }

    $result.cause = 'stop-request-failed'
    try {
        $stop = Invoke-RestMethod -Method Post -Uri "$($originalOwner.baseUrl)/client/stop" -ContentType 'application/json' -Body '{}' -TimeoutSec 10
        if ($stop.ok -is [bool] -and $stop.ok -and $stop.stopping -is [bool] -and $stop.stopping) {
            $result.cause = 'stop-normal-exit-unproven'
            $elapsed = [Diagnostics.Stopwatch]::StartNew()
            $remaining = $timeoutSeconds * 1000
            $clientExited = $originalClient.WaitForExit($remaining)
            $remaining = [int][math]::Max(0, $timeoutSeconds * 1000 - $elapsed.ElapsedMilliseconds)
            $launcherExited = $originalLauncher.WaitForExit($remaining)
            if ($clientExited -and $launcherExited -and $originalClient.ExitCode -eq 0 -and $originalLauncher.ExitCode -eq 0) {
                $result.ok = $true
                $result.cause = 'stop-normal-exit'
                return $result
            }
        } else { $result.cause = 'stop-not-acknowledged' }
    } catch { }
    # Best-effort cleanup of only the pinned handles. It can never qualify a move.
    foreach ($process in $originalLauncher, $originalClient) {
        try {
            if (-not $process.HasExited) {
                $result.forced = $true
                $process.Kill($true)
                $null = $process.WaitForExit(5000)
            }
        } catch { $result.cause = 'stop-fallback-failed' }
    }
    return $result
}
$enteredLaunch = $false
try {
$runtime = if ([string]::IsNullOrWhiteSpace($DisposableRuntimeDirectory)) {
    [pscustomobject]@{ directory = (Join-Path $WorkspaceRoot 'workspace\run'); id = $null; worldName = $WorldName }
} else {
    if ($QuarantineDisposableRuntime) {
        Initialize-DisposableRuntime -Path $DisposableRuntimeDirectory -RequestedWorldName $WorldName -Allocation $allocation
    } else {
        Initialize-DisposableRuntime -Path $DisposableRuntimeDirectory -RequestedWorldName $WorldName
    }
}
$discoveryPath = if ($validationDirectory) { Join-Path $validationDirectory 'dev-client-automation.json' } else { Join-Path $runtime.directory 'dev-client-automation.json' }
$startupStage = 'launch-preparation'
if ($Loader -eq 'fabric') { throw 'Fabric dev-client launching is not configured in this workspace yet.' }
Assert-ClientLaunchAvailable -DiscoveryPath $discoveryPath
if ($validationDirectory) { Assert-ClientLaunchAvailable -DiscoveryPath (Join-Path $WorkspaceRoot 'workspace/run/dev-client-automation.json') }
if ($PreflightOnly) { return [pscustomobject]@{ ok = $true; discoveryPath = $discoveryPath; launched = $false } }
if ($CuriosRuntime) {
    $config = Join-Path $runtime.directory 'config'
    $null = New-Item -ItemType Directory -Path $config -ErrorAction Stop
    $seed = [Text.Encoding]::ASCII.GetBytes('slots = ["id=back;size=1", "id=necklace;size=1", "id=belt;size=1", "id=body;size=1"]' + "`n")
    $file = [IO.File]::Open((Join-Path $config 'curios-local.toml'), [IO.FileMode]::CreateNew, [IO.FileAccess]::Write)
    try { $file.Write($seed, 0, $seed.Length) } finally { $file.Dispose() }
}
if ($recordFlight) {
    $null = New-Item -ItemType Directory -Path (Join-Path $runtime.directory 'flight-recordings')
}
if ($runtime.id) {
    # Vanilla 26.4 options format. First-run movement hints can cover GUI fixtures.
    $optionsPath = Join-Path $runtime.directory 'options.txt'
    $optionsSeed = [System.Text.Encoding]::ASCII.GetBytes("version:5136`ntutorialStep:none`n")
    $optionsFile = [System.IO.File]::Open($optionsPath, [System.IO.FileMode]::CreateNew, [System.IO.FileAccess]::Write)
    try { $optionsFile.Write($optionsSeed, 0, $optionsSeed.Length) } finally { $optionsFile.Dispose() }
}
$deadline = (Get-Date).AddSeconds($TimeoutSeconds)

if (Test-Path $discoveryPath) {
    Remove-Item -LiteralPath $discoveryPath -Force
}

$gradleCommand = switch ($Loader) {
    "neoforge" { "gradlew.bat :workspace:runRegressionClient --no-daemon" }
    "fabric" { throw "Fabric dev-client launching is not configured in this workspace yet." }
}
if (-not [string]::IsNullOrWhiteSpace($RecipeViewer)) {
    $gradleCommand = "$gradleCommand -Precipe_viewer=$RecipeViewer -Pdev_client_minimal_runtime=true"
} elseif ($MinimalRuntime) {
    $gradleCommand = "$gradleCommand -Pdev_client_minimal_runtime=true"
}
$craftingTweaksProperty = if ($CraftingTweaksRuntime) { 'true' } else { 'false' }
$gradleCommand = "$gradleCommand -Pdev_client_crafting_tweaks_runtime=$craftingTweaksProperty"
$curiosProperty = if ($CuriosRuntime) { 'true' } else { 'false' }
$gradleCommand = "$gradleCommand -Pdev_client_curios_runtime=$curiosProperty"
if ($recordFlight) { $gradleCommand = "$gradleCommand -Pdev_client_flight_recording_settings=$FlightRecordingSettings" }
if ($validationDirectory) { $gradleCommand = "$gradleCommand -I `"$validationInit`"" }
if ($runtime.id) {
    $gradleCommand = "$gradleCommand -Pdev_client_regression_game_directory=`"$($runtime.directory)`" -Pdev_client_disposable_runtime_directory=`"$($runtime.directory)`" -Pdev_client_disposable_runtime_id=$($runtime.id) -Pdev_client_disposable_world_name=`"$($runtime.worldName)`""
}
if ($Peer) { $gradleCommand = "$gradleCommand -Pdev_client_regression_peer=true" }

$cmdMode = if ($CloseOnExit) { '/c' } else { '/k' }
$launcherWindowStyle = if ($ShowLauncherWindow) { 'Normal' } else { 'Minimized' }
$launcher = $null
$ownership = $null
$startProcessParameters = @{
    FilePath = 'cmd.exe'
    ArgumentList = $cmdMode, "cd /d `"$WorkspaceRoot`" && $gradleCommand"
    WorkingDirectory = $WorkspaceRoot
    WindowStyle = $launcherWindowStyle
    PassThru = $true
}
if ($QuarantineDisposableRuntime -or $ObserveWrapperReturn) {
    # Override inherited entries in the child, not in this PowerShell process.
    # Only the required process/platform paths are carried across the boundary.
    $cleanEnvironment = @{}
    foreach ($name in [Environment]::GetEnvironmentVariables().Keys) { $cleanEnvironment[[string]$name] = $null }
    $windows = [Environment]::GetFolderPath('Windows')
    $cleanEnvironment.SystemRoot = $windows
    $cleanEnvironment.WINDIR = $windows
    $cleanEnvironment.ComSpec = Join-Path $windows 'System32/cmd.exe'
    $cleanEnvironment.PATH = "$PSHOME;$env:JAVA_HOME\bin;$windows\System32"
    foreach ($name in 'JAVA_HOME','GRADLE_USER_HOME','TEMP','TMP') {
        $cleanEnvironment[$name] = [Environment]::GetEnvironmentVariable($name)
    }
    $startProcessParameters.FilePath = $cleanEnvironment.ComSpec
    $startProcessParameters.Environment = $cleanEnvironment
}
$launcherLogDirectory = if ($runtime.id) {
    Join-Path $runtime.directory 'launcher-logs'
} else {
    Join-Path ([System.IO.Path]::GetFullPath($env:TEMP)) ("dev-client-launcher-" + [guid]::NewGuid().ToString('N'))
}
if ($runtime.id) {
    $null = New-Item -ItemType Directory -Path $launcherLogDirectory -Force
} else {
    $null = New-Item -ItemType Directory -Path $launcherLogDirectory
}
$startProcessParameters.RedirectStandardOutput = Join-Path $launcherLogDirectory 'launcher.stdout.log'
$startProcessParameters.RedirectStandardError = Join-Path $launcherLogDirectory 'launcher.stderr.log'
if ($ObserveWrapperReturn) {
    $wrapper = Join-Path $launcherLogDirectory 'wrapper-return.cmd'
    $marker = Join-Path $launcherLogDirectory 'wrapper-return.txt'
    $batch = @(
        '@echo off'
        'setlocal DisableDelayedExpansion'
        'set "ERRORLEVEL="'
        'call ".\gradlew.bat" %*'
        'set "wrapperCode=%ERRORLEVEL%"'
        '> "%~dp0wrapper-return.txt" echo wrapper-return %wrapperCode%'
        'exit /b %wrapperCode%'
    )
    $file = [IO.File]::Open($wrapper, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write)
    $bytes = [Text.Encoding]::ASCII.GetBytes(($batch -join "`r`n") + "`r`n")
    try { $file.Write($bytes, 0, $bytes.Length) }
    finally { $file.Dispose() }
    $tail = $gradleCommand.Substring('gradlew.bat '.Length)
    $startProcessParameters.ArgumentList = '/d /v:off /s /c ""' + $wrapper + '" ' + $tail + '"'
    $observationStarted = [Diagnostics.Stopwatch]::GetTimestamp()
}

function Get-BridgeDiscovery {
    if (-not (Test-Path $discoveryPath)) {
        return $null
    }
    try {
        return Get-Content $discoveryPath -Raw | ConvertFrom-Json
    } catch {
        return $null
    }
}

function Invoke-BridgeJson {
    param(
        [Parameter(Mandatory = $true)] [string]$Method,
        [Parameter(Mandatory = $true)] [string]$Path,
        [object]$Body = $null
    )

    if (-not $ownership.baseUrl) { throw 'Owned bridge discovery is not available yet.' }
    $uri = "$($ownership.baseUrl)$Path"
    if ($null -eq $Body) {
        return Invoke-RestMethod -Method $Method -Uri $uri -TimeoutSec 10
    }
    return Invoke-RestMethod -Method $Method -Uri $uri -ContentType 'application/json' -Body ($Body | ConvertTo-Json -Compress) -TimeoutSec $TimeoutSeconds
}

if ($QuarantineDisposableRuntime) { $startAttempted = $true }
$startupStage = 'process-start'
$enteredLaunch = $true
$launcher = Start-Process @startProcessParameters
if ($QuarantineDisposableRuntime -or $ObserveWrapperReturn) { $null = $launcher.Handle }
$ownership = New-ClientOwnership $launcher
$startupStage = 'bridge-discovery'
$ready = $false
do {
    Start-Sleep -Seconds 2
    try {
        $discovery = Get-BridgeDiscovery
        if ($null -eq $discovery) { continue }
        if ($ObserveWrapperReturn) {
            if (-not $established) {
                $candidate = Get-Process -Id $discovery.processId -ErrorAction Stop
                $null = $candidate.Handle
                $ticks = $candidate.StartTime.ToUniversalTime().Ticks
                $validated = [pscustomobject]($ownership.PSObject.Copy())
                Set-OwnedClientDiscovery -Ownership $validated -Discovery $discovery -OriginalClient $candidate
                if ($launcher.HasExited -or $candidate.HasExited -or $candidate.Id -ne $validated.processId -or
                        $ticks -ne ([datetime]$validated.processStartedAtUtc).ToUniversalTime().Ticks -or
                        $launcher.Id -ne $validated.launcherProcessId -or
                        $launcher.StartTime.ToUniversalTime().Ticks -ne ([datetime]$validated.launcherStartedAtUtc).ToUniversalTime().Ticks) {
                    throw 'Wrapper return observation could not retain both original process identities.'
                }
                $client = $candidate
                $ownership = $validated
                $established = $true
            }
        } elseif (-not $QuarantineDisposableRuntime) {
            Set-OwnedClientDiscovery -Ownership $ownership -Discovery $discovery
        } elseif (-not $established) {
            $address = $null
            if (-not [Net.IPAddress]::TryParse([string]$discovery.host, [ref]$address) -or
                    -not [Net.IPAddress]::IsLoopback($address) -or $discovery.port -isnot [long] -or
                    $discovery.port -lt 1 -or $discovery.port -gt 65535) {
                throw 'Quarantine launch requires an unambiguous loopback bridge.'
            }
            $candidate = Get-Process -Id $discovery.processId -ErrorAction Stop
            $null = $candidate.Handle
            $candidateTicks = $candidate.StartTime.ToUniversalTime().Ticks
            $validated = New-ClientOwnership $launcher
            Set-OwnedClientDiscovery -Ownership $validated -Discovery $discovery
            if ($launcher.HasExited -or $candidate.HasExited -or $candidate.Id -ne $validated.processId -or
                    $candidateTicks -ne ([datetime]$validated.processStartedAtUtc).ToUniversalTime().Ticks -or
                    $launcher.Id -ne $validated.launcherProcessId -or
                    $launcher.StartTime.ToUniversalTime().Ticks -ne ([datetime]$validated.launcherStartedAtUtc).ToUniversalTime().Ticks) {
                throw 'Quarantine launch could not retain the validated original process identities.'
            }
            $client = $candidate
            $ownership = $validated
            $established = $true
        }
        $state = Invoke-BridgeJson -Method Get -Path "/state"
        break
    } catch {
        if (($QuarantineDisposableRuntime -or $ObserveWrapperReturn) -and -not $established -and $discovery) { throw }
        $state = $null
    }
} while ((Get-Date) -lt $deadline)

if ($null -eq $state) {
    throw "Timed out waiting for dev-client automation bridge. Launcher stdout: $($startProcessParameters.RedirectStandardOutput); stderr: $($startProcessParameters.RedirectStandardError)"
}

$startupStage = 'bridge-capabilities'
$capabilities = Invoke-BridgeJson -Method Get -Path "/capabilities"
if (-not $capabilities.ok -or $capabilities.protocolVersion -ne 1) {
    throw "Dev-client automation bridge does not support protocol version 1."
}
if ($capabilities.loader -ne $Loader) {
    throw "Expected loader '$Loader' but automation bridge reports '$($capabilities.loader)'."
}
if (-not $capabilities.backgroundInput) {
    throw "Regression client was not launched with background-safe input enabled."
}

$startupStage = 'world-readiness'
$onboardingContinued = $false
$loadingWarningContinued = $false
if ($LoadWorld -and -not $state.playerLoaded) {
    do {
        Start-Sleep -Seconds 1
        $state = Invoke-BridgeJson -Method Get -Path "/state"
        if ($state.screenSimpleName -ceq "AccessibilityOnboardingScreen" -and -not $onboardingContinued) {
            $screen = Invoke-BridgeJson -Method Get -Path "/screen"
            if ($screen.screenClass -cne "net.minecraft.client.gui.screens.AccessibilityOnboardingScreen") {
                throw "First-run onboarding screen changed during inspection (screenClass=$($screen.screenClass))."
            }
            # The vanilla Button builder creates a Plain button for Continue on this version.
            $continueWidgets = @($screen.widgets | Where-Object { $_.type -ceq 'net.minecraft.client.gui.components.Button$Plain' -and $_.visible -is [bool] -and $_.visible -and $_.active -is [bool] -and $_.active })
            if ($continueWidgets.Count -ne 1) {
                $widgets = @($screen.widgets | Select-Object index, type, visible, active)
                throw "Expected exactly one active Continue button on first-run onboarding screen (matched=$($continueWidgets.Count), widgets=$(ConvertTo-Json -InputObject $widgets -Compress))."
            }
            $index = $continueWidgets[0].index
            if (($index -isnot [int] -and $index -isnot [long]) -or $index -lt 0 -or $index -gt [int]::MaxValue) {
                throw "Invalid Continue button index on first-run onboarding screen: $index."
            }
            $click = Invoke-BridgeJson -Method Post -Path "/click-widget" -Body @{ index = $index }
            if (-not $click.ok -or $click.index -ne $index) {
                throw "Could not continue first-run onboarding through virtual widget input (index=$index, responseIndex=$($click.index), ok=$($click.ok))."
            }
            $onboardingContinued = $true
            continue
        }
        if ($state.screenSimpleName -eq "TitleScreen") {
            break
        }
        if ($Loader -eq 'neoforge' -and $state.screenSimpleName -ceq 'LoadingErrorScreen' -and
            $capabilities.minecraftVersion -cmatch '^26\.4(?:\.\d+)?$' -and -not $loadingWarningContinued -and
            $state.screenClass -ceq 'net.neoforged.neoforge.client.gui.LoadingErrorScreen') {
            # Fatal errors use the same screen class but have no Proceed button.
            $screen = Invoke-BridgeJson -Method Get -Path '/screen'
            if ($screen.screenClass -ceq $state.screenClass) {
                $continueWidgets = @($screen.widgets | Where-Object {
                    $_.type -ceq 'net.neoforged.neoforge.client.gui.widget.ExtendedButton' -and
                    $_.message -ceq 'Proceed to main menu' -and $_.visible -is [bool] -and $_.visible -and $_.active -is [bool] -and $_.active
                })
                if ($continueWidgets.Count -eq 1) {
                    $index = $continueWidgets[0].index
                    if (($index -isnot [int] -and $index -isnot [long]) -or $index -lt 0 -or $index -gt [int]::MaxValue) {
                        throw "Invalid Continue button index on NeoForge loading warning: $index."
                    }
                    $click = Invoke-BridgeJson -Method Post -Path '/click-widget' -Body @{ index = $index }
                    if (-not $click.ok -or $click.index -ne $index) { throw 'Failed to proceed past the NeoForge loading warning.' }
                    $loadingWarningContinued = $true
                }
            }
        }
    } while ((Get-Date) -lt $deadline)

    if ($state.screenSimpleName -ne "TitleScreen") {
        throw "Timed out waiting for title screen before loading world (screenSimpleName=$($state.screenSimpleName), onboardingContinued=$onboardingContinued)."
    }

    $worldLoad = Invoke-BridgeJson -Method Post -Path "/world/load" -Body @{ worldName = $runtime.worldName; autoConfirmExperimental = $true; timeoutMs = $TimeoutSeconds * 1000 }
    if (-not $worldLoad.ok) { throw 'Dev-client world load request was rejected.' }
}

$viewerName = $null
$reloading = $null
do {
    Start-Sleep -Seconds 1
    $state = Invoke-BridgeJson -Method Get -Path "/state"
    if ($SkipRecipeViewerReady) {
        if (-not $LoadWorld -or ($state.playerLoaded -and $state.screenSimpleName -ne "ReceivingLevelScreen")) {
            $ready = $true
            break
        }
        continue
    }
    $viewerState = Invoke-BridgeJson -Method Get -Path "/recipe-viewer/state"
    $viewerName = if ($viewerState.ok) { $viewerState.viewer }
    $reloadStatus = $viewerState.PSObject.Properties['reloading']
    $reloading = if ($null -ne $reloadStatus) { $reloadStatus.Value }
    $viewerIdle = $viewerName -ne 'rei' -or ($reloading -is [bool] -and -not $reloading)
    if ($viewerState.ok -and $viewerIdle -and (-not $LoadWorld -or ($state.playerLoaded -and $viewerState.indexStackCount -gt 0))) {
        $ready = $true
        break
    }
} while ((Get-Date) -lt $deadline)
if (-not $ready) { throw "Timed out waiting for dev-client world/player or recipe-viewer readiness (playerLoaded=$($state.playerLoaded), screenSimpleName=$($state.screenSimpleName), viewer=$viewerName, reloading=$reloading)." }

$bridgeUri = [uri]$ownership.baseUrl
$result = [pscustomobject]@{
    host = $bridgeUri.Host
    port = $bridgeUri.Port
    processId = $ownership.processId
    ownership = $ownership
    baseUrl = $ownership.baseUrl
    capabilities = $capabilities
    state = Invoke-BridgeJson -Method Get -Path "/state"
    onboardingContinued = $onboardingContinued
    loadingWarningContinued = $loadingWarningContinued
    recipeViewer = if ($SkipRecipeViewerReady) { $null } else { $viewerState }
}
if ($QuarantineDisposableRuntime) {
    $result | Add-Member -NotePropertyName quarantineHandoff -NotePropertyValue ([pscustomobject]@{
        runtime = $runtime; launcher = $launcher; client = $client; ownership = $ownership
        allocation = $allocation; startAttempted = $true; established = $established
        stopOriginal = $stopOriginalQuarantineProcesses
    })
}
if ($ObserveWrapperReturn) {
    $result | Add-Member -NotePropertyName wrapperReturnPair -NotePropertyValue ([pscustomobject]@{
        client = $client; launcher = $launcher; marker = $marker; started = $observationStarted
    })
}
$result
} catch {
    if (-not $QuarantineDisposableRuntime -and -not $enteredLaunch) { throw }
    if (($null -eq $ownership -or ($QuarantineDisposableRuntime -and -not $established)) -and $null -ne $launcher) {
        $cleanup = [pscustomobject]@{ ok = $true; status = 'rawLauncherStopped'; rawLauncher = $true; forced = $false; errors = @() }
        try {
            if (-not $launcher.HasExited) {
                $cleanup.forced = $true
                $launcher.Kill($true)
                if (-not $launcher.WaitForExit(5000)) { $cleanup.errors += 'Raw owned launcher did not exit within the shutdown deadline.' }
            }
        } catch { $cleanup.errors += "Raw owned launcher cleanup: $($_.Exception.Message)" }
        $cleanup.ok = $cleanup.errors.Count -eq 0
        if (-not $cleanup.ok) { $cleanup.status = 'error' }
    } elseif ($QuarantineDisposableRuntime -and $established) {
        try {
            $cleanup = & $stopOriginalQuarantineProcesses $client $launcher $ownership 10
            $cleanup | Add-Member -NotePropertyName errors -NotePropertyValue @($(if (-not $cleanup.ok) { $cleanup.cause }))
        } catch {
            $cleanup = [pscustomobject]@{ ok = $false; forced = $false; cause = 'initial-stop-threw'; errors = @('Initial owned stop threw.') }
        }
    } elseif ($null -ne $ownership) {
        try {
            $cleanup = Stop-OwnedClient -Ownership $ownership -KeepClientOpen:$KeepClientOpen -WaitForRegression:$false
        } catch {
            $cleanup = [pscustomobject]@{ ok = $false; status = 'error'; errors = @("Owned launcher cleanup: $($_.Exception.Message)") }
        }
    } else {
        $cleanup = [pscustomobject]@{ ok = $false; status = 'error'; errors = @('Launcher ownership was not established.') }
    }
    if ($QuarantineDisposableRuntime) {
        $_.Exception.Data['DisposableLaunchHandoff'] = [pscustomobject]@{
            runtime = $runtime; launcher = $launcher; client = $client; ownership = $ownership
            allocation = $allocation; startAttempted = $startAttempted; established = $established; initialCleanup = $cleanup
            startupCause = $startupStage
            initialCleanupCause = if ($established) { $cleanup.cause }
                elseif ($launcher) { if ($cleanup.ok) { 'raw-cleanup-returned' } else { 'raw-cleanup-failed' } }
                else { 'no-owned-process' }
            stopOriginal = $stopOriginalQuarantineProcesses
        }
        throw
    }
    if ($null -ne $ownership) { $_.Exception.Data['ClientOwnership'] = $ownership }
    $_.Exception.Data['ClientLifecycle'] = $cleanup
    if ($ObserveWrapperReturn) {
        foreach ($process in $candidate, $launcher) { if ($process) { try { $process.Dispose() } catch { } } }
    }
    if (-not $cleanup.ok) { Write-Warning "Startup cleanup failed: $($cleanup.errors -join '; ')" }
    if ($KeepClientOpen -and $null -ne $ownership) { Write-Warning "Keeping failed startup open for inspection (launcher PID $($ownership.launcherProcessId))." }
    throw
}
