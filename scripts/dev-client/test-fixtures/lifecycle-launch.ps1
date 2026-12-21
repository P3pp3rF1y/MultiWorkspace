param([string]$WorkspaceRoot, [string]$Loader = 'neoforge', [switch]$MinimalRuntime, [switch]$SkipRecipeViewerReady, [switch]$CloseOnExit, [switch]$KeepClientOpen, [int]$TimeoutSeconds,
    [string]$DisposableRuntimeDirectory, [switch]$CraftingTweaksRuntime, [switch]$CuriosRuntime, [string]$FlightRecordingSettings,
    [switch]$ObserveWrapperReturn)
$PSDefaultParameterValues['Stop-OwnedClient:TimeoutSeconds'] = 2
$timeout = if ($env:DCA_LIFECYCLE_MODE -eq 'no-bridge') { 3 } else { 20 }
try {
    $runtimeArguments = @{}
    if ($DisposableRuntimeDirectory) { $runtimeArguments.DisposableRuntimeDirectory = $DisposableRuntimeDirectory }
    if ($PSBoundParameters.ContainsKey('FlightRecordingSettings')) { $runtimeArguments.FlightRecordingSettings = $FlightRecordingSettings }
    if ($CuriosRuntime) { $runtimeArguments.CuriosRuntime = $true }
    if ($CraftingTweaksRuntime) { $runtimeArguments.CraftingTweaksRuntime = $true }
    if ($ObserveWrapperReturn) { $runtimeArguments.ObserveWrapperReturn = $true }
    if (-not $ObserveWrapperReturn -and -not $runtimeArguments.ContainsKey('FlightRecordingSettings')) { $SkipRecipeViewerReady = $CloseOnExit = $true }
    $ready = & "$env:DCA_LIFECYCLE_SOURCE/start-and-ready.ps1" -WorkspaceRoot $env:DCA_LIFECYCLE_DIRECTORY -Loader $Loader -TimeoutSeconds $timeout -SkipRecipeViewerReady:$SkipRecipeViewerReady -CloseOnExit:$CloseOnExit -KeepClientOpen:$KeepClientOpen -MinimalRuntime:$MinimalRuntime @runtimeArguments
    $ready.ownership | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $env:DCA_LIFECYCLE_DIRECTORY 'ownership.json')
    $ready
} catch {
    $_.Exception.Data['ClientOwnership'] | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $env:DCA_LIFECYCLE_DIRECTORY 'ownership.json')
    throw
}
