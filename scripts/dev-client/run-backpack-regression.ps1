param(
    [string]$WorkspaceRoot = (Resolve-Path "$PSScriptRoot\..\..").Path,
    [ValidateSet("neoforge", "fabric")]
    [string]$Loader = "neoforge",
    [string]$BaseUrl = "",
    [string]$Suite = "sophisticatedbackpacks",
    [int]$TimeoutSeconds = 360,
    [switch]$NoStartClient,
    [switch]$MinimalRuntime,
    [switch]$CuriosRuntime,
    [string]$DisposableRuntimeDirectory
)

$ErrorActionPreference = "Stop"
if ($CuriosRuntime) {
    if ($Suite -cne 'sophisticatedbackpacks-curios-access' -or $Loader -ne 'neoforge' -or -not $MinimalRuntime -or
            $PSBoundParameters.ContainsKey('BaseUrl') -or $PSBoundParameters.ContainsKey('NoStartClient') -or
            -not [IO.Path]::IsPathFullyQualified($DisposableRuntimeDirectory) -or
            (Test-Path -LiteralPath $DisposableRuntimeDirectory) -or
            $env:DEV_CLIENT_VALIDATION_RUN_DIRECTORY -or $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT) {
        throw 'CuriosRuntime requires the canonical backpack suite in a fresh owned minimal NeoForge runtime.'
    }
    $strictSuitePath = Join-Path $PSScriptRoot 'backpack-suites/sophisticatedbackpacks-curios-access.json'
    $strictSuite = Get-Content -LiteralPath $strictSuitePath -Raw | ConvertFrom-Json
    if ($strictSuite.name -cne 'sophisticatedbackpacks-curios-access' -or
            $strictSuite.tests -isnot [array] -or $strictSuite.tests.Count -ne 1 -or
            @($strictSuite.tests[0].PSObject.Properties).Count -ne 2 -or
            $strictSuite.tests[0].name -cne 'curios_backpack_opens_and_retains_state' -or
            $strictSuite.tests[0].type -cne 'curiosAccessRegressionSuite') {
        throw 'CuriosRuntime requires the maintained single-step backpack suite.'
    }
    . "$PSScriptRoot/client-lifecycle.ps1"
} elseif ($PSBoundParameters.ContainsKey('DisposableRuntimeDirectory')) {
    throw 'DisposableRuntimeDirectory is supported by this wrapper only with CuriosRuntime.'
}

function Assert-True {
    param(
        [bool]$Condition,
        [string]$Message
    )

    if (-not $Condition) {
        throw $Message
    }
}

function Invoke-BridgeJson {
    param(
        [Parameter(Mandatory = $true)] [string]$Method,
        [Parameter(Mandatory = $true)] [string]$Path,
        [object]$Body = $null
    )

    $uri = "$BaseUrl$Path"
    if ($null -eq $Body) {
        return Invoke-RestMethod -Method $Method -Uri $uri -TimeoutSec $TimeoutSeconds
    }
    return Invoke-RestMethod -Method $Method -Uri $uri -ContentType 'application/json' -Body ($Body | ConvertTo-Json -Compress -Depth 16) -TimeoutSec $TimeoutSeconds
}

function Get-SuitePath {
    param([string]$SuiteName)

    if (Test-Path $SuiteName -PathType Leaf) {
        return (Resolve-Path $SuiteName).Path
    }
    return Join-Path $PSScriptRoot "backpack-suites\$SuiteName.json"
}

function Stop-AutomationClient {
    if ([string]::IsNullOrWhiteSpace($BaseUrl)) {
        return
    }
    try {
        Invoke-BridgeJson -Method Post -Path "/client/stop" | Out-Null
    } catch {
        Write-Warning "Failed to stop dev client through automation bridge: $($_.Exception.Message)"
    }
}

function Start-AutomationClient {
    $readyArgs = @{ WorkspaceRoot = $WorkspaceRoot; Loader = $Loader; TimeoutSeconds = $TimeoutSeconds; CloseOnExit = $true; SkipRecipeViewerReady = $true }
    if ($MinimalRuntime) {
        $readyArgs.MinimalRuntime = $true
    }
    if ($CuriosRuntime) {
        $readyArgs.CuriosRuntime = $true
        $readyArgs.DisposableRuntimeDirectory = $DisposableRuntimeDirectory
    }
    $ready = & "$PSScriptRoot\start-and-ready.ps1" @readyArgs
    $script:BaseUrl = $ready.baseUrl
    $script:clientProcessId = $ready.processId
    $script:startedClient = $true
    if ($CuriosRuntime) { $script:curiosOwnership = $ready.ownership }
}

function Wait-AutomationClientStopped {
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    do {
        Start-Sleep -Milliseconds 500
        if ($clientProcessId -and -not (Get-Process -Id $clientProcessId -ErrorAction SilentlyContinue)) {
            return
        }
    } while ((Get-Date) -lt $deadline)
    throw "Timed out waiting for dev client to stop."
}

function Run-InceptionMagnetPersistenceRegression {
    Assert-True $startedClient "The inception magnet persistence regression must start and own the dev client."

    $setup = Invoke-BridgeJson -Method Post -Path "/backpack/inception-magnet-persistence/setup"
    Assert-True $setup.ok "Failed to set up inception magnet persistence regression: $($setup | ConvertTo-Json -Compress)"
    Assert-True (-not $setup.nestedHasUuid) "Nested backpack must start without a UUID."

    $screen = Invoke-BridgeJson -Method Post -Path "/wait" -Body @{ condition = "screen"; screen = "BackpackScreen"; timeoutMs = 30000 }
    if (-not $screen.ok) {
        Invoke-BridgeJson -Method Post -Path "/backpack/open-main" | Out-Null
        $screen = Invoke-BridgeJson -Method Post -Path "/wait" -Body @{ condition = "screen"; screen = "BackpackScreen"; timeoutMs = 10000 }
    }
    Assert-True $screen.ok "Backpack GUI did not open before magnet pickup."

    $pickup = Invoke-BridgeJson -Method Post -Path "/backpack/inception-magnet-persistence/pickup"
    Assert-True $pickup.ok "Magnet pickup did not enter the nested backpack: $($pickup | ConvertTo-Json -Compress)"

    $closed = Invoke-BridgeJson -Method Post -Path "/wait" -Body @{ condition = "noScreen"; timeoutMs = 10000 }
    Assert-True $closed.ok "Backpack GUI did not close before client restart."

    $afterClose = Invoke-BridgeJson -Method Get -Path "/backpack/inception-magnet-persistence/status"
    Assert-True $afterClose.ok "Nested backpack did not retain the magnet pickup after closing its GUI: $($afterClose | ConvertTo-Json -Compress)"
    Assert-True ($afterClose.nestedUuid -eq $pickup.nestedUuid) "Nested backpack UUID changed after closing its GUI. Expected=$($pickup.nestedUuid), actual=$($afterClose.nestedUuid)"

    $shutdown = Invoke-BridgeJson -Method Post -Path "/client/shutdown-world" -Body @{}
    Assert-True $shutdown.ok "Integrated server did not shut down cleanly."
    Invoke-BridgeJson -Method Post -Path "/client/stop" | Out-Null
    Wait-AutomationClientStopped
    Start-AutomationClient

    $status = Invoke-BridgeJson -Method Get -Path "/backpack/inception-magnet-persistence/status"
    Assert-True $status.ok "Nested backpack did not retain magnet pickup after restart: $($status | ConvertTo-Json -Compress)"
    return $status
}

function Run-LinkedStorageReloadPersistenceRegression {
    Assert-True $startedClient "The linked storage reload persistence regression must start and own the dev client."

    $setup = Invoke-BridgeJson -Method Post -Path "/backpack/linked-storage-reload/setup"
    Assert-True $setup.ok "Failed to set up linked storage reload persistence regression: $($setup | ConvertTo-Json -Compress)"
    Assert-True $setup.carriedEndpoint "Carried Backpack endpoint was not created."
    Assert-True $setup.placedEndpoint "Placed BackpackBlockEntity endpoint was not created."
    Assert-True $setup.sharedGroup "New Backpack endpoints did not share a linked storage group."
    Assert-True ($setup.carriedNetherStars -eq 7 -and $setup.placedNetherStars -eq 7) "New endpoints did not resolve the canonical Nether Star contents."

    $shutdown = Invoke-BridgeJson -Method Post -Path "/client/shutdown-world" -Body @{}
    Assert-True $shutdown.ok "Integrated server did not shut down cleanly."
    Invoke-BridgeJson -Method Post -Path "/client/stop" | Out-Null
    Wait-AutomationClientStopped
    Start-AutomationClient

    $status = Invoke-BridgeJson -Method Get -Path "/backpack/linked-storage-reload/status"
    Assert-True $status.ok "Linked Backpack endpoints did not retain canonical contents after restart: $($status | ConvertTo-Json -Compress)"
    Assert-True ($status.groupId -eq $setup.groupId) "Linked storage group changed after restart. Expected=$($setup.groupId), actual=$($status.groupId)"
    Assert-True ($status.carriedEndpointId -eq $setup.carriedEndpointId) "Carried endpoint identity changed after restart."
    Assert-True ($status.placedEndpointId -eq $setup.placedEndpointId) "Placed endpoint identity changed after restart."
    Assert-True ($status.carriedNetherStars -eq 7 -and $status.placedNetherStars -eq 7) "Endpoints did not resolve the canonical Nether Star contents after restart."
    return $status
}

function Run-MountedLinkedStorageReloadRegression {
    Assert-True $startedClient "The mounted linked storage reload regression must start and own the dev client."

    $setup = Invoke-BridgeJson -Method Post -Path "/backpack/mounted-linked-storage-reload/setup"
    Assert-True $setup.ok "Failed to set up mounted linked storage reload regression: $($setup | ConvertTo-Json -Compress)"

    $shutdown = Invoke-BridgeJson -Method Post -Path "/client/shutdown-world" -Body @{}
    Assert-True $shutdown.ok "Integrated server did not shut down cleanly."
    Invoke-BridgeJson -Method Post -Path "/client/stop" | Out-Null
    Wait-AutomationClientStopped
    Start-AutomationClient

    $status = Invoke-BridgeJson -Method Post -Path "/backpack/mounted-linked-storage-reload/status" -Body @{ groupId = $setup.groupId }
    Assert-True $status.ok "Mounted linked Backpack did not synchronize after restart: $($status | ConvertTo-Json -Compress)"
    Assert-True ($status.groupId -eq $setup.groupId) "Mounted linked Backpack group changed after restart."
    Assert-True ($status.mainColor -eq $setup.mainColor -and $status.accentColor -eq $setup.accentColor) "Mounted linked Backpack colors did not survive restart."
    Assert-True $status.hasDisplayItem "Mounted linked Backpack display item was missing after restart."
    return $status
}

$startedClient = $false
$curiosOwnership = $null
$failure = $null
$product = $null

try {
    if ([string]::IsNullOrWhiteSpace($BaseUrl)) {
        Assert-True (-not $NoStartClient) "BaseUrl is required when NoStartClient is set."
        Start-AutomationClient
    }

    & "$PSScriptRoot\assert-background-input.ps1" -BaseUrl $BaseUrl
    $suiteData = if ($CuriosRuntime) { $strictSuite } else {
        $suitePath = Get-SuitePath -SuiteName $Suite
        Assert-True (Test-Path $suitePath) "Backpack regression suite not found: $suitePath"
        Get-Content $suitePath -Raw | ConvertFrom-Json
    }

    $state = Invoke-BridgeJson -Method Get -Path "/state"
    Assert-True $state.playerLoaded "Dev client world is not loaded."

    $results = @()
    foreach ($test in @($suiteData.tests)) {
        switch ($test.type) {
            "inceptionMagnetPersistence" {
                $result = Run-InceptionMagnetPersistenceRegression
            }
            "linkedStorageReloadPersistence" {
                $result = Run-LinkedStorageReloadPersistenceRegression
            }
            "mountedLinkedStorageReload" {
                $result = Run-MountedLinkedStorageReloadRegression
            }
            "mountedLinkedStorageRegression" {
                $result = Invoke-BridgeJson -Method Post -Path "/backpack/mounted-linked-storage-regression"
            }
            "mountedStorageRegression" {
                $result = Invoke-BridgeJson -Method Post -Path "/backpack/mounted-storage-regression"
            }
            "storageGuiRegressionSuite" {
                $result = Invoke-BridgeJson -Method Post -Path "/backpack/storage-gui-regressions"
            }
            "columnUpgradeRegressionSuite" {
                $result = Invoke-BridgeJson -Method Post -Path "/backpack/column-upgrade-regressions"
            }
            "lifecycleRegressionSuite" {
                $result = Invoke-BridgeJson -Method Post -Path "/backpack/lifecycle-regression" -Body $test
            }
            "linkedStorageRegressionSuite" {
                $result = Invoke-BridgeJson -Method Post -Path "/backpack/linked-storage-regression"
            }
            "accessRegressionSuite" {
                $result = Invoke-BridgeJson -Method Post -Path "/backpack/access-regression"
            }
            "curiosAccessRegressionSuite" {
                if ($CuriosRuntime) {
                    $result = Invoke-BridgeJson -Method Post -Path "/backpack/curios-access-regression" -Body @{ strictCuriosRuntime = $true }
                    foreach ($name in 'ok','available','opened','dataPreserved','preExistingBackSlot') {
                        Assert-True ($result.$name -is [bool] -and $result.$name) "Strict Curios backpack proof lacks true ${name}: $($result | ConvertTo-Json -Compress)"
                    }
                    Assert-True ($result.skipped -is [bool] -and -not $result.skipped -and
                        $result.curiosVersion -ceq '18.0.0-beta.2+26.4' -and $result.selectedSlotId -ceq 'back' -and
                        $result.selectedSlotIndex -is [long] -and $result.selectedSlotIndex -eq 0 -and
                        $result.clientPickupSlot.inventory -ceq 'curios' -and $result.clientPickupSlot.identifier -ceq 'back' -and
                        $result.clientPickupSlot.slot -is [long] -and $result.clientPickupSlot.slot -eq 0 -and
                        $result.clientPickupSlot.playerId -ceq $result.serverPlayerId -and
                        $result.serverPlayerId -match '\A[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}\z') 'Strict Curios backpack proof has an invalid version or logical pickup slot.'
                } else {
                    $result = Invoke-BridgeJson -Method Post -Path "/backpack/curios-access-regression"
                }
            }
            "magnetRegressionSuite" {
                $setup = Invoke-BridgeJson -Method Post -Path "/backpack/magnet-regression/setup" -Body $test
                Assert-True $setup.ok "Magnet regression setup failed for '$($test.name)': $($setup | ConvertTo-Json -Compress)"
                Start-Sleep -Seconds 1
                $result = Invoke-BridgeJson -Method Post -Path "/backpack/magnet-regression/status" -Body $test
            }
            "pickupRegressionSuite" {
                $result = Invoke-BridgeJson -Method Post -Path "/backpack/pickup-regression" -Body $test
            }
            "filterRegressionSuite" {
                $result = Invoke-BridgeJson -Method Post -Path "/backpack/filter-regression" -Body $test
            }
            "restockRegressionSuite" {
                $result = Invoke-BridgeJson -Method Post -Path "/backpack/restock-regression" -Body $test
            }
            "refillRegressionSuite" {
                $setup = Invoke-BridgeJson -Method Post -Path "/backpack/refill-regression/setup" -Body $test
                Assert-True $setup.ok "Refill regression setup failed for '$($test.name)': $($setup | ConvertTo-Json -Compress)"
                Start-Sleep -Seconds 1
                $result = Invoke-BridgeJson -Method Post -Path "/backpack/refill-regression/status" -Body $test
            }
            default {
                $result = Invoke-BridgeJson -Method Post -Path "/backpack/gui-regression/run" -Body $test
            }
        }
        Assert-True $result.ok "Backpack regression failed for '$($test.name)': $($result.error). Result=$($result | ConvertTo-Json -Compress -Depth 16)"
        $results += [pscustomobject]@{ name = $test.name; type = $test.type; context = $test.context; passed = $true; result = $result }
        Write-Host "PASS $($test.name)"
    }

    $product = [pscustomobject]@{
        ok = $true
        suite = $suiteData.name
        baseUrl = $BaseUrl
        passed = $results.Count
        results = $results
    }
    if (-not $CuriosRuntime) { $product }
} catch {
    if (-not $CuriosRuntime) { throw }
    $failure = $_
} finally {
    if ($startedClient -and $CuriosRuntime) {
        $cleanupErrors = @()
        try {
            $client = if ($curiosOwnership) { Get-OwnedClientProcess $curiosOwnership.processId $curiosOwnership.processStartedAtUtc }
            Assert-True ($null -ne $client -and $curiosOwnership.baseUrl -ceq $BaseUrl) 'Strict Curios shutdown requires a live, verified owned client.'
            $null = $client.Handle
            $stop = Invoke-BridgeJson -Method Post -Path '/client/stop' -Body @{}
            Assert-True ($stop.ok -is [bool] -and $stop.ok -and $stop.stopping -is [bool] -and $stop.stopping) 'Strict Curios client stop was not acknowledged.'
            Assert-True ($client.WaitForExit($TimeoutSeconds * 1000) -and $client.ExitCode -eq 0) 'Strict Curios client did not exit normally.'
        } catch { $cleanupErrors += $_.Exception.Message }
        try {
            $lifecycle = Stop-OwnedClient -Ownership $curiosOwnership -WaitForRegression:$false -TimeoutSeconds $TimeoutSeconds
            Assert-True ($lifecycle.ok -is [bool] -and $lifecycle.ok -and $lifecycle.forced -is [bool] -and -not $lifecycle.forced -and
                $lifecycle.status -ceq 'stopped' -and -not $lifecycle.cancellationRequested -and
                @($lifecycle.errors).Count -eq 0 -and @($lifecycle.diagnostics).Count -eq 0) "Strict Curios cleanup failed or was forced: $($lifecycle.errors -join '; ')"
            if ($null -ne $product) { $product | Add-Member -NotePropertyName lifecycle -NotePropertyValue $lifecycle }
        } catch { $cleanupErrors += $_.Exception.Message }
        if ($cleanupErrors.Count) {
            $failure = @($failure, ($cleanupErrors -join '; ')) | Where-Object { $_ } | Join-String -Separator '; '
        }
    } elseif ($startedClient) {
        Stop-AutomationClient
        Wait-AutomationClientStopped
    }
}
if ($CuriosRuntime) {
    if ($failure) { throw $failure }
    $product
}
