param(
    [string]$WorkspaceRoot = (Resolve-Path "$PSScriptRoot\..\..").Path,
    [string]$WorldName = "DevClientQueuedAttack-$([guid]::NewGuid().ToString('N'))",
    [string]$ArtifactDirectory = (Join-Path $WorkspaceRoot 'DevClientAutomation\build\reports\queued-attack'),
    [string]$CandidateIdentity,
    [string]$RuntimeBuildIdentity
)

$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\client-lifecycle.ps1"
$ready = $null
$result = $null
$probePath = '/regression/probe-background-attack'
if ([string]::IsNullOrWhiteSpace($CandidateIdentity) -or [string]::IsNullOrWhiteSpace($RuntimeBuildIdentity)) {
    throw 'Queued attack probe requires candidate and runtime build identities.'
}
function Invoke-Bridge {
    param([string]$Method, [string]$Path, [object]$Body = $null)
    $args = @{ Method = $Method; Uri = "$($ready.baseUrl)$Path"; TimeoutSec = 20 }
    if ($null -ne $Body) {
        $args.ContentType = 'application/json'
        $args.Body = ($Body | ConvertTo-Json -Compress)
    }
    Invoke-RestMethod @args
}
function Wait-Run {
    param([string]$Outcome)
    $deadline = (Get-Date).AddSeconds(90)
    do {
        Start-Sleep -Milliseconds 100
        $status = Invoke-Bridge Get '/regression/status'
    } while ($status.outcome -eq 'running' -and (Get-Date) -lt $deadline)
    if ($status.outcome -ne $Outcome) { throw "Expected $Outcome, got $($status.outcome): $($status.message)" }
    return $status
}
function Assert-Stones {
    $cell = Invoke-Bridge Post $probePath @{ mode = 'stones' }
    if ($cell.stones -ne 81 -or -not $cell.creative -or $cell.x -ne 256.5 -or $cell.y -ne 73 -or $cell.z -ne 256.5 -or
        $cell.yaw -ne -90 -or $cell.pitch -ne 20) { throw "Unsafe regression cell/pose: $($cell | ConvertTo-Json -Compress)" }
    return $cell
}
function Open-VirtualInventory {
    $inventoryScreens = @(
        'net.minecraft.client.gui.screens.inventory.InventoryScreen'
        'net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen'
    )
    $screen = Invoke-Bridge Get '/screen'
    if ($screen.screenClass -notin $inventoryScreens) {
        if ($screen.screenClass -and $screen.screenClass -ne 'none') { throw "Expected an unobstructed world, got $($screen.screenClass)." }
        $key = Invoke-Bridge Post '/key' @{ key = 'e' }
        if (-not $key.handled) { throw 'Virtual inventory key did not open the screen.' }
        $screen = Invoke-Bridge Get '/screen'
    }
    if ($screen.screenClass -notin $inventoryScreens) { throw "Expected the real inventory screen, got $($screen.screenClass)." }
    return $screen.screenClass
}
try {
    $runtimeDirectory = Join-Path ([System.IO.Path]::GetFullPath($ArtifactDirectory)) 'game'
    $ready = & "$PSScriptRoot\start-and-ready.ps1" -WorkspaceRoot $WorkspaceRoot -WorldName $WorldName `
        -DisposableRuntimeDirectory $runtimeDirectory -CloseOnExit -SkipRecipeViewerReady -RecipeViewer none -TimeoutSeconds 360
    if (-not $ready.capabilities.backgroundInput) { throw 'Background input was not enabled.' }
    $initial = Invoke-Bridge Post '/regression/run' @{ suiteId = 'linked-storage-action-conformance'; testId = 'empty-crafting-times-out-with-slot-diagnostics' }
    if ($initial.outcome -ne 'running') { throw "Initial fixture did not start: $($initial | ConvertTo-Json -Compress)" }
    $null = Wait-Run 'passed'
    $creative = Invoke-Bridge Post '/command' @{ command = 'gamemode creative @s' }
    $pose = Invoke-Bridge Post '/command' @{ command = 'tp @s 256.5 73 256.5 -90 20' }
    if (-not $creative.ok -or -not $pose.ok) { throw 'Could not set Creative reset pose.' }
    $null = Assert-Stones
    $native = Invoke-Bridge Post $probePath @{ mode = 'native' }
    if ($native.attackDown -or $native.queuedClicks -ne 0) { throw "Native button bypassed background guard: $($native | ConvertTo-Json -Compress)" }
    if (-not $native.virtualAttackDown -or $native.virtualQueuedClicks -ne 1 -or -not $native.virtualReleased) {
        throw "Virtual press or release failed in the same game state: $($native | ConvertTo-Json -Compress)"
    }
    $virtualKey = Open-VirtualInventory
    $armed = Invoke-Bridge Post $probePath @{ mode = 'armStart' }
    if (-not $armed.armed) { throw "Entry attack was not armed: $($armed | ConvertTo-Json -Compress)" }
    $entry = Wait-Run 'passed'
    if ($entry.diagnostics.'backgroundAttack.entry'.drainedClicks -lt 1 -or
        $entry.diagnostics.'backgroundAttack.termination'.drainedClicks -ne 0) {
        throw "Entry drain was not observed: $($entry.diagnostics | ConvertTo-Json -Compress)"
    }
    $afterEntry = Invoke-Bridge Post $probePath @{ mode = 'inspect' }
    if ($afterEntry.attackDown -or $afterEntry.queuedClicks -ne 0) { throw "Attack survived entry/normal termination: $($afterEntry | ConvertTo-Json -Compress)" }
    $null = Assert-Stones
    $null = Open-VirtualInventory
    $again = Invoke-Bridge Post '/regression/run' @{ suiteId = 'linked-storage-action-conformance'; testId = 'empty-crafting-times-out-with-slot-diagnostics' }
    if ($again.outcome -ne 'running') { throw 'Cancellation fixture did not start.' }
    $armedCancel = Invoke-Bridge Post $probePath @{ mode = 'armCancel' }
    if (-not $armedCancel.armed) { throw "Termination attack was not armed: $($armedCancel | ConvertTo-Json -Compress)" }
    $cancelled = Wait-Run 'cancelled'
    if ($cancelled.diagnostics.'backgroundAttack.termination'.drainedClicks -lt 1) {
        throw "Termination drain was not observed: $($cancelled.diagnostics | ConvertTo-Json -Compress)"
    }
    $afterCancel = Invoke-Bridge Post $probePath @{ mode = 'inspect' }
    if ($afterCancel.attackDown -or $afterCancel.queuedClicks -ne 0) { throw 'Attack survived cancellation.' }
    $cell = Assert-Stones
    $runtime = Get-Content -Raw -LiteralPath (Join-Path $runtimeDirectory 'dev-client-disposable-runtime.json') | ConvertFrom-Json
    $result = [pscustomobject]@{ ok = $true; candidateIdentity = $CandidateIdentity; runtimeBuildIdentity = $RuntimeBuildIdentity;
        world = $runtime.worldName; native = $native; virtualKey = $virtualKey; entry = $entry.diagnostics.'backgroundAttack.entry';
        termination = $cancelled.diagnostics.'backgroundAttack.termination'; stones = $cell.stones; ownedTeardown = 'pending' }
} finally {
    if ($null -ne $ready) {
        $stopped = Stop-OwnedClient -Ownership $ready.ownership
        if (-not $stopped.ok) { throw "Owned queued-attack probe teardown failed: $($stopped.errors -join '; ')" }
    }
}
if ($null -ne $result) {
    $result.ownedTeardown = $true
    if (-not (Test-Path -LiteralPath $ArtifactDirectory)) { New-Item -ItemType Directory -Path $ArtifactDirectory -Force | Out-Null }
    $result | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath (Join-Path $ArtifactDirectory 'queued-attack.json') -Encoding utf8
    $result
}
