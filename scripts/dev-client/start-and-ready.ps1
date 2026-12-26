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
    [switch]$Peer
)

$ErrorActionPreference = "Stop"
. "$PSScriptRoot\client-lifecycle.ps1"

if ($Peer -and ($LoadWorld -or -not $DisposableRuntimeDirectory)) {
    throw 'A regression peer requires an unloaded, disposable client.'
}

function Initialize-DisposableRuntime {
    param([Parameter(Mandatory = $true)] [string]$Path, [Parameter(Mandatory = $true)] [string]$RequestedWorldName)

    if (-not [System.IO.Path]::IsPathFullyQualified($Path)) {
        throw 'DisposableRuntimeDirectory must be an absolute path.'
    }
    $runtimeDirectory = [System.IO.Path]::GetFullPath($Path)
    if (Test-Path -LiteralPath $runtimeDirectory) {
        throw "DisposableRuntimeDirectory must not already exist: $runtimeDirectory"
    }
    $runtimeId = [guid]::NewGuid().ToString()
    $worldName = "$RequestedWorldName $runtimeId"
    $parent = [System.IO.Path]::GetDirectoryName($runtimeDirectory)
    if ([string]::IsNullOrWhiteSpace($parent)) {
        throw "DisposableRuntimeDirectory has no parent directory: $runtimeDirectory"
    }
    $null = New-Item -ItemType Directory -Path $runtimeDirectory -ErrorAction Stop
    [ordered]@{
        id = $runtimeId
        path = $runtimeDirectory
        worldName = $worldName
        state = 'active'
    } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runtimeDirectory 'dev-client-disposable-runtime.json') -Encoding utf8 -NoNewline
    return [pscustomobject]@{ directory = $runtimeDirectory; id = $runtimeId; worldName = $worldName }
}

$validationDirectory = $env:DEV_CLIENT_VALIDATION_RUN_DIRECTORY
$validationInit = $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT
if ([bool]$validationDirectory -ne [bool]$validationInit) { throw 'Validation runtime directory and init script must be supplied together.' }
if ($validationDirectory -and (-not (Test-Path -LiteralPath $validationDirectory -PathType Container) -or
        -not (Test-Path -LiteralPath $validationInit -PathType Leaf))) { throw 'Validation runtime directory or init script is unavailable.' }
if ($validationDirectory -and $DisposableRuntimeDirectory) { throw 'Validation and disposable runtime directories cannot both own the client.' }
$runtime = if ([string]::IsNullOrWhiteSpace($DisposableRuntimeDirectory)) {
    [pscustomobject]@{ directory = (Join-Path $WorkspaceRoot 'workspace\run'); id = $null; worldName = $WorldName }
} else {
    Initialize-DisposableRuntime -Path $DisposableRuntimeDirectory -RequestedWorldName $WorldName
}
$discoveryPath = if ($validationDirectory) { Join-Path $validationDirectory 'dev-client-automation.json' } else { Join-Path $runtime.directory 'dev-client-automation.json' }
if ($Loader -eq 'fabric') { throw 'Fabric dev-client launching is not configured in this workspace yet.' }
Assert-ClientLaunchAvailable -DiscoveryPath $discoveryPath
if ($validationDirectory) { Assert-ClientLaunchAvailable -DiscoveryPath (Join-Path $WorkspaceRoot 'workspace/run/dev-client-automation.json') }
if ($PreflightOnly) { return [pscustomobject]@{ ok = $true; discoveryPath = $discoveryPath; launched = $false } }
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
    $gradleCommand = "$gradleCommand -Pdev_client_minimal_runtime=true -Pdev_client_curios_runtime=true"
}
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
if ($runtime.id) {
    $launcherLogDirectory = Join-Path $runtime.directory 'launcher-logs'
    $null = New-Item -ItemType Directory -Path $launcherLogDirectory -Force
    $startProcessParameters.RedirectStandardOutput = Join-Path $launcherLogDirectory 'launcher.stdout.log'
    $startProcessParameters.RedirectStandardError = Join-Path $launcherLogDirectory 'launcher.stderr.log'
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

try {
$launcher = Start-Process @startProcessParameters
$ownership = New-ClientOwnership $launcher
$ready = $false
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
if (-not $capabilities.ok -or $capabilities.protocolVersion -ne 1) {
    throw "Dev-client automation bridge does not support protocol version 1."
}
if ($capabilities.loader -ne $Loader) {
    throw "Expected loader '$Loader' but automation bridge reports '$($capabilities.loader)'."
}
if (-not $capabilities.backgroundInput) {
    throw "Regression client was not launched with background-safe input enabled."
}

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
            $capabilities.minecraftVersion -ceq '26.1.2' -and -not $loadingWarningContinued -and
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
[pscustomobject]@{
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
} catch {
    if ($null -eq $ownership -and $null -ne $launcher) {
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
