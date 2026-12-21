# Dot-source from a launcher or an outer test batch. Only an explicit ownership
# record can authorize shutdown; a caller-supplied BaseUrl never creates one.
function Assert-ClientLaunchAvailable {
    param([Parameter(Mandatory = $true)] [string]$DiscoveryPath)
    if (-not (Test-Path -LiteralPath $DiscoveryPath)) { return }
    try { $discovery = Get-Content -LiteralPath $DiscoveryPath -Raw | ConvertFrom-Json }
    catch { throw "Unreadable client discovery: $DiscoveryPath. Discovery was preserved." }
    $process = if ($discovery.processId) { Get-Process -Id $discovery.processId -ErrorAction SilentlyContinue } else { $null }
    if ($process) { throw "Client launch conflict: process $($process.Id) is still running. Close it or use BaseUrl. Discovery was preserved." }
}

function New-ClientOwnership {
    param([Parameter(Mandatory = $true)] [System.Diagnostics.Process]$Launcher)

    [pscustomobject]@{
        launcherProcessId = $Launcher.Id
        launcherStartedAtUtc = $Launcher.StartTime.ToUniversalTime().ToString('o')
        processId = 0
        processStartedAtUtc = $null
        baseUrl = $null
    }
}

function Get-OwnedClientProcess {
    param([int]$ProcessId, [object]$StartedAtUtc)

    if (-not $ProcessId) { return $null }
    $process = Get-Process -Id $ProcessId -ErrorAction SilentlyContinue
    # ConvertFrom-Json can materialize ISO timestamps as DateTime. Do not coerce
    # those back through a culture-specific string, which loses fractional ticks.
    $expected = if ($StartedAtUtc -is [datetime]) { $StartedAtUtc } else { [datetime]::Parse([string]$StartedAtUtc, [cultureinfo]::InvariantCulture, [System.Globalization.DateTimeStyles]::RoundtripKind) }
    if ($process -and $process.StartTime.ToUniversalTime().Ticks -eq $expected.ToUniversalTime().Ticks) {
        return $process
    }
    return $null
}

function Assert-WrapperReturnPath {
    param([string]$Path)
    if ($Path -cnotmatch '\A[A-Za-z]:[\\/][A-Za-z0-9._ -]+(?:[\\/][A-Za-z0-9._ -]+)*\z') {
        throw 'Wrapper return observation requires drive-local ASCII paths.'
    }
    foreach ($segment in $Path.Substring(3) -split '[\\/]') {
        if ($segment.StartsWith(' ') -or $segment.EndsWith(' ') -or $segment.EndsWith('.') -or
                $segment -match '\A(?:CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9]) *(?:\.|\z)') {
            throw 'Wrapper return observation does not accept ambiguous path components.'
        }
    }
}

function Set-OwnedClientDiscovery {
    param([Parameter(Mandatory = $true)] [object]$Ownership, [Parameter(Mandatory = $true)] [object]$Discovery,
        [Diagnostics.Process]$OriginalClient)

    $launcher = Get-OwnedClientProcess $Ownership.launcherProcessId $Ownership.launcherStartedAtUtc
    if (-not $launcher) { throw 'The owned launcher exited before client readiness.' }
    $parents = @([pscustomobject]@{ id = $launcher.Id; started = $launcher.StartTime })
    $visited = [System.Collections.Generic.HashSet[int]]::new()
    $null = $visited.Add($launcher.Id)
    $descendants = @()
    while ($parents.Count -gt 0) {
        $next = @()
        foreach ($parent in $parents) {
            foreach ($child in @(Get-CimInstance Win32_Process -Filter "ParentProcessId = $($parent.id)")) {
                $id = [int]$child.ProcessId
                $started = [datetime]$child.CreationDate
                # A child predating its live parent belongs to a recycled PID, not this launch.
                if ($started.ToUniversalTime() -lt $parent.started.ToUniversalTime() -or -not $visited.Add($id)) { continue }
                $next += [pscustomobject]@{ id = $id; started = $started }
                $descendants += $id
            }
        }
        $parents = $next
    }
    if ([int]$Discovery.processId -notin $descendants) {
        throw 'Bridge discovery does not belong to this launch; refusing to attach or stop it.'
    }
    $client = if ($OriginalClient) { $OriginalClient } else { Get-Process -Id $Discovery.processId -ErrorAction Stop }
    if ($OriginalClient -and ($client.HasExited -or $client.Id -ne [int]$Discovery.processId)) {
        throw 'The original client no longer matches bridge discovery.'
    }
    $Ownership.processId = $client.Id
    $Ownership.processStartedAtUtc = $client.StartTime.ToUniversalTime().ToString('o')
    $Ownership.baseUrl = "http://$($Discovery.host):$($Discovery.port)"
}

function Get-OriginalExitSample {
    param($Pair, [string]$Phase)
    $sample = [ordered]@{ phase = $Phase; elapsedMs = [Diagnostics.Stopwatch]::GetElapsedTime($Pair.started).TotalMilliseconds }
    foreach ($name in 'client','launcher') {
        $status = 'unknown'; $code = $null
        try {
            if ($Pair.$name.HasExited) { $code = [int]$Pair.$name.ExitCode; $status = 'exited' }
            else { $status = 'running' }
        } catch { }
        $sample[$name] = [pscustomobject]@{ status = $status; exitCode = $code }
    }
    return [pscustomobject]$sample
}

function Read-WrapperReturn {
    param($Pair)
    $status = 'unreadable'; $code = $null; $stream = $null
    try {
        $stream = [IO.File]::Open($Pair.marker, [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::ReadWrite)
        $buffer = [byte[]]::new(33)
        $count = 0
        while ($count -lt $buffer.Length) {
            $read = $stream.Read($buffer, $count, $buffer.Length - $count)
            if ($read -eq 0) { break }
            $count += $read
        }
        $status = 'partialOrInvalid'
        if ($count -lt $buffer.Length -and [Text.Encoding]::ASCII.GetString($buffer, 0, $count) -cmatch
                '\Awrapper-return (0|-?[1-9][0-9]{0,9})\r\n\z') {
            $parsed = 0
            if ([int]::TryParse($Matches[1], [Globalization.NumberStyles]::AllowLeadingSign,
                    [Globalization.CultureInfo]::InvariantCulture, [ref]$parsed)) {
                $code = $parsed; $status = 'valid'
            }
        }
    } catch [IO.FileNotFoundException], [IO.DirectoryNotFoundException] {
        $status = 'missing'
    } catch { } finally {
        if ($stream) { try { $stream.Dispose() } catch { $status = 'unreadable'; $code = $null } }
    }
    return [pscustomobject]@{
        status = $status; exitCode = $code
        observedElapsedMs = [Diagnostics.Stopwatch]::GetElapsedTime($Pair.started).TotalMilliseconds
    }
}

function Stop-OwnedClient {
    param(
        [Parameter(Mandatory = $true)] [object]$Ownership,
        [switch]$KeepClientOpen,
        [bool]$WaitForRegression = $true,
        [int]$TimeoutSeconds = 60,
        [object]$WrapperReturnPair
    )

    # These are observations at the existing shutdown boundaries, not acknowledgments
    # or proof of a normal exit (or that an entire process tree exited).
    $stopDetails = [pscustomobject]@{
        stopRequest = 'notAttempted'; stopRequestElapsedMs = $null
        clientWaitElapsedMs = $null; clientWaitEndLookup = 'notChecked'
        launcherGrace = 'notAttempted'; launcherGraceElapsedMs = $null
        launcherTreeForce = 'notAttempted'; launcherTreeForceElapsedMs = $null
        launcherTreeForceWait = 'notAttempted'; launcherTreeForceWaitElapsedMs = $null
        directClientForce = 'notAttempted'; directClientForceElapsedMs = $null
        directClientForceWait = 'notAttempted'; directClientForceWaitElapsedMs = $null
        finalClient = 'notChecked'; finalLauncher = 'notChecked'
    }
    $result = [pscustomobject]@{
        ok = $true; status = 'stopped'; ownership = $Ownership
        cancellationRequested = $false; forced = $false; diagnostics = @(); errors = @()
        stopDetails = $stopDetails
    }
    if ($KeepClientOpen) { $result.status = 'keptOpen'; return $result }
    $exitSamples = @()
    $client = Get-OwnedClientProcess $Ownership.processId $Ownership.processStartedAtUtc
    if ($client -and $Ownership.baseUrl) {
        # This is a lifecycle boundary: still attempt shutdown if cancellation or
        # transport fails, retain the journal, and report every teardown error.
        if ($WaitForRegression) {
            $deadline = [datetime]::UtcNow.AddSeconds($TimeoutSeconds)
            $terminal = $false
            $cancellationAccepted = $false
            do {
                $requestTimeout = [math]::Max(1, [math]::Min(10, [math]::Ceiling(($deadline - [datetime]::UtcNow).TotalSeconds)))
                try {
                    $state = Invoke-RestMethod -Method Get -Uri "$($Ownership.baseUrl)/regression/status" -TimeoutSec $requestTimeout
                    if ($state.outcome -ne 'running') { $terminal = $true; break }
                } catch { $result.diagnostics += "Cleanup status retry: $($_.Exception.Message)" }
                if (-not $cancellationAccepted -and [datetime]::UtcNow -lt $deadline) {
                    try {
                        $result.cancellationRequested = $true
                        $requestTimeout = [math]::Max(1, [math]::Min(10, [math]::Ceiling(($deadline - [datetime]::UtcNow).TotalSeconds)))
                        $state = Invoke-RestMethod -Method Post -Uri "$($Ownership.baseUrl)/regression/cancel" -ContentType 'application/json' -Body '{}' -TimeoutSec $requestTimeout
                        $cancellationAccepted = $true
                        if ($state.outcome -ne 'running') { $terminal = $true; break }
                    } catch { $result.diagnostics += "Cancellation retry: $($_.Exception.Message)" }
                }
                if ([datetime]::UtcNow -lt $deadline) { Start-Sleep -Milliseconds 250 }
            } while ([datetime]::UtcNow -lt $deadline)
            if (-not $terminal) { $result.errors += 'Cancellation/cleanup timed out; recovery journal was retained.' }
        }
        $started = [Diagnostics.Stopwatch]::GetTimestamp()
        try {
            $null = Invoke-RestMethod -Method Post -Uri "$($Ownership.baseUrl)/client/stop" -ContentType 'application/json' -Body '{}' -TimeoutSec 10
            $stopDetails.stopRequest = 'returned'
        } catch {
            $stopDetails.stopRequest = 'threw'
            $result.errors += "Client shutdown: $($_.Exception.Message)"
        } finally { $stopDetails.stopRequestElapsedMs = [Diagnostics.Stopwatch]::GetElapsedTime($started).TotalMilliseconds }
        $started = [Diagnostics.Stopwatch]::GetTimestamp()
        $deadline = [datetime]::UtcNow.AddSeconds($TimeoutSeconds)
        while ((Get-OwnedClientProcess $Ownership.processId $Ownership.processStartedAtUtc) -and [datetime]::UtcNow -lt $deadline) {
            Start-Sleep -Milliseconds 250
        }
        $present = Get-OwnedClientProcess $Ownership.processId $Ownership.processStartedAtUtc
        $stopDetails.clientWaitElapsedMs = [Diagnostics.Stopwatch]::GetElapsedTime($started).TotalMilliseconds
        $stopDetails.clientWaitEndLookup = if ($present) { 'present' } else { 'notObserved' }
        if ($WrapperReturnPair) { $exitSamples += Get-OriginalExitSample $WrapperReturnPair 'clientWaitEnd' }
        if ($present) {
            $result.errors += 'Owned client did not exit within the shutdown deadline.'
        }
    }

    # Launches use --no-daemon, so this tree cannot contain a shared Gradle daemon.
    # This also handles startup failure before any bridge/PID was published.
    $launcher = Get-OwnedClientProcess $Ownership.launcherProcessId $Ownership.launcherStartedAtUtc
    $client = Get-OwnedClientProcess $Ownership.processId $Ownership.processStartedAtUtc
    if ($launcher -or $client) {
        $operation = $null
        try {
            if ($launcher) {
                if (-not $client -and $Ownership.processId) {
                    $operation = 'launcherGrace'
                    $started = [Diagnostics.Stopwatch]::GetTimestamp()
                    $exited = $launcher.WaitForExit(5000)
                    $stopDetails.launcherGraceElapsedMs = [Diagnostics.Stopwatch]::GetElapsedTime($started).TotalMilliseconds
                    $stopDetails.launcherGrace = if ($exited) { 'returnedTrue' } else { 'returnedFalse' }
                    if ($WrapperReturnPair) { $exitSamples += Get-OriginalExitSample $WrapperReturnPair 'launcherGraceReturn' }
                    $operation = $null
                }
                if (-not $launcher.HasExited) {
                    $result.forced = $true
                    if ($WrapperReturnPair) { $exitSamples += Get-OriginalExitSample $WrapperReturnPair 'beforeLauncherTreeForce' }
                    $operation = 'launcherTreeForce'
                    $started = [Diagnostics.Stopwatch]::GetTimestamp()
                    $launcher.Kill($true)
                    $stopDetails.launcherTreeForceElapsedMs = [Diagnostics.Stopwatch]::GetElapsedTime($started).TotalMilliseconds
                    $stopDetails.launcherTreeForce = 'returned'
                    $operation = 'launcherTreeForceWait'
                    $started = [Diagnostics.Stopwatch]::GetTimestamp()
                    $exited = $launcher.WaitForExit(5000)
                    $stopDetails.launcherTreeForceWaitElapsedMs = [Diagnostics.Stopwatch]::GetElapsedTime($started).TotalMilliseconds
                    $stopDetails.launcherTreeForceWait = if ($exited) { 'returnedTrue' } else { 'returnedFalse' }
                    if ($WrapperReturnPair) { $exitSamples += Get-OriginalExitSample $WrapperReturnPair 'afterLauncherTreeForce' }
                    $operation = $null
                }
            }
            if ($client -and -not $client.HasExited) {
                $result.forced = $true
                if ($WrapperReturnPair) { $exitSamples += Get-OriginalExitSample $WrapperReturnPair 'beforeDirectClientForce' }
                $operation = 'directClientForce'
                $started = [Diagnostics.Stopwatch]::GetTimestamp()
                $client.Kill($true)
                $stopDetails.directClientForceElapsedMs = [Diagnostics.Stopwatch]::GetElapsedTime($started).TotalMilliseconds
                $stopDetails.directClientForce = 'returned'
                $operation = 'directClientForceWait'
                $started = [Diagnostics.Stopwatch]::GetTimestamp()
                $exited = $client.WaitForExit(5000)
                $stopDetails.directClientForceWaitElapsedMs = [Diagnostics.Stopwatch]::GetElapsedTime($started).TotalMilliseconds
                $stopDetails.directClientForceWait = if ($exited) { 'returnedTrue' } else { 'returnedFalse' }
                if ($WrapperReturnPair) { $exitSamples += Get-OriginalExitSample $WrapperReturnPair 'afterDirectClientForce' }
                $operation = $null
            }
        } catch {
            if ($WrapperReturnPair -and $operation -in 'launcherTreeForce','launcherTreeForceWait','directClientForce','directClientForceWait') {
                $exitSamples += Get-OriginalExitSample $WrapperReturnPair 'forceOperationThrew'
            }
            if ($operation) {
                $stopDetails.$operation = 'threw'
                $stopDetails."${operation}ElapsedMs" = [Diagnostics.Stopwatch]::GetElapsedTime($started).TotalMilliseconds
            }
            $result.errors += "Owned process cleanup: $($_.Exception.Message)"
        }
    }
    $present = Get-OwnedClientProcess $Ownership.processId $Ownership.processStartedAtUtc
    $stopDetails.finalClient = if ($present) { 'present' } else { 'notObserved' }
    if (-not $present) {
        $present = Get-OwnedClientProcess $Ownership.launcherProcessId $Ownership.launcherStartedAtUtc
        $stopDetails.finalLauncher = if ($present) { 'present' } else { 'notObserved' }
    }
    if ($present) {
        $result.errors += 'An owned process is still running.'
    }
    $result.ok = $result.errors.Count -eq 0
    if (-not $result.ok) { $result.status = 'error' }
    if ($WrapperReturnPair) {
        $exitSamples += Get-OriginalExitSample $WrapperReturnPair 'finalStop'
        $result | Add-Member -NotePropertyName wrapperReturnObservation -NotePropertyValue ([pscustomobject]@{
            samples = $exitSamples; marker = Read-WrapperReturn $WrapperReturnPair
        })
    }
    return $result
}
