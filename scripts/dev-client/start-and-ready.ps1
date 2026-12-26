param(
    [string]$WorkspaceRoot = (Resolve-Path "$PSScriptRoot\..\..").Path,
	[ValidateSet("forge")]
	[string]$Loader = "forge",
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
    [string]$GameDirectory = "",
    [string]$OptionsSeed = "",
    [ValidateSet("", "emi", "jei", "rei", "none")]
    [string]$RecipeViewer = "",
    [string]$DisposableRuntimeDirectory = "",
    [switch]$Peer,
    [switch]$ReusePairedHostArtifacts
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\client-lifecycle.ps1"

if ($Peer -and ($LoadWorld -or -not $DisposableRuntimeDirectory)) {
    throw 'A regression peer requires an unloaded, disposable client.'
}
if ($ReusePairedHostArtifacts -and -not $Peer) {
    throw 'Only the second client in a controller-owned pair can reuse host artifacts.'
}

if (-not [string]::IsNullOrWhiteSpace($DisposableRuntimeDirectory)) {
    if (-not [System.IO.Path]::IsPathFullyQualified($DisposableRuntimeDirectory)) {
        throw 'DisposableRuntimeDirectory must be an absolute path.'
    }
    if (-not [string]::IsNullOrWhiteSpace($GameDirectory) -or -not [string]::IsNullOrWhiteSpace($OptionsSeed)) {
        throw 'DisposableRuntimeDirectory owns its game directory and options; omit GameDirectory and OptionsSeed.'
    }
    $GameDirectory = $DisposableRuntimeDirectory
    if (Test-Path -LiteralPath $GameDirectory) {
        throw "DisposableRuntimeDirectory must not already exist: $GameDirectory"
    }
}

$discoveryPaths = @(
    (Join-Path $WorkspaceRoot "workspace\run\regressionClient\dev-client-automation.json"),
    (Join-Path $WorkspaceRoot "workspace\run\dev-client-automation.json"),
    (Join-Path $WorkspaceRoot "workspace\run\client\dev-client-automation.json")
)
$defaultDiscoveryPaths = $discoveryPaths
if (-not [string]::IsNullOrWhiteSpace($GameDirectory)) {
    $gamePath = [System.IO.Path]::GetFullPath($GameDirectory)
    if ([string]::IsNullOrWhiteSpace($DisposableRuntimeDirectory) -and
            -not $gamePath.StartsWith(([System.IO.Path]::GetFullPath((Join-Path $WorkspaceRoot 'build')) + [System.IO.Path]::DirectorySeparatorChar),
                [System.StringComparison]::OrdinalIgnoreCase)) {
        throw 'Isolated game directory must be beneath workspace/build.'
    }
    if (-not [string]::IsNullOrWhiteSpace($OptionsSeed)) {
        $seedPath = [System.IO.Path]::GetFullPath($OptionsSeed)
        if (-not (Test-Path -LiteralPath $seedPath -PathType Leaf)) { throw "Options seed does not exist: $seedPath" }
        $destination = Join-Path $gamePath 'options.txt'
        if (Test-Path -LiteralPath $destination) { throw "Isolated options already exist; use a fresh game directory: $destination" }
    }
    $discoveryPaths = @((Join-Path $gamePath 'dev-client-automation.json'))
} elseif (-not [string]::IsNullOrWhiteSpace($OptionsSeed)) {
    throw 'OptionsSeed requires an isolated GameDirectory.'
}

foreach ($discoveryPath in @($defaultDiscoveryPaths + $discoveryPaths | Select-Object -Unique)) {
    Assert-ClientLaunchAvailable -DiscoveryPath $discoveryPath
}
$runtimeId = $null
$runtimeWorldName = $WorldName
if (-not [string]::IsNullOrWhiteSpace($GameDirectory)) {
    if (-not (Test-Path -LiteralPath $gamePath)) {
        $null = New-Item -ItemType Directory -Path $gamePath -Force
    }
    if (-not [string]::IsNullOrWhiteSpace($OptionsSeed)) {
        Copy-Item -LiteralPath $seedPath -Destination $destination
    }
    if (-not [string]::IsNullOrWhiteSpace($DisposableRuntimeDirectory)) {
        $runtimeId = [guid]::NewGuid().ToString()
        $runtimeWorldName = "$WorldName $runtimeId"
        [ordered]@{
            id = $runtimeId
            path = $gamePath
            worldName = $runtimeWorldName
            state = 'active'
        } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $gamePath 'dev-client-disposable-runtime.json') -Encoding utf8 -NoNewline
    }
}

if ($PreflightOnly) {
    return [pscustomobject]@{ ok = $true; discoveryPaths = $discoveryPaths; discoveryPath = $discoveryPaths[0]; launched = $false }
}

foreach ($discoveryPath in $discoveryPaths) {
    if (Test-Path $discoveryPath) {
        Remove-Item -LiteralPath $discoveryPath -Force
    }
}

$deadline = (Get-Date).AddSeconds($TimeoutSeconds)

$gradleCommand = if ($ReusePairedHostArtifacts) {
    # Forge loads project JARs directly from build/libs; do not rewrite them while the host is using them.
    "gradlew.bat :workspace:runRegressionClient --no-daemon -x jar -x :DevClientAutomation:compileJava"
} else {
    "gradlew.bat :DevClientAutomation:jar :workspace:runRegressionClient --no-daemon"
}
if (-not [string]::IsNullOrWhiteSpace($GameDirectory)) {
    $gradleCommand = "$gradleCommand -Pdev_client_regression_game_directory=`"$gamePath`""
}
if (-not [string]::IsNullOrWhiteSpace($RecipeViewer)) {
    $gradleCommand = "$gradleCommand -Precipe_viewer=$RecipeViewer -Pdev_client_minimal_runtime=true"
} elseif ($MinimalRuntime) {
    $gradleCommand = "$gradleCommand -Pdev_client_minimal_runtime=true -Pdev_client_curios_runtime=true"
}
if ($runtimeId) {
    $gradleCommand = "$gradleCommand -Pdev_client_disposable_runtime_directory=`"$gamePath`" -Pdev_client_disposable_runtime_id=$runtimeId -Pdev_client_disposable_world_name=`"$runtimeWorldName`""
}
if ($Peer) { $gradleCommand = "$gradleCommand -Pdev_client_regression_peer=true" }

$cmdMode = if ($CloseOnExit) { '/c' } else { '/k' }
$launcherWindowStyle = if ($ShowLauncherWindow) { 'Normal' } else { 'Minimized' }
$launcher = $null
$ownership = $null
$launchParameters = @{
    FilePath = 'cmd.exe'
    ArgumentList = $cmdMode, "cd /d `"$WorkspaceRoot`" && $gradleCommand"
    WorkingDirectory = $WorkspaceRoot
    WindowStyle = $launcherWindowStyle
    PassThru = $true
}
if ($runtimeId) {
    $logDirectory = Join-Path $gamePath 'launcher-logs'
    $null = New-Item -ItemType Directory -Path $logDirectory -Force
    $launchParameters.RedirectStandardOutput = Join-Path $logDirectory 'launcher.stdout.log'
    $launchParameters.RedirectStandardError = Join-Path $logDirectory 'launcher.stderr.log'
}

function Get-BridgeDiscovery {
    foreach ($discoveryPath in $discoveryPaths) {
        if (-not (Test-Path $discoveryPath)) {
            continue
        }
        try {
            return Get-Content $discoveryPath -Raw | ConvertFrom-Json
        } catch {
            return $null
        }
    }
    return $null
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

try {
$launcher = Start-Process @launchParameters
$ownership = New-ClientOwnership $launcher
do {
    Start-Sleep -Seconds 2
    try {
        $discovery = Get-BridgeDiscovery
        if ($null -eq $discovery) { continue }
        Set-OwnedClientDiscovery -Ownership $ownership -Discovery $discovery
        $state = Invoke-BridgeJson -Method Get -Path "/state"
        break
    } catch {
        $state = $null
    }
} while ((Get-Date) -lt $deadline)

if ($null -eq $state) {
    throw "Timed out waiting for dev-client automation bridge."
}

$capabilities = Invoke-BridgeJson -Method Get -Path "/capabilities"
if (-not $capabilities.ok -or $capabilities.protocolVersion -ne 1 -or $capabilities.loader -ne $Loader -or $capabilities.minecraftVersion -ne "1.20.1") {
	throw "Automation bridge capability mismatch: $($capabilities | ConvertTo-Json -Compress)"
}

if (-not $capabilities.backgroundInput) {
    throw "Regression client was not launched with background-safe input enabled."
}

$onboardingContinued = $false
$shouldLoadWorld = $LoadWorld -and -not $state.playerLoaded
if ($shouldLoadWorld -or $Peer) {
    do {
        Start-Sleep -Seconds 1
        $state = Invoke-BridgeJson -Method Get -Path "/state"
        if ($state.screenSimpleName -ceq "AccessibilityOnboardingScreen" -and -not $onboardingContinued) {
            $screen = Invoke-BridgeJson -Method Get -Path "/screen"
            if ($screen.screenClass -cne "net.minecraft.client.gui.screens.AccessibilityOnboardingScreen") {
                throw "First-run onboarding screen changed during inspection (screenClass=$($screen.screenClass))."
            }
            # Use the concrete button type so the Continue label can stay localized.
            $continueWidgets = @($screen.widgets | Where-Object { $_.type -ceq "net.minecraft.client.gui.components.Button" -and $_.visible -is [bool] -and $_.visible -and $_.active -is [bool] -and $_.active })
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
    } while ((Get-Date) -lt $deadline)

    if ($state.screenSimpleName -ne "TitleScreen") {
        throw "Timed out waiting for startup title screen (screenSimpleName=$($state.screenSimpleName), onboardingContinued=$onboardingContinued)."
    }
}

if ($shouldLoadWorld) {
    $worldLoad = Invoke-BridgeJson -Method Post -Path "/world/load" -Body @{ worldName = $runtimeWorldName; autoConfirmExperimental = $true; timeoutMs = $TimeoutSeconds * 1000 }
    if (-not $worldLoad.ok) { throw 'Dev-client world load request was rejected.' }
}

$ready = $false
$viewerName = $null
$reloading = $null
do {
    Start-Sleep -Seconds 1
    $state = Invoke-BridgeJson -Method Get -Path "/state"
    # Forge installs the title screen after initial resource loading; the guest Java action still waits for the overlay to clear.
    if ($Peer -and -not $LoadWorld -and $state.screenClass -cne "net.minecraft.client.gui.screens.TitleScreen") {
        continue
    }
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

if (-not $ready) {
    throw "Timed out waiting for dev-client world/player or recipe-viewer readiness (playerLoaded=$($state.playerLoaded), screenSimpleName=$($state.screenSimpleName), viewer=$viewerName, reloading=$reloading)."
}

$bridgeUri = [uri]$ownership.baseUrl
[pscustomobject]@{
    host = $bridgeUri.Host
    port = $bridgeUri.Port
    processId = $ownership.processId
    ownership = $ownership
    baseUrl = $ownership.baseUrl
    state = Invoke-BridgeJson -Method Get -Path "/state"
    onboardingContinued = $onboardingContinued
	capabilities = $capabilities
    recipeViewer = if ($SkipRecipeViewerReady) { $null } else { $viewerState }
}
} catch {
    if ($null -eq $ownership -and $null -ne $launcher) {
        $errors = @()
        try {
            if (-not $launcher.HasExited) {
                $launcher.Kill($true)
                if (-not $launcher.WaitForExit(5000)) { $errors += 'Raw owned launcher did not exit within the shutdown deadline.' }
            }
        } catch { $errors += "Raw owned launcher cleanup: $($_.Exception.Message)" }
        $cleanup = [pscustomobject]@{ ok = $errors.Count -eq 0; status = 'rawLauncherStopped'; rawLauncher = $true; errors = $errors }
    } elseif ($null -ne $ownership) {
        try {
            $cleanup = Stop-OwnedClient -Ownership $ownership -KeepClientOpen:$KeepClientOpen -WaitForRegression:$false
        } catch {
            $cleanup = [pscustomobject]@{ ok = $false; status = 'error'; errors = @("Owned launcher cleanup: $($_.Exception.Message)") }
        }
    } else {
        $cleanup = [pscustomobject]@{ ok = $false; status = 'error'; errors = @('Launcher ownership was not established.') }
    }
    if ($null -ne $ownership) { $_.Exception.Data['ClientOwnership'] = $ownership }
    $_.Exception.Data['ClientLifecycle'] = $cleanup
    if (-not $cleanup.ok) { Write-Warning "Startup cleanup failed: $($cleanup.errors -join '; ')" }
    if ($KeepClientOpen -and $null -ne $ownership) { Write-Warning "Keeping failed startup open for inspection (launcher PID $($ownership.launcherProcessId))." }
    throw
}
