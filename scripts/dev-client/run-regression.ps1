param(
    [string]$WorkspaceRoot = (Resolve-Path "$PSScriptRoot\..\..").Path,
    [ValidateSet("neoforge", "fabric")]
    [string]$Loader = "neoforge",
    [string[]]$Group = @(),
    [string[]]$Suite = @(),
    # Declarative runtime suites share one client; manifest wrappers retain their own lifecycle.
    [string[]]$RegressionSuite = @(),
    # JSON object: suite ID -> exact ordered case IDs. Omitted suites run in full.
    [string]$RegressionSelection,
    [string]$BaseUrl,
    [switch]$KeepClientOpen,
    [string]$ArtifactDirectory = (Join-Path $WorkspaceRoot "build/reports/dev-client-regression"),
    [string]$ReportPath,
    [ValidateSet("fast", "full")]
    [string]$Tier = "fast",
    [int]$TimeoutSeconds = 360,
    [switch]$ContinueOnFailure,
    [switch]$List,
    [string]$CandidateIdentity,
    [string]$RuntimeBuildIdentity,
    [string]$ValidationRunDirectory,
    [string]$ValidationInitScript,
    [string]$DisposableRuntimeDirectory,
    [switch]$CraftingTweaksRuntime,
    [switch]$CuriosRuntime,
    [string]$FlightRecordingSettings,
    [switch]$QuarantineDisposableRuntime,
    [switch]$ObserveWrapperReturn
)

$ErrorActionPreference = "Stop"
$recordFlight = $PSBoundParameters.ContainsKey('FlightRecordingSettings')
if ($ObserveWrapperReturn) {
    foreach ($option in 'BaseUrl','KeepClientOpen','Suite','Group','List','ReportPath','Tier','ContinueOnFailure','RegressionSelection',
            'ValidationRunDirectory','ValidationInitScript','CuriosRuntime','FlightRecordingSettings','QuarantineDisposableRuntime') {
        if ($PSBoundParameters.ContainsKey($option)) { throw "ObserveWrapperReturn cannot be combined with $option." }
    }
    if ($Loader -cne 'neoforge' -or -not $CraftingTweaksRuntime -or $RegressionSuite.Count -ne 1 -or
            $RegressionSuite[0] -cne 'backpack-crafting-tweaks' -or -not $PSBoundParameters.ContainsKey('ArtifactDirectory') -or
            $env:DEV_CLIENT_VALIDATION_RUN_DIRECTORY -or $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT -or $env:GRADLE_EXIT_CONSOLE) {
        throw 'ObserveWrapperReturn requires the full owned NeoForge backpack-crafting-tweaks suite with fresh explicit artifacts and runtime.'
    }
    . "$PSScriptRoot/client-lifecycle.ps1"
    if ($env:JAVA_OPTS -or $env:GRADLE_OPTS -or $env:JAVA_TOOL_OPTIONS -or $env:JDK_JAVA_OPTIONS -or $env:_JAVA_OPTIONS) {
        throw 'ObserveWrapperReturn does not accept JVM or Gradle environment overrides.'
    }
    foreach ($path in $WorkspaceRoot, $ArtifactDirectory, $DisposableRuntimeDirectory, $PSHOME, $env:JAVA_HOME,
            $env:TEMP, $env:TMP, ([Environment]::GetFolderPath('Windows'))) {
        Assert-WrapperReturnPath $path
    }
    if ($env:GRADLE_USER_HOME) { Assert-WrapperReturnPath $env:GRADLE_USER_HOME }
    foreach ($path in $ArtifactDirectory, $DisposableRuntimeDirectory) {
        if ((Test-Path -LiteralPath $path) -or -not [IO.Directory]::Exists([IO.Path]::GetDirectoryName($path))) {
            throw 'ObserveWrapperReturn requires absent output paths with existing parents.'
        }
    }
    $artifactPath = [IO.Path]::GetFullPath($ArtifactDirectory) + '\'
    $runtimePath = [IO.Path]::GetFullPath($DisposableRuntimeDirectory) + '\'
    if (-not [IO.Directory]::Exists($WorkspaceRoot) -or $artifactPath.StartsWith($runtimePath, [StringComparison]::OrdinalIgnoreCase) -or
            $runtimePath.StartsWith($artifactPath, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'ObserveWrapperReturn requires an existing workspace and separate outputs.'
    }
    Assert-WrapperReturnPath (Join-Path $DisposableRuntimeDirectory 'launcher-logs/wrapper-return.cmd')
}
if ($QuarantineDisposableRuntime) {
    foreach ($incompatible in 'BaseUrl','KeepClientOpen','Suite','Group','List','ReportPath','Tier','ContinueOnFailure',
            'ValidationRunDirectory','ValidationInitScript','CraftingTweaksRuntime','CuriosRuntime','FlightRecordingSettings') {
        if ($PSBoundParameters.ContainsKey($incompatible)) { throw "QuarantineDisposableRuntime cannot be combined with $incompatible." }
    }
    if ($Loader -ne 'neoforge' -or $RegressionSuite.Count -ne 1 -or $RegressionSuite[0] -notmatch '\A[A-Za-z0-9_.-]+\z' -or
            [string]::IsNullOrWhiteSpace($RegressionSelection) -or [string]::IsNullOrWhiteSpace($DisposableRuntimeDirectory) -or
            -not [IO.Path]::IsPathFullyQualified($DisposableRuntimeDirectory) -or
            $env:DEV_CLIENT_VALIDATION_RUN_DIRECTORY -or $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT) {
        throw 'QuarantineDisposableRuntime requires one explicit shared NeoForge suite and case, and a fresh absolute runtime.'
    }
}
$curiosManifest = $CuriosRuntime -and $Suite.Count -eq 1 -and $Suite[0] -ceq 'backpack-curios-access' -and
    -not $PSBoundParameters.ContainsKey('RegressionSuite')
if ($CuriosRuntime) {
    $curiosShared = $RegressionSuite.Count -eq 1 -and $RegressionSuite[0] -ceq 'reliquary-curios' -and
        -not $PSBoundParameters.ContainsKey('Suite')
    if ((-not $curiosManifest -and -not $curiosShared) -or $Loader -ne 'neoforge' -or
            -not [IO.Path]::IsPathFullyQualified($DisposableRuntimeDirectory) -or
            (Test-Path -LiteralPath $DisposableRuntimeDirectory) -or
            ($curiosManifest -and [string]::IsNullOrWhiteSpace($ReportPath)) -or
            $PSBoundParameters.ContainsKey('Group') -or $PSBoundParameters.ContainsKey('RegressionSelection') -or
            $PSBoundParameters.ContainsKey('List') -or $PSBoundParameters.ContainsKey('Tier') -or
            $PSBoundParameters.ContainsKey('ContinueOnFailure') -or $PSBoundParameters.ContainsKey('BaseUrl') -or
            $PSBoundParameters.ContainsKey('KeepClientOpen') -or $PSBoundParameters.ContainsKey('CraftingTweaksRuntime') -or
            $recordFlight -or $PSBoundParameters.ContainsKey('ValidationRunDirectory') -or
            $PSBoundParameters.ContainsKey('ValidationInitScript') -or
            $env:DEV_CLIENT_VALIDATION_RUN_DIRECTORY -or $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT) {
        throw 'CuriosRuntime requires exactly backpack-curios-access with ReportPath or unfiltered reliquary-curios, in a fresh owned NeoForge runtime.'
    }
}
if ($recordFlight) {
    if (-not $PSBoundParameters.ContainsKey('RegressionSuite') -or -not $RegressionSuite.Count -or
            @($RegressionSuite -split ',' | Where-Object { [string]::IsNullOrWhiteSpace($_) }).Count -or
            $Loader -ne 'neoforge' -or -not $PSBoundParameters.ContainsKey('DisposableRuntimeDirectory')) {
        throw 'FlightRecordingSettings requires an explicit NeoForge RegressionSuite and fresh disposable runtime.'
    }
}
if ($CraftingTweaksRuntime -and -not $PSBoundParameters.ContainsKey('DisposableRuntimeDirectory')) {
    throw 'CraftingTweaksRuntime requires a disposable owned shared RegressionSuite launch.'
}
if ($recordFlight) {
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
if ($PSBoundParameters.ContainsKey('DisposableRuntimeDirectory') -and -not $curiosManifest) {
    if ([string]::IsNullOrWhiteSpace($DisposableRuntimeDirectory) -or -not $RegressionSuite.Count -or
            $PSBoundParameters.ContainsKey('Suite') -or $PSBoundParameters.ContainsKey('Group') -or
            $PSBoundParameters.ContainsKey('List') -or $PSBoundParameters.ContainsKey('ReportPath') -or
            $PSBoundParameters.ContainsKey('Tier') -or $PSBoundParameters.ContainsKey('ContinueOnFailure') -or
            $PSBoundParameters.ContainsKey('BaseUrl') -or $KeepClientOpen -or
            $PSBoundParameters.ContainsKey('ValidationRunDirectory') -or $PSBoundParameters.ContainsKey('ValidationInitScript') -or
            $env:DEV_CLIENT_VALIDATION_RUN_DIRECTORY -or $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT) {
        throw 'DisposableRuntimeDirectory requires an owned shared RegressionSuite launch without manifest, BaseUrl, KeepClientOpen, or validation-runtime options.'
    }
}
if ($ReportPath) {
    if ($RegressionSuite.Count -gt 0 -or $List) { throw 'ReportPath is for terminal manifest runs, not declarative suites or listing.' }
    if (-not [System.IO.Path]::IsPathFullyQualified($ReportPath) -or (Test-Path -LiteralPath $ReportPath)) {
        throw 'ReportPath must be a new absolute file path; existing evidence is preserved.'
    }
}
if ([bool]$ValidationRunDirectory -ne [bool]$ValidationInitScript) { throw 'Validation runtime directory and init script must be supplied together.' }
if ($ValidationRunDirectory) {
    $env:DEV_CLIENT_VALIDATION_RUN_DIRECTORY = $ValidationRunDirectory
    $env:DEV_CLIENT_VALIDATION_INIT_SCRIPT = $ValidationInitScript
}
$manifestPath = Join-Path $PSScriptRoot "regression-suites.json"
$tierRanks = @{ fast = 0; full = 1 }
$runner = [pscustomobject]@{
    script = "scripts/dev-client/run-regression.ps1"
    version = 1
    procedure = "manifest-selected-suite-sequential-execution"
}
$runIdentity = [pscustomobject]@{
    controllerRunId = [guid]::NewGuid().ToString()
    startedAtUtc = (Get-Date).ToUniversalTime().ToString("o")
}
$scriptInvocation = $MyInvocation
$secretValues = [System.Collections.Generic.List[string]]::new()

function Add-SensitiveValues {
    param([object]$Value, [switch]$Sensitive)

    if ($null -eq $Value) { return }
    if ($Value -is [string] -or $Value.GetType().IsValueType) {
        if ($Sensitive -and -not [string]::IsNullOrEmpty([string]$Value) -and -not $secretValues.Contains([string]$Value)) {
            $secretValues.Add([string]$Value)
        }
        return
    }
    if ($Value -is [System.Collections.IDictionary]) {
        foreach ($entry in $Value.GetEnumerator()) {
            Add-SensitiveValues -Value $entry.Value -Sensitive:($Sensitive -or ([string]$entry.Key -match "(?i)(token|secret|password|key)"))
        }
        return
    }
    if ($Value -is [pscustomobject]) {
        foreach ($property in $Value.PSObject.Properties) {
            Add-SensitiveValues -Value $property.Value -Sensitive:($Sensitive -or ($property.Name -match "(?i)(token|secret|password|key)"))
        }
        return
    }
    if ($Value -is [System.Collections.IEnumerable] -and $Value -isnot [string]) {
        foreach ($item in $Value) { Add-SensitiveValues -Value $item -Sensitive:$Sensitive }
        return
    }
    if ($Sensitive -and -not [string]::IsNullOrEmpty([string]$Value) -and -not $secretValues.Contains([string]$Value)) {
        $secretValues.Add([string]$Value)
    }
}

function ConvertTo-SanitizedText {
    param([AllowNull()][object]$Value)

    if ($null -eq $Value) { return $null }
    $text = [string]$Value
    foreach ($secret in @($secretValues | Sort-Object Length -Descending)) { $text = $text.Replace($secret, "[REDACTED]") }
    $sensitiveName = "(?:api[-_]?key|access[-_]?token|token|secret|password|key)"
    $text = [regex]::Replace($text, "(?i)([a-z][a-z0-9+.-]*://)[^/@\s]+@", '${1}[REDACTED]@')
    $text = [regex]::Replace($text, "(?i)([`"']?$sensitiveName[`"']?\s*:\s*[`"'])[^`"']*([`"'])", '${1}[REDACTED]${2}')
    $text = [regex]::Replace($text, "(?i)((?<![\w-])$sensitiveName(?![\w-])\s*(?:=|:)\s*)(?:`"[^`"]*`"|'[^']*'|[^\s,;\)\}\]\&]+)", '${1}[REDACTED]')
    return [regex]::Replace($text, "([?&])([^?&=]+)=([^&]*)", [System.Text.RegularExpressions.MatchEvaluator]{
            param($match)
            $name = [uri]::UnescapeDataString($match.Groups[2].Value)
            if ($name -match "(?i)(token|secret|password|key)") {
                return "$($match.Groups[1].Value)$($match.Groups[2].Value)=[REDACTED]"
            }
            return $match.Value
        })
}

function Test-PowerShellStreamRecord {
    param([object]$Value)

    return $Value -is [System.Management.Automation.ErrorRecord] -or
        $Value -is [System.Management.Automation.WarningRecord] -or
        $Value -is [System.Management.Automation.VerboseRecord] -or
        $Value -is [System.Management.Automation.DebugRecord] -or
        $Value -is [System.Management.Automation.InformationRecord] -or
        $Value -is [System.Management.Automation.ProgressRecord]
}

function ConvertTo-SanitizedStreamDiagnostic {
    param([Parameter(Mandatory = $true)] [object]$Record)

    if ($Record -is [System.Management.Automation.ErrorRecord]) {
        $message = if (-not [string]::IsNullOrWhiteSpace($Record.ErrorDetails.Message)) { $Record.ErrorDetails.Message } else { $Record.Exception.Message }
        return [pscustomobject]@{ stream = "error"; message = ConvertTo-SanitizedText $message }
    }
    if ($Record -is [System.Management.Automation.InformationRecord]) {
        return [pscustomobject]@{ stream = "information"; message = ConvertTo-SanitizedText $Record.MessageData }
    }
    if ($Record -is [System.Management.Automation.ProgressRecord]) {
        return [pscustomobject]@{ stream = "progress"; message = ConvertTo-SanitizedText $Record.StatusDescription }
    }
    $stream = if ($Record -is [System.Management.Automation.WarningRecord]) { "warning" } elseif ($Record -is [System.Management.Automation.VerboseRecord]) { "verbose" } else { "debug" }
    return [pscustomobject]@{ stream = $stream; message = ConvertTo-SanitizedText $Record.Message }
}

function Copy-SanitizedTelemetry {
    param([object]$Value)

    if ($null -eq $Value) {
        return $null
    }
    Add-SensitiveValues $Value
    if ($Value -is [string]) { return ConvertTo-SanitizedText $Value }
    if ($Value.GetType().IsValueType) { return $Value }
    if ($Value -is [System.Collections.IDictionary]) {
        $copy = [ordered]@{}
        foreach ($entry in $Value.GetEnumerator()) {
            if ([string]$entry.Key -match "(?i)(token|secret|password|key)") {
                continue
            }
            $copy[$entry.Key] = Copy-SanitizedTelemetry $entry.Value
        }
        return $copy
    }
    if ($Value -is [pscustomobject]) {
        $copy = [ordered]@{}
        foreach ($property in $Value.PSObject.Properties) {
            if ($property.Name -match "(?i)(token|secret|password|key)") {
                continue
            }
            $copy[$property.Name] = Copy-SanitizedTelemetry $property.Value
        }
        return [pscustomobject]$copy
    }
    if ($Value -is [System.Collections.IEnumerable] -and $Value -isnot [string]) {
        return ,@($Value | ForEach-Object { Copy-SanitizedTelemetry $_ })
    }
    return $Value
}

function Get-InvocationProvenance {
    $boundParameters = [ordered]@{}
    if ($null -ne $scriptInvocation.BoundParameters) {
        Add-SensitiveValues $scriptInvocation.BoundParameters
        foreach ($parameter in @($scriptInvocation.BoundParameters.GetEnumerator() | Sort-Object Key)) {
            $boundParameters[$parameter.Key] = Copy-SanitizedTelemetry $parameter.Value
        }
    }
    $parametersJson = $boundParameters | ConvertTo-Json -Compress -Depth 8
    return [pscustomobject]@{
        source = "sanitized-bound-parameters"
        command = "$($runner.script) $parametersJson"
        boundParameters = $boundParameters
    }
}

function Assert-Accounting {
    param([Parameter(Mandatory = $true)] [object]$Accounting)

    if ($Accounting.selected -lt 0 -or $Accounting.attempted -lt 0 -or $Accounting.passed -lt 0 -or
            $Accounting.failed -lt 0 -or $Accounting.skipped -lt 0 -or $Accounting.notRun -lt 0 -or
            $Accounting.selected -ne ($Accounting.passed + $Accounting.failed + $Accounting.skipped + $Accounting.notRun) -or
            $Accounting.attempted -ne ($Accounting.passed + $Accounting.failed + $Accounting.skipped)) {
        throw (ConvertTo-SanitizedText "Internal regression accounting inconsistency: $($Accounting | ConvertTo-Json -Compress)")
    }
}

function Save-RegressionReport {
    param([object]$Summary)
    if (-not $ReportPath) { return }
    [System.IO.Directory]::CreateDirectory([System.IO.Path]::GetDirectoryName($ReportPath)) | Out-Null
    $bytes = [System.Text.Encoding]::UTF8.GetBytes(($Summary | ConvertTo-Json -Depth 100))
    $stream = [System.IO.File]::Open($ReportPath, [System.IO.FileMode]::CreateNew, [System.IO.FileAccess]::Write, [System.IO.FileShare]::None)
    try { $stream.Write($bytes, 0, $bytes.Length) } finally { $stream.Dispose() }
}

function Write-RegressionFailureSummary {
    param([Parameter(Mandatory = $true)] [string]$Message, [object[]]$Results = @(), [int]$Selected = 0, [object]$Selection = $null)

    $accounting = [pscustomobject]@{
        selected = $Selected
        attempted = $Results.Count
        passed = @($Results | Where-Object { $_.outcome -eq "passed" }).Count
        failed = @($Results | Where-Object { $_.outcome -eq "failed" }).Count
        skipped = @($Results | Where-Object { $_.outcome -eq "skipped" }).Count
        notRun = $Selected - $Results.Count
    }
    Assert-Accounting -Accounting $accounting
    $runIdentity | Add-Member -NotePropertyName finishedAtUtc -NotePropertyValue ((Get-Date).ToUniversalTime().ToString("o")) -Force
    $summary = [pscustomobject]@{
        ok = $false
        protocolVersion = if ($null -ne $manifest) { $manifest.protocolVersion } else { $null }
        loader = $Loader
        tier = $Tier
        groups = $Group
        requestedSuites = $Suite
        passed = $accounting.passed
        failed = $accounting.failed
        runner = $runner
        runIdentity = $runIdentity
        bindings = [pscustomobject]@{ candidateIdentity = $CandidateIdentity; runtimeBuildIdentity = $RuntimeBuildIdentity }
        selection = $Selection
        accounting = $accounting
        results = $Results
        error = ConvertTo-SanitizedText $Message
    }
    $summary = Copy-SanitizedTelemetry $summary
    Save-RegressionReport -Summary $summary
    $summary
    throw (ConvertTo-SanitizedText $Message)
}

function Test-SuiteMatches {
    param([object]$Candidate)

    if (@($Candidate.loaders) -notcontains $Loader) {
        return $false
    }
    if ($Suite.Count -gt 0) {
        return $Suite -contains $Candidate.id
    }
    if ($tierRanks[$Candidate.tier] -gt $tierRanks[$Tier]) {
        return $false
    }
    if ($Group.Count -eq 0) {
        return $true
    }
    return @($Candidate.groups | Where-Object { $Group -contains $_ }).Count -gt 0
}

function Wait-PreviousAutomationClientStopped {
    $discoveryPath = if ($env:DEV_CLIENT_VALIDATION_RUN_DIRECTORY) {
        Join-Path $env:DEV_CLIENT_VALIDATION_RUN_DIRECTORY 'dev-client-automation.json'
    } else { Join-Path $WorkspaceRoot 'workspace\run\dev-client-automation.json' }
    if (-not (Test-Path -LiteralPath $discoveryPath -PathType Leaf)) {
        return
    }

    $discovery = Get-Content -LiteralPath $discoveryPath -Raw | ConvertFrom-Json
    $processId = [int]$discovery.processId
    if ($processId -le 0) {
        return
    }

    $process = Get-Process -Id $processId -ErrorAction SilentlyContinue
    if ($null -ne $process -and -not $process.WaitForExit($TimeoutSeconds * 1000)) {
        throw "Timed out waiting for prior dev client process $processId to stop."
    }
}

function Assert-QuarantinePath {
    param([string]$Path, [switch]$MustExist, [switch]$MustBeAbsent)
    if ($Path -notmatch '\A[A-Za-z]:[\\/][^\\/:*?"<>|%!^]+(?:[\\/][^\\/:*?"<>|%!^]+)*\z') { throw 'Quarantine requires canonical drive-local paths.' }
    $resolved = $Path.Replace('/', '\')
    if ($resolved -cne [IO.Path]::GetFullPath($resolved)) { throw 'Quarantine path is not canonical.' }
    $parent = [IO.Path]::GetPathRoot($resolved)
    $drive = [IO.DriveInfo]::new($parent)
    if ($drive.DriveType -ne [IO.DriveType]::Fixed) { throw 'Quarantine requires a fixed local drive.' }
    $components = $resolved.Substring($parent.Length).Split('\')
    for ($i = 0; $i -lt $components.Count; $i++) {
        $name = $components[$i]
        if ($name -match '[\x00-\x1f~]|[ .]\z|\A(?:CON|PRN|AUX|NUL|COM[1-9¹²³]|LPT[1-9¹²³])(?:\.|\z)') {
            throw 'Quarantine path contains an ambiguous component.'
        }
        $pathEntry = [IO.Path]::Combine($parent, $name)
        $entries = @([IO.DirectoryInfo]::new($parent).EnumerateFileSystemInfos() | Where-Object Name -EQ $name)
        if ($entries.Count -eq 0 -and $i -eq $components.Count - 1 -and -not $MustExist) { return $resolved }
        if ($entries.Count -ne 1 -or ($i -eq $components.Count - 1 -and $MustBeAbsent) -or
                $entries[0].Name -cne $name -or $entries[0] -isnot [IO.DirectoryInfo] -or
                ($entries[0].Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            throw 'Quarantine path is occupied, aliased, missing, or a reparse point.'
        }
        $parent = $pathEntry
    }
    return $resolved
}

function Write-QuarantineReceipt {
    param([string]$Path, [object]$Fields)
    $null = Assert-QuarantinePath ([IO.Path]::GetDirectoryName($Path)) -MustExist
    $bytes = [Text.Encoding]::UTF8.GetBytes(($Fields | ConvertTo-Json -Depth 8 -Compress))
    $file = [IO.File]::Open($Path, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
    try { $file.Write($bytes, 0, $bytes.Length); $file.Flush($true) } finally { $file.Dispose() }
}

function Get-QuarantineVolume {
    param([string]$Path)
    $driveLetter = [IO.Path]::GetPathRoot($Path).Substring(0, 2)
    # A drive-letter substitution is not a mounted local volume identity.
    $volumes = @(Get-CimInstance Win32_Volume -Filter "DriveLetter = '$driveLetter'")
    if ($volumes.Count -ne 1 -or $volumes[0].DriveType -ne 3 -or -not $volumes[0].DeviceID) {
        throw 'Quarantine requires an identifiable fixed local volume, not a drive alias.'
    }
    return [string]$volumes[0].DeviceID
}

function Test-QuarantineOwner {
    param([object]$Handoff, [switch]$Exited)
    try {
        if (-not $Handoff.established -or -not $Handoff.client -or -not $Handoff.launcher) { return $false }
        foreach ($entry in @(
                @{ process = $Handoff.client; id = $Handoff.ownership.processId; start = $Handoff.ownership.processStartedAtUtc },
                @{ process = $Handoff.launcher; id = $Handoff.ownership.launcherProcessId; start = $Handoff.ownership.launcherStartedAtUtc })) {
            if ($entry.process.Id -ne $entry.id -or $entry.process.StartTime.ToUniversalTime().Ticks -ne ([datetime]$entry.start).ToUniversalTime().Ticks -or
                    $entry.process.HasExited -ne [bool]$Exited -or ($Exited -and $entry.process.ExitCode -ne 0)) { return $false }
        }
        return $true
    } catch { return $false }
}

function Complete-DisposableQuarantine {
    param([object]$Handoff, [string]$Directory, [string]$Destination, [string]$StopProof, [string]$Volume)
    function Read-MatchingAllocation {
        param([string]$ExpectedState = 'active')
        if ((Get-QuarantineVolume $Handoff.runtime.directory) -cne $Volume) { throw 'Quarantine volume identity changed.' }
        $null = Assert-QuarantinePath $Handoff.runtime.directory -MustExist
        $null = Assert-QuarantinePath $Directory -MustExist
        $null = Assert-QuarantinePath $Destination -MustBeAbsent
        $manifestPath = Join-Path $Handoff.runtime.directory 'dev-client-disposable-runtime.json'
        $file = Get-Item -LiteralPath $manifestPath -Force
        if ($file -isnot [IO.FileInfo] -or ($file.Attributes -band [IO.FileAttributes]::ReparsePoint)) { throw 'Quarantine manifest is not a regular file.' }
        $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
        if ($manifest.state -cne $ExpectedState -or $manifest.path -cne $DisposableRuntimeDirectory -or
                $manifest.path -cne $Handoff.runtime.directory -or $manifest.id -cne $Handoff.runtime.id -or
                $manifest.worldName -cne $Handoff.runtime.worldName) { throw 'Quarantine allocation identity does not match.' }
        return $manifest
    }
    $null = Read-MatchingAllocation
    $normalExit = $StopProof -cne 'start-not-attempted'
    if ($normalExit -and -not (Test-QuarantineOwner $Handoff -Exited)) { throw 'Original process exit proof no longer matches.' }
    Write-QuarantineReceipt (Join-Path $Directory 'quarantine-intent.json') ([ordered]@{
        state = 'intent'; stopProof = $StopProof; runtimeId = $Handoff.runtime.id
        source = $Handoff.runtime.directory; destination = $Destination
        client = if ($normalExit) { @{ id = $Handoff.client.Id; startedAtUtc = $Handoff.ownership.processStartedAtUtc; exitCode = $Handoff.client.ExitCode } }
        launcher = if ($normalExit) { @{ id = $Handoff.launcher.Id; startedAtUtc = $Handoff.ownership.launcherStartedAtUtc; exitCode = $Handoff.launcher.ExitCode } }
    })
    $manifest = Read-MatchingAllocation
    Write-QuarantineReceipt (Join-Path $Handoff.runtime.directory 'dev-client-disposable-runtime.quarantined') @{ state = 'disabled' }
    $manifest.state = 'quarantined'
    $manifestPath = Join-Path $Handoff.runtime.directory 'dev-client-disposable-runtime.json'
    $replacement = Join-Path $Handoff.runtime.directory ("quarantine-manifest-$([guid]::NewGuid().ToString('N')).tmp")
    Write-QuarantineReceipt $replacement $manifest
    $null = Read-MatchingAllocation
    [IO.File]::Move($replacement, $manifestPath, $true)
    $null = Read-MatchingAllocation 'quarantined'
    [IO.Directory]::Move($Handoff.runtime.directory, $Destination)
    Write-QuarantineReceipt (Join-Path $Directory 'quarantine-complete.json') @{ state = 'moved'; runtimeId = $Handoff.runtime.id; destination = $Destination }
}

function Invoke-SharedRegression {
    $runner.procedure = 'runtime-suite-shared-client-sequential-execution'
    # Comma-separated IDs also work with pwsh -File, whose native CLI cannot bind array expressions.
    $RegressionSuite = @($RegressionSuite | ForEach-Object { $_.Split(',') })
    if ($Suite.Count -or $Group.Count -or $List) { throw "RegressionSuite cannot be combined with manifest Suite, Group or List selection." }
    if (@($RegressionSuite | Where-Object { [string]::IsNullOrWhiteSpace($_) }).Count -or @($RegressionSuite | Select-Object -Unique).Count -ne $RegressionSuite.Count) {
        throw "RegressionSuite requires distinct nonempty runtime suite IDs."
    }
    . "$PSScriptRoot/client-lifecycle.ps1"
    $caseSelection = @{}
    if ($scriptInvocation.BoundParameters.ContainsKey('RegressionSelection')) {
        $caseSelection = ConvertFrom-Json -InputObject $RegressionSelection -AsHashtable
        if ($caseSelection -isnot [System.Collections.IDictionary]) { throw 'RegressionSelection must be a JSON object.' }
        foreach ($entry in $caseSelection.GetEnumerator()) {
            $ids = $entry.Value
            if ($entry.Key -cnotin $RegressionSuite -or $ids -isnot [array] -or $ids.Count -eq 0 -or
                @($ids | Where-Object { $_ -isnot [string] -or [string]::IsNullOrWhiteSpace($_) }).Count -or
                [System.Collections.Generic.HashSet[string]]::new([string[]]$ids, [System.StringComparer]::Ordinal).Count -ne $ids.Count) {
                throw 'RegressionSelection needs requested suite IDs and distinct nonempty case-ID arrays.'
            }
        }
    }
    $directory = Join-Path $ArtifactDirectory $runIdentity.controllerRunId
    if ($QuarantineDisposableRuntime) {
        if ($caseSelection.Count -ne 1 -or -not $caseSelection.Contains($RegressionSuite[0]) -or $caseSelection[$RegressionSuite[0]].Count -ne 1) {
            throw 'QuarantineDisposableRuntime requires exactly one explicit case.'
        }
        $DisposableRuntimeDirectory = Assert-QuarantinePath $DisposableRuntimeDirectory -MustBeAbsent
        $destination = Assert-QuarantinePath "$DisposableRuntimeDirectory.quarantined" -MustBeAbsent
        $artifactRoot = Assert-QuarantinePath $ArtifactDirectory
        $WorkspaceRoot = Assert-QuarantinePath $WorkspaceRoot -MustExist
        if ([IO.Path]::GetPathRoot($artifactRoot) -cne [IO.Path]::GetPathRoot($DisposableRuntimeDirectory) -or
                [IO.Path]::GetPathRoot($WorkspaceRoot) -cne [IO.Path]::GetPathRoot($DisposableRuntimeDirectory)) {
            throw 'Quarantine runtime, workspace and artifact paths must use the same local drive.'
        }
        foreach ($runtimePath in $DisposableRuntimeDirectory, $destination) {
            if ($artifactRoot -ieq $runtimePath -or $artifactRoot.StartsWith("$runtimePath\", [StringComparison]::OrdinalIgnoreCase) -or
                    $runtimePath.StartsWith("$artifactRoot\", [StringComparison]::OrdinalIgnoreCase)) { throw 'Quarantine artifacts and runtime must not overlap.' }
        }
        $directory = Join-Path $artifactRoot $runIdentity.controllerRunId
        $volume = Get-QuarantineVolume $DisposableRuntimeDirectory
        if (!(Test-Path -LiteralPath $artifactRoot)) { $null = New-Item -ItemType Directory -Path $artifactRoot }
        $null = Assert-QuarantinePath $directory -MustBeAbsent
        $null = New-Item -ItemType Directory -Path $directory
        $null = Assert-QuarantinePath $directory -MustExist
    } else {
        $null = New-Item -ItemType Directory -Force -Path $directory
    }
    $results = @(); $ownership = $null; $failure = $null
    $handoff = $null; $startupError = $null; $quarantineProof = $null
    $wrapperReturnPair = $null
    try {
        if ([string]::IsNullOrWhiteSpace($BaseUrl)) {
            $runtimeArguments = @{}
            if ($DisposableRuntimeDirectory) { $runtimeArguments.DisposableRuntimeDirectory = $DisposableRuntimeDirectory }
            if ($CraftingTweaksRuntime) { $runtimeArguments.CraftingTweaksRuntime = $true }
            if ($CuriosRuntime) { $runtimeArguments.CuriosRuntime = $true }
            if ($recordFlight) { $runtimeArguments.FlightRecordingSettings = $FlightRecordingSettings }
            if ($QuarantineDisposableRuntime) {
                try {
                    $launch = & "$PSScriptRoot/start-and-ready.ps1" -WorkspaceRoot $WorkspaceRoot -Loader $Loader -MinimalRuntime -SkipRecipeViewerReady -CloseOnExit -TimeoutSeconds $TimeoutSeconds -QuarantineDisposableRuntime @runtimeArguments
                } catch {
                    $startupError = $_
                    $handoff = $_.Exception.Data['DisposableLaunchHandoff']
                    throw
                }
                $handoff = $launch.quarantineHandoff
                if (-not (Test-QuarantineOwner $handoff)) { throw 'Quarantine requires both live original launch handles.' }
            } elseif ($ObserveWrapperReturn) {
                $launch = & "$PSScriptRoot/start-and-ready.ps1" -WorkspaceRoot $WorkspaceRoot -Loader $Loader -MinimalRuntime -SkipRecipeViewerReady -CloseOnExit -TimeoutSeconds $TimeoutSeconds -ObserveWrapperReturn @runtimeArguments
                $wrapperReturnPair = $launch.wrapperReturnPair
            } else {
                $captured = @(& "$PSScriptRoot/start-and-ready.ps1" -WorkspaceRoot $WorkspaceRoot -Loader $Loader -MinimalRuntime -SkipRecipeViewerReady -CloseOnExit -KeepClientOpen:$KeepClientOpen -TimeoutSeconds $TimeoutSeconds @runtimeArguments *>&1)
                $launchRecords = @($captured | Where-Object { -not (Test-PowerShellStreamRecord $_) })
                $launchErrors = @($captured | Where-Object { $_ -is [System.Management.Automation.ErrorRecord] })
                if ($launchErrors.Count -or $launchRecords.Count -ne 1) { throw "Shared-client launch failed or did not return exactly one launch record: $($launchErrors -join '; ')" }
                $launch = $launchRecords[0]
            }
            $ownership = $launch.ownership; $BaseUrl = $launch.baseUrl
            if ($QuarantineDisposableRuntime) {
                Write-QuarantineReceipt (Join-Path $directory 'client-ownership.json') @{
                    launcherProcessId = $ownership.launcherProcessId; launcherStartedAtUtc = $ownership.launcherStartedAtUtc
                    processId = $ownership.processId; processStartedAtUtc = $ownership.processStartedAtUtc
                }
            } else {
                $ownership | ConvertTo-Json -Depth 16 | Set-Content -LiteralPath (Join-Path $directory 'client-ownership.json') -Encoding utf8
            }
        }
        foreach ($id in $RegressionSuite) {
            Write-Host "Running suite $id"
            $suiteDirectory = Join-Path $directory ([guid]::NewGuid().ToString('N'))
            $casePath = Join-Path $suiteDirectory (($id -replace '[^A-Za-z0-9_.-]', '_') + '.json')
            $errorMessage = $null
            $caseArguments = @{}
            if ($caseSelection.Contains($id)) { $caseArguments.Tests = [string[]]$caseSelection[$id] }
            try {
                $null = & "$PSScriptRoot/regression.ps1" -WorkspaceRoot $WorkspaceRoot -Suite $id @caseArguments -BaseUrl $BaseUrl -KeepClientOpen -TimeoutSeconds $TimeoutSeconds -ArtifactDirectory $suiteDirectory -CandidateIdentity $CandidateIdentity -RuntimeBuildIdentity $RuntimeBuildIdentity
            } catch { $errorMessage = ConvertTo-SanitizedText $_.Exception.Message }
            $product = if (Test-Path -LiteralPath $casePath) { Get-Content -LiteralPath $casePath -Raw | ConvertFrom-Json -Depth 64 } else { $null }
            # A suite with only passed cases and qualified unavailable cases may continue; retain its native result unchanged.
            $qualifiedSkip = $false
            if ($null -ne $product -and $product.suiteId -eq $id -and $product.outcome -eq 'skipped') {
                $counts = $product.accounting
                $names = 'selected','attempted','passed','skipped','failed','error','blocked','cancelled','notRun'
                $validCounts = @($names | Where-Object {
                    $value = $counts.$_
                    $null -eq $value -or $value -isnot [long] -or $value -lt 0
                }).Count -eq 0
                $selectedIds = @($product.selection.testIds)
                $caseResults = @($product.results)
                if ($validCounts -and $counts.selected -gt 0 -and $counts.skipped -gt 0 -and
                    $counts.attempted -eq $counts.selected -and $counts.passed + $counts.skipped -eq $counts.selected -and
                    $counts.failed -eq 0 -and $counts.error -eq 0 -and $counts.blocked -eq 0 -and
                    $counts.cancelled -eq 0 -and $counts.notRun -eq 0 -and
                    $selectedIds.Count -eq $counts.selected -and $caseResults.Count -eq $counts.selected -and
                    @($selectedIds | Where-Object { $_ -isnot [string] -or [string]::IsNullOrWhiteSpace($_) }).Count -eq 0 -and
                    @($selectedIds | Select-Object -Unique).Count -eq $counts.selected) {
                    $passedCases = 0; $skippedCases = 0; $validCases = $true
                    for ($index = 0; $index -lt $caseResults.Count; $index++) {
                        $case = $caseResults[$index]
                        if ($case.suiteId -ne $id -or $case.testId -ne $selectedIds[$index]) { $validCases = $false; break }
                        if ($case.outcome -eq 'passed' -and $case.ok -eq $true) { $passedCases++; continue }
                        if ($case.outcome -ne 'skipped' -or $case.category -ne 'expectedUnavailable' -or $case.ok -ne $false -or
                            @($case.missingRequirements).Count -eq 0 -or
                            @($case.missingRequirements | Where-Object {
                                $_ -isnot [string] -or [string]::IsNullOrWhiteSpace($_) -or $_ -notin @($case.effectiveRequirements)
                            }).Count -gt 0) { $validCases = $false; break }
                        $skippedCases++
                    }
                    $qualifiedSkip = $validCases -and $passedCases -eq $counts.passed -and $skippedCases -eq $counts.skipped
                }
            }
            $outcome = if ($qualifiedSkip) { 'skipped' } elseif ($errorMessage -or $null -eq $product -or -not $product.ok) { 'failed' } else { 'passed' }
            if ($CuriosRuntime) {
                $counts = $product.accounting
                $expectedCounts = @{ selected = 1; attempted = 1; passed = 1; skipped = 0; failed = 0; error = 0; blocked = 0; cancelled = 0; notRun = 0 }
                $invalidCounts = @($expectedCounts.Keys | Where-Object { $counts.$_ -isnot [long] -or $counts.$_ -ne $expectedCounts[$_] })
                if ($outcome -ne 'passed' -or $product.outcome -cne 'passed' -or
                        $product.ok -isnot [bool] -or $product.suiteId -cne 'reliquary-curios' -or $invalidCounts.Count -ne 0 -or
                        @($product.results).Count -ne 1 -or $product.results[0].testId -cne 'capabilities-and-worn-cloak' -or
                        $product.results[0].outcome -cne 'passed' -or $product.results[0].ok -isnot [bool] -or -not $product.results[0].ok) {
                    $outcome = 'failed'
                    if (-not $errorMessage) { $errorMessage = 'Curios requires the complete, passing worn-cloak proof; skips do not qualify.' }
                }
            }
            $results += [pscustomobject]@{ id = $id; outcome = $outcome; json = $(if ($product) { $casePath } else { $null }); error = $errorMessage }
            # Framework terminal results already include journal cleanup. Do not inspect/reset its world here.
            Write-Host "${id}: $outcome; report: $casePath"
            if ($outcome -eq 'failed' -and -not $ContinueOnFailure) { break }
        }
    } catch { $failure = if ($startupError) { 'Disposable startup failed.' } else { ConvertTo-SanitizedText $_.Exception.Message } }
    finally {
        if ($QuarantineDisposableRuntime) {
            try {
                if ($startupError) {
                    $initial = $handoff.initialCleanup
                    $startupCauses = 'allocation','launch-preparation','process-start','bridge-discovery','bridge-capabilities','world-readiness'
                    $cleanupCauses = 'no-owned-process','raw-cleanup-returned','raw-cleanup-failed','initial-stop-threw',
                        'stop-identity-unproven','stop-request-failed','stop-not-acknowledged','stop-normal-exit-unproven','stop-normal-exit','stop-fallback-failed'
                    Write-QuarantineReceipt (Join-Path $directory 'startup-lifecycle.json') ([ordered]@{
                        startupFailed = $true; directoryCreated = [bool]$handoff.allocation.directoryCreated
                        manifestComplete = [bool]$handoff.allocation.manifestComplete; startAttempted = [bool]$handoff.startAttempted
                        launcherCaptured = $null -ne $handoff.launcher; established = [bool]$handoff.established
                        runtimePath = $handoff.allocation.path; runtimeId = $handoff.allocation.id; worldName = $handoff.allocation.worldName
                        startupCause = if ($handoff.startupCause -cin $startupCauses) { $handoff.startupCause } else { 'startup-unclassified' }
                        initialCleanupCause = if ($handoff.initialCleanupCause -cin $cleanupCauses) { $handoff.initialCleanupCause } else { 'initial-cleanup-unclassified' }
                        stage = if ($handoff.established) { 'established' } elseif ($handoff.launcher) { 'raw-launcher' }
                            elseif ($handoff.startAttempted) { 'attempted-without-handle' }
                            elseif ($handoff.allocation.manifestComplete) { 'allocated-before-start' } else { 'incomplete-allocation' }
                        initialCleanupOk = $initial.ok -eq $true; initialCleanupForced = $initial.forced -eq $true
                        initialCleanupErrorCount = @($initial.errors | Where-Object { $_ }).Count
                    })
                    if ($handoff.allocation.manifestComplete -and -not $handoff.startAttempted) {
                        $quarantineProof = 'start-not-attempted'
                    } elseif ($handoff.established -and $initial.ok -and -not $initial.forced -and $initial.cause -ceq 'stop-normal-exit' -and
                            (Test-QuarantineOwner $handoff -Exited)) {
                        $quarantineProof = 'original-handles-normal-exit'
                    } elseif ($handoff.established -and -not $initial.forced -and (Test-QuarantineOwner $handoff)) {
                        try { $recovery = & $handoff.stopOriginal $handoff.client $handoff.launcher $handoff.ownership 10 }
                        catch { $recovery = [pscustomobject]@{ ok = $false; forced = $false; cause = 'recovery-threw' } }
                        Write-QuarantineReceipt (Join-Path $directory 'startup-recovery.json') @{
                            ok = [bool]$recovery.ok; forced = [bool]$recovery.forced; errorCount = [int](-not $recovery.ok)
                        }
                        if ($recovery.ok -and -not $recovery.forced -and $recovery.cause -ceq 'stop-normal-exit' -and (Test-QuarantineOwner $handoff -Exited)) {
                            $quarantineProof = 'original-handles-normal-exit-after-recovery'
                        }
                    }
                } elseif ($ownership -and (Test-QuarantineOwner $handoff)) {
                    $terminal = $false
                    try {
                        $status = Invoke-RestMethod -Method Get -Uri "$($handoff.ownership.baseUrl)/regression/status" -TimeoutSec 10
                        $terminal = $status.outcome -cin 'passed','failed','error','skipped','blocked','cancelled'
                    } catch { }
                    if ($terminal) {
                        $lifecycle = & $handoff.stopOriginal $handoff.client $handoff.launcher $handoff.ownership $TimeoutSeconds
                        Write-QuarantineReceipt (Join-Path $directory 'client-lifecycle.json') @{
                            ok = [bool]$lifecycle.ok; forced = [bool]$lifecycle.forced; cancellationRequested = $false
                            errorCount = [int](-not $lifecycle.ok); diagnosticCount = 0
                        }
                        if ($lifecycle.ok -and -not $lifecycle.forced -and $lifecycle.cause -ceq 'stop-normal-exit' -and
                                (Test-QuarantineOwner $handoff -Exited)) {
                            $quarantineProof = 'original-handles-normal-exit'
                        }
                    } elseif (Test-QuarantineOwner $handoff) {
                        # Preserve cancellation and journal recovery for a nonterminal or
                        # unconfirmed case, but a legacy fallback can never prove a move.
                        $fallback = Stop-OwnedClient -Ownership $ownership -TimeoutSeconds $TimeoutSeconds
                        Write-QuarantineReceipt (Join-Path $directory 'client-lifecycle.json') @{
                            ok = [bool]$fallback.ok; forced = [bool]$fallback.forced; cancellationRequested = [bool]$fallback.cancellationRequested
                            errorCount = @($fallback.errors).Count; diagnosticCount = @($fallback.diagnostics).Count
                        }
                    }
                }
                if (-not $quarantineProof) { throw 'Disposable stop proof is inconclusive; runtime left in place.' }
                Complete-DisposableQuarantine $handoff $directory $destination $quarantineProof $volume
            } catch {
                $failure = @($failure, (ConvertTo-SanitizedText $_.Exception.Message)) | Where-Object { $_ } | Join-String -Separator '; '
            }
        } elseif ($null -ne $ownership) {
            $curiosShutdown = $false
            if ($CuriosRuntime -and -not $failure -and @($results).Count -eq 1 -and $results[0].outcome -ceq 'passed') {
                try {
                    $client = Get-OwnedClientProcess $ownership.processId $ownership.processStartedAtUtc
                    if (-not $client -or $ownership.baseUrl -cne $BaseUrl) { throw 'Curios shutdown requires a live, verified owned client.' }
                    $null = $client.Handle
                    $stop = Invoke-RestMethod -Method Post -Uri "$BaseUrl/client/stop" -ContentType 'application/json' -Body '{}' -TimeoutSec 10
                    if ($stop.ok -isnot [bool] -or -not $stop.ok -or $stop.stopping -isnot [bool] -or -not $stop.stopping) {
                        throw 'Curios client stop was not acknowledged.'
                    }
                    if (-not $client.WaitForExit($TimeoutSeconds * 1000) -or $client.ExitCode -ne 0) { throw 'Curios client did not exit normally.' }
                    $curiosShutdown = $true
                } catch { $failure = ConvertTo-SanitizedText $_.Exception.Message }
            }
            try {
                $observationArgument = @{}
                if ($ObserveWrapperReturn) { $observationArgument.WrapperReturnPair = $wrapperReturnPair }
                $lifecycle = Stop-OwnedClient -Ownership $ownership -KeepClientOpen:$KeepClientOpen @observationArgument
                $lifecycle | ConvertTo-Json -Depth 16 | Set-Content -LiteralPath (Join-Path $directory 'client-lifecycle.json') -Encoding utf8
                if (-not $lifecycle.ok) { throw "Owned-client shutdown failed: $($lifecycle.errors -join '; ')" }
                if ($CuriosRuntime -and (-not $curiosShutdown -or $lifecycle.status -cne 'stopped' -or
                        $lifecycle.forced -or $lifecycle.cancellationRequested -or @($lifecycle.errors).Count -or
                        @($lifecycle.diagnostics).Count)) { throw 'Curios owned-client shutdown was forced, interrupted, or not proven.' }
                if ($ObserveWrapperReturn) {
                    $observation = $lifecycle.wrapperReturnObservation
                    $final = $observation.samples | Select-Object -Last 1
                    if ($lifecycle.status -cne 'stopped' -or $lifecycle.forced -or $lifecycle.cancellationRequested -or @($lifecycle.diagnostics).Count -or
                            $observation.marker.status -cne 'valid' -or $observation.marker.exitCode -ne 0 -or
                            $final.phase -cne 'finalStop' -or $final.client.status -cne 'exited' -or $final.client.exitCode -ne 0 -or
                            $final.launcher.status -cne 'exited' -or $final.launcher.exitCode -ne 0) {
                        throw 'Wrapper return or original process exit failed or is inconclusive.'
                    }
                }
            } catch { $failure = @($failure, (ConvertTo-SanitizedText $_.Exception.Message)) | Where-Object { $_ } | Join-String -Separator '; ' }
            finally {
                if ($wrapperReturnPair) {
                    foreach ($process in $wrapperReturnPair.client, $wrapperReturnPair.launcher) {
                        if ($process) { try { $process.Dispose() } catch { } }
                    }
                }
            }
        }
    }
    $ok = -not $failure -and @($results | Where-Object outcome -EQ 'failed').Count -eq 0 -and $results.Count -eq $RegressionSuite.Count
    [pscustomobject]@{ ok = $ok; baseUrl = ConvertTo-SanitizedText $BaseUrl; results = $results; error = $failure }
    if (-not $ok) { throw "Regression batch failed; see individual suite reports under $directory. $failure" }
}

if ($PSBoundParameters.ContainsKey('RegressionSelection') -and -not $RegressionSuite.Count) { throw 'RegressionSelection requires RegressionSuite.' }
if ($RegressionSuite.Count) {
    Invoke-SharedRegression
    return
}
if ($BaseUrl -or $KeepClientOpen) { throw "BaseUrl and KeepClientOpen require explicit RegressionSuite selection; manifest wrappers own their lifecycle." }

$manifest = $null
$matchingSuites = @()
$selection = [pscustomobject]@{
    invocation = Get-InvocationProvenance
    manifestPath = $manifestPath
    manifestSha256 = $null
    loader = $Loader
    tier = $Tier
    groups = @($Group)
    requestedSuites = @($Suite)
    selectedSuites = @()
}
try {
    if (-not (Test-Path -LiteralPath $manifestPath -PathType Leaf)) {
        throw "Regression suite manifest not found: $manifestPath"
    }
    $manifest = Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
    if ($manifest.protocolVersion -ne 1) {
        throw "Unsupported regression suite manifest version '$($manifest.protocolVersion)'."
    }
    $matchingSuites = @($manifest.suites | Where-Object { Test-SuiteMatches $_ })
    if ($curiosManifest -and ($matchingSuites.Count -ne 1 -or $matchingSuites[0].id -cne 'backpack-curios-access' -or
            $matchingSuites[0].script -cne 'run-backpack-regression.ps1' -or
            @($matchingSuites[0].arguments.PSObject.Properties).Count -ne 2 -or
            $matchingSuites[0].arguments.Suite -cne 'sophisticatedbackpacks-curios-access' -or
            $matchingSuites[0].arguments.MinimalRuntime -isnot [bool] -or -not $matchingSuites[0].arguments.MinimalRuntime)) {
        throw 'CuriosRuntime requires the maintained backpack manifest entry with Boolean MinimalRuntime=true.'
    }
    $selection.manifestSha256 = (Get-FileHash -LiteralPath $manifestPath -Algorithm SHA256).Hash
    $selection.selectedSuites = @($matchingSuites | ForEach-Object {
        [pscustomobject]@{ id = $_.id; script = $_.script; arguments = (Copy-SanitizedTelemetry $_.arguments) }
    })
} catch {
    Write-RegressionFailureSummary -Message $_.Exception.Message -Selection $selection
}
Add-SensitiveValues $matchingSuites
if ($List) {
    @($matchingSuites | Select-Object id, groups, tier, loaders, script, arguments | ForEach-Object { Copy-SanitizedTelemetry $_ })
    return
}
if ($matchingSuites.Count -eq 0) {
    $requested = if ($Suite.Count -gt 0) { "suite '$($Suite -join ", ")'" } elseif ($Group.Count -gt 0) { "group '$($Group -join ", ")'" } else { "tier '$Tier'" }
    Write-RegressionFailureSummary -Message "No $requested regression suites are registered for loader '$Loader'." -Selection $selection
}

$results = @()
for ($suiteIndex = 0; $suiteIndex -lt $matchingSuites.Count; $suiteIndex++) {
    $selectedSuite = $matchingSuites[$suiteIndex]
    $scriptPath = Join-Path $PSScriptRoot $selectedSuite.script
    $scriptArguments = @{ WorkspaceRoot = $WorkspaceRoot; Loader = $Loader; TimeoutSeconds = $TimeoutSeconds }
    if ($selectedSuite.arguments) {
        foreach ($argument in $selectedSuite.arguments.PSObject.Properties) {
            $scriptArguments[$argument.Name] = $argument.Value
        }
    }
    if ($curiosManifest) {
        $scriptArguments.CuriosRuntime = $true
        $scriptArguments.DisposableRuntimeDirectory = $DisposableRuntimeDirectory
    }
    Add-SensitiveValues $scriptArguments
    $diagnostics = @()

    try {
        if ($suiteIndex -gt 0) {
            Wait-PreviousAutomationClientStopped
        }
        if (-not (Test-Path -LiteralPath $scriptPath -PathType Leaf)) {
            throw "Regression script for '$($selectedSuite.id)' was not found: $scriptPath"
        }
        $captured = @(& $scriptPath @scriptArguments *>&1)
        $diagnostics = @($captured | Where-Object { Test-PowerShellStreamRecord $_ } | ForEach-Object { ConvertTo-SanitizedStreamDiagnostic $_ })
        $productRecords = @($captured | Where-Object { -not (Test-PowerShellStreamRecord $_) })
        foreach ($diagnostic in $diagnostics) {
            Write-Warning (ConvertTo-SanitizedText "Child $($selectedSuite.id) $($diagnostic.stream): $($diagnostic.message)")
        }
        $errorDiagnostics = @($diagnostics | Where-Object { $_.stream -eq "error" })
        if ($errorDiagnostics.Count -gt 0) {
            throw (ConvertTo-SanitizedText "Child $($selectedSuite.id) reported an error: $($errorDiagnostics[0].message)")
        }
        if ($productRecords.Count -ne 1) {
            throw (ConvertTo-SanitizedText "Child $($selectedSuite.id) returned $($productRecords.Count) product records; expected exactly one.")
        }
        $result = $productRecords[0]
        $okProperty = $result.PSObject.Properties['ok']
        $passedProperty = $result.PSObject.Properties['passed']
        if (($null -ne $okProperty -and $okProperty.Value -eq $false) -or ($null -ne $passedProperty -and $passedProperty.Value -eq $false)) {
            throw (ConvertTo-SanitizedText "Child $($selectedSuite.id) reported an unsuccessful result.")
        }
        $results += [pscustomobject]@{
            id = $selectedSuite.id
            outcome = "passed"
            passed = $true
            executionArguments = Copy-SanitizedTelemetry $scriptArguments
            launch = [pscustomobject]@{
                script = $selectedSuite.script
                baseUrl = if ($null -ne $result -and $result.PSObject.Properties.Match("baseUrl").Count -gt 0) { ConvertTo-SanitizedText $result.baseUrl } else { $null }
            }
            result = Copy-SanitizedTelemetry $result
            diagnostics = $diagnostics
            error = $null
        }
        Write-Host (ConvertTo-SanitizedText "PASS $($selectedSuite.id)")
    } catch {
        $results += [pscustomobject]@{
            id = $selectedSuite.id
            outcome = "failed"
            passed = $false
            executionArguments = Copy-SanitizedTelemetry $scriptArguments
            launch = [pscustomobject]@{ script = $selectedSuite.script; baseUrl = $null }
            result = $null
            diagnostics = $diagnostics
            error = ConvertTo-SanitizedText $_.Exception.Message
        }
        Write-Warning (ConvertTo-SanitizedText "FAIL $($selectedSuite.id): $($_.Exception.Message)")
        if (-not $ContinueOnFailure) {
            break
        }
    }
}

$attempted = $results.Count
$passed = @($results | Where-Object { $_.outcome -eq "passed" }).Count
$skipped = @($results | Where-Object { $_.outcome -eq "skipped" }).Count
$failed = $attempted - $passed - $skipped
$accounting = [pscustomobject]@{
    selected = $matchingSuites.Count
    attempted = $attempted
    passed = $passed
    failed = $failed
    skipped = $skipped
    notRun = $matchingSuites.Count - $attempted
}
Assert-Accounting -Accounting $accounting
$runIdentity | Add-Member -NotePropertyName finishedAtUtc -NotePropertyValue ((Get-Date).ToUniversalTime().ToString("o"))

$summary = [pscustomobject]@{
    ok = ($accounting.failed -eq 0 -and $accounting.notRun -eq 0)
    protocolVersion = $manifest.protocolVersion
    loader = $Loader
    tier = $Tier
    groups = $Group
    requestedSuites = $Suite
    passed = $accounting.passed
    failed = $accounting.failed
    runner = $runner
    runIdentity = $runIdentity
    bindings = [pscustomobject]@{
        candidateIdentity = $CandidateIdentity
        runtimeBuildIdentity = $RuntimeBuildIdentity
    }
    selection = $selection
    accounting = $accounting
    results = $results
}

$summary = Copy-SanitizedTelemetry $summary
Save-RegressionReport -Summary $summary
$summary

if (-not $summary.ok) {
    throw "Regression run failed: $($accounting.failed) failed, $($accounting.notRun) not run, of $($accounting.selected) selected suites."
}
