param([string]$WorkspaceRoot = (Resolve-Path "$PSScriptRoot/../..").Path)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/client-lifecycle.ps1"
$root = Join-Path $WorkspaceRoot "build/reports/dev-client-regression/shared-client/$([guid]::NewGuid())"
$harness = Join-Path $root 'scripts/dev-client'
$null = New-Item -ItemType Directory -Force -Path $harness
Copy-Item "$PSScriptRoot/run-regression.ps1", "$PSScriptRoot/regression.ps1", "$PSScriptRoot/client-lifecycle.ps1" $harness
Copy-Item "$PSScriptRoot/test-fixtures/lifecycle-launch.ps1" (Join-Path $harness 'start-and-ready.ps1')
$old = @{}
foreach ($name in 'DCA_LIFECYCLE_SOURCE','DCA_LIFECYCLE_DIRECTORY','DCA_LIFECYCLE_MODE','DCA_LIFECYCLE_ARTIFACT_DIRECTORY') { $old[$name] = [Environment]::GetEnvironmentVariable($name) }
$env:DCA_LIFECYCLE_SOURCE = $PSScriptRoot
$cases = @()
try {
    foreach ($mode in 'success','forced-launcher','crafting-tweaks','profiled','fail-fast','continue','borrowed','keep','qualified-skip','unqualified-skip','mixed-skip','mixed-error','curios','curios-inconsistent-accounting',
            'wrapper-zero','wrapper-positive','wrapper-negative','wrapper-forced','wrapper-missing','wrapper-partial') {
        $directory = Join-Path $root $mode
        $null = New-Item -ItemType Directory -Force -Path (Join-Path $directory 'workspace/run')
        $env:DCA_LIFECYCLE_DIRECTORY = $directory
        $env:DCA_LIFECYCLE_MODE = if ($mode -in 'fail-fast','continue') { 'shared-cleanup-error' } elseif ($mode -eq 'qualified-skip') { 'shared-qualified-skip' } elseif ($mode -eq 'unqualified-skip') { 'shared-unqualified-skip' } elseif ($mode -in 'mixed-skip','mixed-error') { "shared-$mode" } else { 'success' }
        $fixture = Join-Path $PSScriptRoot 'test-fixtures/lifecycle-client.ps1'
        $wrapperObservation = $mode.StartsWith('wrapper-', [StringComparison]::Ordinal)
        $runtimeDirectory = Join-Path $directory $(if ($wrapperObservation) { 'disposable runtime' } else { 'disposable' })
        $curios = $mode -in 'curios','curios-inconsistent-accounting'
        $fixtureRuntime = if ($mode -in 'crafting-tweaks','profiled' -or $curios -or $wrapperObservation) { " -RuntimeDirectory `"$runtimeDirectory`"" } else { '' }
        $checkStopEvidence = $mode -in 'success','forced-launcher' -or $wrapperObservation
        $wrapperCode = switch ($mode) { 'wrapper-positive' { 17 }; 'wrapper-negative' { -17 }; default { 0 } }
        $cfCases = @('crafting-menu-survives-reinitialize-reopen-and-disconnect','crafting-buttons-survive-toggle-reinitialize-and-reopen','crafting-tweaks-actions-live-contracts')
        if ($wrapperObservation) {
            # Only the fixture catalog is isolated. The existing fake bridge and actual report producer still run.
            $catalog = "'proof-first' = @('one');"
            $fixtureText = [IO.File]::ReadAllText($fixture)
            if ([regex]::Matches($fixtureText, [regex]::Escape($catalog)).Count -ne 1) { throw 'Expected one fixture catalog anchor' }
            $fixture = Join-Path $directory 'lifecycle-client.ps1'
            [IO.File]::WriteAllText($fixture, $fixtureText.Replace($catalog, $catalog + " 'backpack-crafting-tweaks' = @('" + ($cfCases -join "','") + "');"))
            $launchSource = Join-Path $directory 'launch-source'
            $null = New-Item -ItemType Directory -Path $launchSource
            Copy-Item "$PSScriptRoot/client-lifecycle.ps1" $launchSource
            $launcherText = [IO.File]::ReadAllText("$PSScriptRoot/start-and-ready.ps1")
            if ($mode -in 'wrapper-missing','wrapper-partial') {
                $write = '> "%~dp0wrapper-return.txt" echo wrapper-return %wrapperCode%'
                if ([regex]::Matches($launcherText, [regex]::Escape($write)).Count -ne 1) { throw 'Expected one wrapper marker write' }
                $fault = if ($mode -eq 'wrapper-missing') { '> "%~dp0missing-dir\wrapper-return.txt" echo wrapper-return %wrapperCode%' }
                    else { '<nul set /p "=wrapper-return 0" > "%~dp0wrapper-return.txt"' }
                $launcherText = $launcherText.Replace($write, $fault)
            }
            [IO.File]::WriteAllText("$launchSource/start-and-ready.ps1", $launcherText)
            $env:DCA_LIFECYCLE_SOURCE = $launchSource
        }
        $launchLines = @(
            "@echo %* > `"$directory/gradle-arguments.txt`""
            if ($wrapperObservation) { "@set `"DCA_LIFECYCLE_ARTIFACT_DIRECTORY=$directory/reports`"" }
            if ($checkStopEvidence) { '@set "ERRORLEVEL="' }
            "@pwsh -NoProfile -File `"$fixture`" -Directory `"$directory`" -Mode `"$env:DCA_LIFECYCLE_MODE`"$fixtureRuntime"
        )
        if ($checkStopEvidence) {
            # The real fake bridge returns normally before this private launcher continues.
            $launchLines += '@set "fixtureExit=%ERRORLEVEL%"', '@if not "%fixtureExit%"=="0" exit /b %fixtureExit%',
                "@echo %fixtureExit% > `"$directory/fixture-client-exit.txt`""
            if ($mode -in 'forced-launcher','wrapper-forced') {
                $launchLines += '@pwsh -NoProfile -NonInteractive -Command "Start-Sleep -Seconds 20"'
            }
        }
        if ($wrapperObservation) { $launchLines += "@exit /b $wrapperCode" }
        $launchLines | Set-Content -LiteralPath (Join-Path $directory 'gradlew.bat')
        $arguments = @('-NoProfile','-File',"$harness/run-regression.ps1",'-WorkspaceRoot',$WorkspaceRoot,'-RegressionSuite','proof-first,proof-second,proof-third','-ArtifactDirectory',"$directory/reports",'-CandidateIdentity','candidate-proof','-RuntimeBuildIdentity','runtime-proof')
        if ($curios) {
            $arguments[6] = 'reliquary-curios'
            $arguments += @('-DisposableRuntimeDirectory',$runtimeDirectory,'-CuriosRuntime')
        }
        if ($wrapperObservation) {
            $arguments[6] = 'backpack-crafting-tweaks'
            $arguments += @('-DisposableRuntimeDirectory',$runtimeDirectory,'-CraftingTweaksRuntime','-ObserveWrapperReturn')
        }
        $env:DCA_LIFECYCLE_ARTIFACT_DIRECTORY = "$directory/reports"
        if ($mode -eq 'unqualified-skip') { $arguments += '-ContinueOnFailure' }
        $ownership = $null
        $producerBytes = $null
        try {
            if ($checkStopEvidence -or $mode -eq 'curios-inconsistent-accounting') {
                $producerPath = Join-Path $harness 'regression.ps1'
                $producerBytes = [IO.File]::ReadAllBytes($producerPath)
                $producer = [IO.File]::ReadAllText($producerPath)
                $suiteWrite = @(
                    '$artifactBase = $Suite -replace "[^A-Za-z0-9_.-]", "_"'
                    '$jsonPath = Join-Path $ArtifactDirectory "$artifactBase.json"'
                    '$junitPath = Join-Path $ArtifactDirectory "$artifactBase.junit.xml"'
                    '$report = Copy-SanitizedTelemetry $report'
                    '$report | ConvertTo-Json -Depth 64 | Set-Content -LiteralPath $jsonPath -Encoding utf8'
                )
                if ($checkStopEvidence) {
                    $suiteWrite += 'Write-JunitResult -Results $results -Path $junitPath -DurationMillis $wallMillis -IncludeConformance -NotRun $notRunCases'
                }
                $pattern = '(?m)^' + (($suiteWrite | ForEach-Object { [regex]::Escape($_) }) -join '\r?\n') + '\r?$'
                $matches = [regex]::Matches($producer, $pattern)
                if ($matches.Count -ne 1) { throw 'Expected one full-suite report write in the copied producer' }
                if ($checkStopEvidence) {
                    # Measure the actual output of the copied producer, before the controller resumes.
                    $snapshot = @'
foreach ($produced in $jsonPath, $junitPath) {
    (Get-FileHash -LiteralPath $produced -Algorithm SHA256).Hash |
        Set-Content -LiteralPath "$produced.after-write.sha256" -Encoding ascii
}
'@
                    $insertAt = $matches[0].Index + $matches[0].Length
                    if ($producer[$insertAt] -ne "`n") { throw 'Expected the suite write to end at a line break' }
                    $changed = $producer.Insert($insertAt + 1, $snapshot + "`n")
                } else {
                    # Inject one contradictory count before the real report write.
                    $changed = $producer.Insert($matches[0].Index, '$report.accounting.attempted = 0' + "`n")
                }
                [IO.File]::WriteAllText($producerPath, $changed)
            }
            if ($mode -eq 'wrapper-zero') {
                $rejectedBase = @('-NoProfile','-File',"$harness/run-regression.ps1",'-WorkspaceRoot',$WorkspaceRoot,
                    '-ArtifactDirectory',"$directory/rejected",'-ObserveWrapperReturn','-CraftingTweaksRuntime')
                foreach ($invalid in @(
                    @{ args = @('-RegressionSuite','backpack-crafting-tweaks','-RegressionSelection','{}') }
                    @{ args = @('-RegressionSuite','backpack-crafting-tweaks','-BaseUrl','http://127.0.0.1:1') }
                    @{ args = @('-RegressionSuite','backpack-crafting-tweaks','-KeepClientOpen') }
                    @{ args = @('-Suite','backpack-crafting-tweaks') }
                    @{ args = @('-RegressionSuite','backpack-crafting-tweaks','-QuarantineDisposableRuntime') }
                    @{ args = @('-RegressionSuite','backpack-crafting-tweaks'); path = "$directory/disposable%unsafe%" }
                    @{ args = @('-RegressionSuite','backpack-crafting-tweaks'); path = "$directory/disposable$([char]0x212A)" }
                    @{ args = @('-RegressionSuite','backpack-crafting-tweaks'); exitConsole = '1' }
                )) {
                    $invalidRuntime = if ($invalid.path) { $invalid.path } else { $runtimeDirectory }
                    $oldExitConsole = $env:GRADLE_EXIT_CONSOLE
                    try {
                        if ($invalid.exitConsole) { $env:GRADLE_EXIT_CONSOLE = $invalid.exitConsole }
                        $rejectedArguments = $rejectedBase + @('-DisposableRuntimeDirectory', $invalidRuntime) + $invalid.args
                        $rejection = @(& pwsh @rejectedArguments 2>&1)
                        if ($LASTEXITCODE -eq 0 -or ($rejection -join ' ') -notmatch 'ObserveWrapperReturn|Wrapper return observation' -or
                                (Test-Path -LiteralPath $invalidRuntime) -or (Test-Path -LiteralPath "$directory/rejected") -or
                                (Test-Path -LiteralPath "$directory/gradle-arguments.txt")) { throw 'Invalid wrapper observation touched state or was accepted.' }
                    } finally { $env:GRADLE_EXIT_CONSOLE = $oldExitConsole }
                }
            }
            if ($mode -in 'forced-launcher','curios-inconsistent-accounting' -or $wrapperObservation) {
                # Preserve the controller's error record and make the child's exit explicit.
                $invocation = @('&', ("'{0}'" -f $arguments[2].Replace("'", "''")))
                for ($i = 3; $i -lt $arguments.Count; $i++) {
                    $invocation += $arguments[$i]
                    if ($i + 1 -lt $arguments.Count -and $arguments[$i] -notin '-CraftingTweaksRuntime','-ObserveWrapperReturn','-CuriosRuntime') {
                        $i++
                        $invocation += ("'{0}'" -f $arguments[$i].Replace("'", "''"))
                    }
                }
                $command = 'try { ' + ($invocation -join ' ') + '; exit 0 } catch { Write-Error -ErrorRecord $_ -ErrorAction Continue; exit 1 }'
                $arguments = @('-NoProfile','-OutputFormat','XML','-Command',$command)
            }
            if ($mode -eq 'crafting-tweaks') {
                $base = @('-NoProfile','-File',"$harness/run-regression.ps1",'-WorkspaceRoot',$WorkspaceRoot,'-ArtifactDirectory',"$directory/rejected",'-DisposableRuntimeDirectory',$runtimeDirectory,'-CraftingTweaksRuntime')
                foreach ($invalid in @(
                    @{ arguments = @('-RegressionSuite','proof-first','-BaseUrl','http://127.0.0.1:1') }
                    @{ arguments = @('-Suite','proof-first') }
                )) {
                    $rejectedArguments = $base + $invalid.arguments
                    $rejection = @(& pwsh @rejectedArguments 2>&1)
                    if ($LASTEXITCODE -eq 0 -or ($rejection -join ' ') -notmatch 'requires an owned shared RegressionSuite launch' -or
                            (Test-Path -LiteralPath $runtimeDirectory) -or (Test-Path -LiteralPath "$directory/rejected") -or
                            (Test-Path -LiteralPath "$directory/gradle-arguments.txt")) { throw "Crafting Tweaks invalid launch touched state or was accepted: $rejection" }
                }
                $arguments += @('-DisposableRuntimeDirectory',$runtimeDirectory,'-CraftingTweaksRuntime')
            }
            if ($mode -eq 'profiled') {
                $settings = Join-Path $directory 'profile.jfc'
                Set-Content -LiteralPath $settings -Value '<configuration version="2.0"/>'
                $arguments += @('-DisposableRuntimeDirectory',$runtimeDirectory,'-CraftingTweaksRuntime','-FlightRecordingSettings',$settings.Replace('\','/'))
            }
            if ($mode -eq 'borrowed') {
                $ready = & "$harness/start-and-ready.ps1" -WorkspaceRoot $WorkspaceRoot
                $ownership = $ready.ownership; $arguments += @('-BaseUrl',$ready.baseUrl)
            }
            if ($mode -eq 'keep') { $arguments += '-KeepClientOpen' }
            if ($mode -eq 'continue') { $arguments += '-ContinueOnFailure' }
            $stdout = Join-Path $directory 'controller.stdout.log'
            $stderr = Join-Path $directory 'controller.stderr.log'
            # Start-Process joins arguments on Windows. Quote each token, including backslashes before quotes.
            $commandLine = ($arguments | ForEach-Object {
                '"' + ($_ -replace '(\\*)"', '$1$1\"' -replace '(\\+)$', '$1$1') + '"'
            }) -join ' '
            $controller = Start-Process -FilePath "$PSHOME/pwsh.exe" -ArgumentList $commandLine -RedirectStandardOutput $stdout -RedirectStandardError $stderr -PassThru
            try {
                $controller.WaitForExit()
                $exit = $controller.ExitCode
            } finally { $controller.Dispose() }
            $output = @(Get-Content -LiteralPath $stdout, $stderr)
            if ($mode -in 'success','crafting-tweaks','profiled' -or $curios) {
                $gradleArguments = Get-Content -LiteralPath "$directory/gradle-arguments.txt" -Raw
                $runtimeFlags = [regex]::Matches($gradleArguments, '-Pdev_client_crafting_tweaks_runtime=(true|false)\b')
                $expectedFlag = if ($mode -in 'crafting-tweaks','profiled') { 'true' } else { 'false' }
                if ($runtimeFlags.Count -ne 1 -or $runtimeFlags[0].Groups[1].Value -ne $expectedFlag) { throw "${mode}: wrong explicit Crafting Tweaks Gradle selection" }
                $curiosFlags = [regex]::Matches($gradleArguments, '-Pdev_client_curios_runtime=(true|false)\b')
                $expectCurios = if ($curios) { 'true' } else { 'false' }
                if ($curiosFlags.Count -ne 1 -or $curiosFlags[0].Groups[1].Value -ne $expectCurios) { throw "${mode}: wrong explicit Curios Gradle selection" }
                if ($curios -and (Get-Content -LiteralPath "$runtimeDirectory/config/curios-local.toml" -Raw).Trim() -cne
                        'slots = ["id=back;size=1", "id=necklace;size=1", "id=belt;size=1", "id=body;size=1"]') { throw 'Incorrect fresh Curios slot config' }
                $flightFlags = [regex]::Matches($gradleArguments, '-Pdev_client_flight_recording_settings=(\S+)')
                if ($mode -eq 'profiled') {
                    $recordings = Join-Path $runtimeDirectory 'flight-recordings'
                    if ($flightFlags.Count -ne 1 -or $flightFlags[0].Groups[1].Value -cne $settings -or
                            $gradleArguments -notmatch ':workspace:runRegressionClient\b' -or
                            $gradleArguments -notmatch [regex]::Escape("-Pdev_client_regression_game_directory=`"$runtimeDirectory`"") -or
                            $gradleArguments -notmatch [regex]::Escape("-Pdev_client_disposable_runtime_directory=`"$runtimeDirectory`"") -or
                            $gradleArguments -match 'StartFlightRecording|%p' -or
                            -not (Test-Path -LiteralPath $recordings -PathType Container) -or
                            @(Get-ChildItem -LiteralPath $recordings -Force).Count) { throw 'Profiled launch lost its owned client arguments or wrote recording data in the fake harness.' }
                } elseif ($flightFlags.Count) { throw "${mode}: unexpected flight recording property" }
            }
            if ([IO.Directory]::GetFiles("$directory/reports", 'run.json', [IO.SearchOption]::AllDirectories).Count) { throw "${mode}: unexpected aggregate report" }
            $files = @([IO.Directory]::GetFiles("$directory/reports", '*.json', [IO.SearchOption]::AllDirectories) | Where-Object {
                [IO.Path]::GetFileName($_) -in 'proof-first.json','proof-second.json','proof-third.json','reliquary-curios.json','backpack-crafting-tweaks.json'
            } | Sort-Object { [IO.Path]::GetFileName($_) })
            $reports = @($files | ForEach-Object { Get-Content -LiteralPath $_ -Raw | ConvertFrom-Json -Depth 64 })
            $expected = if ($curios -or $wrapperObservation) { 1 } elseif ($mode -in 'fail-fast','mixed-error') { 2 } else { 3 }
            if ($reports.Count -ne $expected) { throw "${mode}: lost native suite reports: $($output -join ' ')" }
            $expectedSuccess = if ($wrapperObservation) { $mode -eq 'wrapper-zero' }
                else { $mode -notin 'fail-fast','continue','unqualified-skip','mixed-error','curios-inconsistent-accounting' }
            if (($exit -eq 0) -ne $expectedSuccess) { throw "${mode}: wrong outcome: $($output -join ' ')" }
            if ($mode -eq 'curios-inconsistent-accounting') {
                if ($reports[0].ok -ne $true -or $reports[0].outcome -cne 'passed' -or
                        $reports[0].results[0].outcome -cne 'passed' -or $reports[0].accounting.selected -ne 1 -or
                        $reports[0].accounting.passed -ne 1 -or $reports[0].accounting.attempted -ne 0) { throw 'Contradictory Curios producer report was not preserved' }
                $rejections = @(Import-Clixml -LiteralPath $stdout | ForEach-Object { $_.results } | Where-Object {
                    $_.id -ceq 'reliquary-curios' -and $_.outcome -ceq 'failed' -and
                    $_.error -ceq 'Curios requires the complete, passing worn-cloak proof; skips do not qualify.'
                })
                if ($rejections.Count -ne 1) { throw 'Contradictory Curios accounting did not trigger the suite rejection diagnostic' }
            }
            $urls = @($reports.launchIdentity.baseUrl | Select-Object -Unique)
            if ($urls.Count -ne 1) { throw "${mode}: suites did not reuse one client" }
            foreach ($report in $reports) { if ($report.bindings.candidateIdentity -ne 'candidate-proof' -or $report.bindings.runtimeBuildIdentity -ne 'runtime-proof') { throw 'Native report binding was lost' } }
            if ($mode -in 'fail-fast','continue') {
                if ($reports[0].outcome -ne 'passed' -or $reports[1].outcome -ne 'error' -or $reports[1].results[0].category -ne 'cleanup') { throw 'Framework cleanup error was hidden or reinterpreted' }
            }
            if ($mode -eq 'qualified-skip' -and ($reports[1].outcome -ne 'skipped' -or $reports[1].results[0].category -ne 'expectedUnavailable' -or $reports[2].outcome -ne 'passed')) { throw 'Qualified external-unavailability did not allow the next suite' }
            if ($mode -eq 'unqualified-skip' -and ($reports[1].outcome -ne 'skipped' -or $reports[1].results[0].category -ne 'other' -or $reports[2].outcome -ne 'passed')) { throw 'Unqualified skip was reinterpreted or aborted continuation' }
            if ($mode -in 'mixed-skip','mixed-error') {
                $native = $reports[1]
                if ($native.accounting.selected -ne 3 -or $native.accounting.attempted -ne 3 -or $native.accounting.skipped -ne 1 -or
                    $native.results[0].outcome -ne 'passed' -or $native.results[1].outcome -ne 'skipped' -or
                    $native.results[1].category -ne 'expectedUnavailable' -or @($native.results[1].missingRequirements)[0] -ne 'external-mod') { throw "${mode}: native cases or qualification were lost" }
                if ($mode -eq 'mixed-skip' -and ($native.outcome -ne 'skipped' -or
                    $native.accounting.passed -ne 2 -or $native.results[2].outcome -ne 'passed' -or
                    $reports[2].outcome -ne 'passed')) { throw 'Mixed qualified skip did not continue with native accounting' }
                if ($mode -eq 'mixed-error' -and ($native.accounting.error -ne 1 -or $native.results[2].outcome -ne 'error')) { throw 'Real error alongside qualified skip was accepted' }
            }
            $recordPaths = @([IO.Directory]::GetFiles("$directory/reports", 'client-ownership.json', [IO.SearchOption]::AllDirectories))
            if ($mode -eq 'borrowed') {
                if ($recordPaths.Count) { throw 'Borrowed BaseUrl claimed ownership' }
            } else {
                if ($recordPaths.Count -ne 1) { throw "${mode}: owned launch did not persist exactly one ownership record" }
                $ownedRecord = Get-Content -LiteralPath $recordPaths[0] -Raw | ConvertFrom-Json
                if (-not $ownedRecord.launcherStartedAtUtc -or -not $ownedRecord.processStartedAtUtc -or $ownedRecord.processId -le 0 -or $ownedRecord.baseUrl -ne $urls[0]) { throw "${mode}: unusable owned-client record" }
            }
            $ownership = Get-Content -LiteralPath "$directory/ownership.json" -Raw | ConvertFrom-Json
            $requests = @(Get-Content -LiteralPath "$directory/requests.jsonl" | ForEach-Object { $_ | ConvertFrom-Json })
            if ($mode -ne 'borrowed' -and @($requests | Where-Object { $_.path -eq '/regression/run' -and $_.ownershipBeforeCase -ne $true }).Count) { throw "${mode}: ownership was not durable before the first case" }
            if ($mode -eq 'borrowed' -and @($requests | Where-Object { $_.path -eq '/regression/run' -and $_.ownershipBeforeCase -ne $false }).Count) { throw 'Borrowed client gained owned launch record' }
            $stops = @($requests | Where-Object path -EQ '/client/stop').Count
            if ($stops -ne $(if ($mode -in 'borrowed','keep') { 0 } else { 1 })) { throw "${mode}: wrong owned-client shutdown count" }
            if ($checkStopEvidence) {
                if ((Get-Content -LiteralPath "$directory/fixture-client-exit.txt" -Raw).Trim() -cne '0') {
                    throw "${mode}: fixture bridge did not exit normally"
                }
                foreach ($file in $files) {
                    foreach ($produced in @($file, ([IO.Path]::ChangeExtension($file, 'junit.xml')))) {
                        $before = (Get-Content -LiteralPath "$produced.after-write.sha256" -Raw).Trim()
                        if ((Get-FileHash -LiteralPath $produced -Algorithm SHA256).Hash -cne $before) {
                            throw "${mode}: producer report bytes changed during cleanup: $produced"
                        }
                    }
                }
                $perReport = if ($wrapperObservation) { 3 } else { 1 }
                if (@($reports | Where-Object { -not $_.ok -or $_.outcome -cne 'passed' -or
                            $_.accounting.selected -ne $perReport -or $_.accounting.attempted -ne $perReport -or $_.accounting.passed -ne $perReport }).Count) {
                    throw "${mode}: original producer reports were not completely passing"
                }
                $lifecyclePath = Join-Path (Split-Path -Parent $recordPaths[0]) 'client-lifecycle.json'
                $lifecycle = Get-Content -LiteralPath $lifecyclePath -Raw | ConvertFrom-Json
                $stop = $lifecycle.stopDetails
                if (-not $lifecycle.ok -or $lifecycle.status -cne 'stopped' -or
                        $lifecycle.cancellationRequested -or @($lifecycle.errors).Count -or @($lifecycle.diagnostics).Count -or
                        $stop.stopRequest -cne 'returned' -or $stop.clientWaitEndLookup -cne 'notObserved' -or
                        $stop.finalClient -cne 'notObserved' -or $stop.finalLauncher -cne 'notObserved' -or
                        $stop.directClientForce -cne 'notAttempted' -or $stop.directClientForceWait -cne 'notAttempted') {
                    throw "${mode}: unexpected owned-client stop evidence"
                }
                if ($mode -in 'forced-launcher','wrapper-forced') {
                    if ($lifecycle.forced -ne $true -or $stop.launcherGrace -cne 'returnedFalse' -or
                            $stop.launcherTreeForce -cne 'returned' -or $stop.launcherTreeForceWait -cne 'returnedTrue') {
                        throw 'Forced launcher cleanup was not recorded accurately'
                    }
                } elseif ($lifecycle.forced -ne $false -or $stop.launcherTreeForce -cne 'notAttempted' -or
                        $stop.launcherTreeForceWait -cne 'notAttempted') { throw 'Normal owned shutdown was forced' }
                if ($wrapperObservation) {
                    $manifest = Get-Content -LiteralPath "$runtimeDirectory/dev-client-disposable-runtime.json" -Raw | ConvertFrom-Json
                    $argv = (Get-Content -LiteralPath "$directory/gradle-arguments.txt" -Raw).TrimEnd()
                    $exact = ":workspace:runRegressionClient --no-daemon -Pdev_client_minimal_runtime=true -Pdev_client_crafting_tweaks_runtime=true -Pdev_client_curios_runtime=false -Pdev_client_regression_game_directory=`"$($manifest.path)`" -Pdev_client_disposable_runtime_directory=`"$($manifest.path)`" -Pdev_client_disposable_runtime_id=$($manifest.id) -Pdev_client_disposable_world_name=`"$($manifest.worldName)`""
                    if ($argv -cne $exact -or ($reports[0].selection.testIds -join ',') -cne ($cfCases -join ',')) {
                        throw "${mode}: the real wrapper changed argv or the full case selection"
                    }
                    $proof = $lifecycle.wrapperReturnObservation
                    $final = $proof.samples | Select-Object -Last 1
                    $markerStatus = switch ($mode) {
                        { $_ -in 'wrapper-forced','wrapper-missing' } { 'missing' }
                        'wrapper-partial' { 'partialOrInvalid' }
                        default { 'valid' }
                    }
                    if ($proof.marker.status -cne $markerStatus -or $final.phase -cne 'finalStop' -or
                            $final.client.status -cne 'exited' -or $final.client.exitCode -ne 0 -or $final.launcher.status -cne 'exited' -or
                            ($mode -ne 'wrapper-forced' -and $final.launcher.exitCode -ne $wrapperCode) -or
                            ($markerStatus -ceq 'valid' -and $proof.marker.exitCode -ne $wrapperCode) -or
                            ($markerStatus -cne 'valid' -and $null -ne $proof.marker.exitCode)) {
                        throw "${mode}: incorrect original exit or bounded marker evidence"
                    }
                    if ($mode -eq 'wrapper-forced' -and ('beforeLauncherTreeForce','afterLauncherTreeForce' |
                            Where-Object { $_ -cnotin $proof.samples.phase })) { throw 'Missing original handles at the force boundaries' }
                    if (-not $expectedSuccess -and
                            @(Import-Clixml -LiteralPath $stdout | Where-Object {
                                $_.ok -eq $false -and $_.error -ceq 'Wrapper return or original process exit failed or is inconclusive.'
                            }).Count -ne 1) { throw "${mode}: missing exact proof rejection" }
                }
            }
            $expectedRequests = $expected + $(if ($mode -in 'mixed-skip','mixed-error' -or $wrapperObservation) { 2 } else { 0 })
            if (@($requests | Where-Object path -EQ '/regression/run').Count -ne $expectedRequests) { throw 'Unexpected extra regression checks were executed' }
            $suiteOrder = @($requests | Where-Object path -EQ '/regression/run' | ForEach-Object suiteId | Select-Object -Unique)
            $expectedOrder = if ($curios) { 'reliquary-curios' } elseif ($wrapperObservation) { 'backpack-crafting-tweaks' }
                else { @('proof-first','proof-second','proof-third')[0..($expected - 1)] -join ',' }
            if (($suiteOrder -join ',') -ne $expectedOrder) { throw 'Suite execution order changed' }
            $cases += @{ mode = $mode; suites = $expected; shutdowns = $stops; ok = $true }
        } finally {
            $env:DCA_LIFECYCLE_SOURCE = $PSScriptRoot
            if ($null -ne $producerBytes) { [IO.File]::WriteAllBytes($producerPath, $producerBytes) }
            if (-not $ownership -and (Test-Path -LiteralPath "$directory/ownership.json")) { $ownership = Get-Content -LiteralPath "$directory/ownership.json" -Raw | ConvertFrom-Json }
            if ($ownership) { $null = Stop-OwnedClient $ownership -WaitForRegression:$false -TimeoutSeconds 2 }
        }
    }
    Copy-Item "$PSScriptRoot/run-backpack-regression.ps1", "$PSScriptRoot/regression-suites.json", "$PSScriptRoot/assert-background-input.ps1" $harness
    $suiteFolder = Join-Path $harness 'backpack-suites'
    $null = New-Item -ItemType Directory -Path $suiteFolder
    $curiosSuite = 'sophisticatedbackpacks-curios-access'
    Copy-Item "$PSScriptRoot/backpack-suites/$curiosSuite.json" $suiteFolder
    foreach ($mode in 'curios-valid','curios-absent','curios-wrong-version','curios-skip','curios-incomplete','curios-unproved-stop','curios-forced-stop','curios-altered-manifest') {
        $directory = Join-Path $root $mode
        $null = New-Item -ItemType Directory -Force -Path $directory
        $runtimeDirectory = Join-Path $directory 'disposable'
        $env:DCA_LIFECYCLE_DIRECTORY = $directory
        $env:DCA_LIFECYCLE_MODE = $mode
        $fixture = Join-Path $PSScriptRoot 'test-fixtures/lifecycle-client.ps1'
        @(
            "@echo %* > `"$directory/gradle-arguments.txt`""
            "@pwsh -NoProfile -File `"$fixture`" -Directory `"$directory`" -Mode `"$mode`" -RuntimeDirectory `"$runtimeDirectory`""
        ) | Set-Content -LiteralPath "$directory/gradlew.bat"
        Set-Content -LiteralPath "$directory/$curiosSuite" -Value 'invalid caller-relative shadow'
        $base = @('-NoProfile','-File',"$harness/run-regression.ps1",'-WorkspaceRoot',$WorkspaceRoot,'-CuriosRuntime',
            '-DisposableRuntimeDirectory',$runtimeDirectory,'-TimeoutSeconds','5')
        if ($mode -eq 'curios-valid') {
            foreach ($invalid in @(
                @{ args = @('-BaseUrl','') }, @{ args = @('-KeepClientOpen') }, @{ args = @('-Loader','fabric') },
                @{ args = @('-Group','backpack') }, @{ args = @('-Suite','backpack-curios-access') },
                @{ args = @('-RegressionSelection','{}') }, @{ args = @('-CraftingTweaksRuntime') },
                @{ args = @('-FlightRecordingSettings','not-called.jfc') }, @{ args = @('-ValidationRunDirectory',$directory) }
            )) {
                $command = $base + @('-RegressionSuite','reliquary-curios','-ArtifactDirectory',"$directory/rejected") + $invalid.args
                $output = @(& pwsh @command 2>&1)
                if ($LASTEXITCODE -eq 0 -or ($output -join ' ') -notmatch 'CuriosRuntime requires exactly' -or
                        (Test-Path -LiteralPath "$directory/rejected") -or (Test-Path -LiteralPath $runtimeDirectory)) {
                    throw "Curios rejected route touched state or was accepted: $output"
                }
            }
            $output = @(& pwsh -NoProfile -File "$PSScriptRoot/start-and-ready.ps1" -WorkspaceRoot $directory -CuriosRuntime `
                -MinimalRuntime -SkipRecipeViewerReady -CloseOnExit -PreflightOnly -DisposableRuntimeDirectory $runtimeDirectory 2>&1)
            if ($LASTEXITCODE -eq 0 -or ($output -join ' ') -notmatch 'CuriosRuntime requires a fresh owned' -or
                    (Test-Path -LiteralPath $runtimeDirectory) -or (Test-Path -LiteralPath "$directory/gradle-arguments.txt")) {
                throw "Curios preflight touched state or was accepted: $output"
            }
        }
        if ($mode -eq 'curios-altered-manifest') {
            $manifestPath = Join-Path $harness 'regression-suites.json'
            $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
            ($manifest.suites | Where-Object id -CEQ 'backpack-curios-access').arguments.MinimalRuntime = 'true'
            $manifest | ConvertTo-Json -Depth 32 | Set-Content -LiteralPath $manifestPath
        }
        $reportPath = Join-Path $directory 'manifest.json'
        $command = $base + @('-Suite','backpack-curios-access','-ReportPath',$reportPath)
        Push-Location -LiteralPath $directory
        try {
            $output = @(& pwsh @command 2>&1)
            $exit = $LASTEXITCODE
            $report = Get-Content -LiteralPath $reportPath -Raw | ConvertFrom-Json
            if ($mode -eq 'curios-valid') {
                $entry = $report.results[0]
                if ($exit -ne 0 -or -not $report.ok -or $entry.outcome -cne 'passed' -or $entry.result.passed -ne 1 -or
                        $entry.result.lifecycle.forced -ne $false -or -not $entry.result.lifecycle.ok -or
                        $entry.executionArguments.MinimalRuntime -isnot [bool] -or -not $entry.executionArguments.MinimalRuntime -or
                        $entry.executionArguments.Suite -cne $curiosSuite) { throw "Curios canonical manifest proof missing: $output" }
            } elseif ($exit -eq 0 -or $report.ok -or @($report.results | Where-Object { $_.outcome -eq 'passed' }).Count) {
                throw "Curios accepted invalid manifest proof in ${mode}: $output"
            }
            if ($mode -eq 'curios-altered-manifest' -and (Test-Path -LiteralPath $runtimeDirectory)) { throw 'Altered manifest started a runtime' }
            $cases += @{ mode = $mode; ok = $true }
        } finally {
            Pop-Location
            if (Test-Path -LiteralPath "$directory/ownership.json") {
                $ownership = Get-Content -LiteralPath "$directory/ownership.json" -Raw | ConvertFrom-Json
                if ($ownership) { $null = Stop-OwnedClient $ownership -WaitForRegression:$false -TimeoutSeconds 2 }
            }
        }
    }
    @{ ok = $true; cases = $cases; artifacts = $root } | ConvertTo-Json -Depth 8
} finally {
    foreach ($name in $old.Keys) { [Environment]::SetEnvironmentVariable($name, $old[$name]) }
}
