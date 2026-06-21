param(
    [string]$Serial = "",
    [string]$OutputDir = "",
    [string]$PackageName = "com.aiearbudmemory",
    [string]$RemoteFile = "",
    [switch]$JsonOnly
)

$ErrorActionPreference = "Stop"

function Resolve-RepoRoot {
    $scriptDir = Split-Path -Parent $MyInvocation.ScriptName
    return (Resolve-Path (Join-Path $scriptDir "..\..")).Path
}

function Resolve-Adb {
    $sdkAdb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
    if (Test-Path $sdkAdb) {
        return $sdkAdb
    }
    $pathAdb = Get-Command adb -ErrorAction SilentlyContinue
    if ($pathAdb) {
        return $pathAdb.Source
    }
    throw "adb.exe not found. Install Android platform-tools or update PATH."
}

function Invoke-Adb {
    param(
        [string]$Adb,
        [string]$Serial,
        [string[]]$AdbArgs
    )
    $previousErrorActionPreference = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $output = & $Adb -s $Serial @AdbArgs 2>&1
        $exitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
    return [pscustomobject]@{
        ExitCode = $exitCode
        Output = ($output -join [Environment]::NewLine)
    }
}

function Resolve-OutputDir($Path, $RepoRoot) {
    if ([string]::IsNullOrWhiteSpace($Path)) {
        $timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
        return (Join-Path $RepoRoot (Join-Path "app\build\outputs\backup_evidence" $timestamp))
    }
    if ([System.IO.Path]::IsPathRooted($Path)) {
        return [System.IO.Path]::GetFullPath($Path)
    }
    return [System.IO.Path]::GetFullPath((Join-Path $RepoRoot $Path))
}

function Get-JsonArrayCount($Json, $Name) {
    $property = $Json.PSObject.Properties[$Name]
    if (-not $property) {
        return $null
    }
    if ($null -eq $property.Value) {
        return 0
    }
    if ($property.Value -is [array]) {
        return $property.Value.Count
    }
    if ($property.Value -is [System.Collections.ICollection]) {
        return $property.Value.Count
    }
    return 1
}

function Write-CollectionReport {
    param(
        [string]$Path,
        [System.Collections.Generic.List[string]]$Lines
    )
    $dir = Split-Path -Parent $Path
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    Set-Content -Path $Path -Value $Lines.ToArray() -Encoding UTF8
}

function Add-Line($Lines, $Text) {
    [void]$Lines.Add($Text)
}

function Quote-ProcessArgument($Value) {
    if ($Value -notmatch '[\s"]') {
        return $Value
    }
    return '"' + ($Value -replace '\\(?=\\*")', '$0$0' -replace '"', '\"') + '"'
}

function Invoke-AdbRawToFile {
    param(
        [string]$Adb,
        [string]$Serial,
        [string[]]$AdbArgs,
        [string]$OutputPath
    )

    $psi = [System.Diagnostics.ProcessStartInfo]::new()
    $psi.FileName = $Adb
    $psi.UseShellExecute = $false
    $psi.RedirectStandardOutput = $true
    $psi.RedirectStandardError = $true
    $psi.CreateNoWindow = $true
    $allArgs = @("-s", $Serial) + $AdbArgs
    $psi.Arguments = ($allArgs | ForEach-Object { Quote-ProcessArgument $_ }) -join " "

    $process = [System.Diagnostics.Process]::new()
    $process.StartInfo = $psi
    $outputDir = Split-Path -Parent $OutputPath
    New-Item -ItemType Directory -Force -Path $outputDir | Out-Null
    $fileStream = [System.IO.File]::Create($OutputPath)
    try {
        [void]$process.Start()
        $process.StandardOutput.BaseStream.CopyTo($fileStream)
        $stderr = $process.StandardError.ReadToEnd()
        $process.WaitForExit()
        return [pscustomobject]@{
            ExitCode = $process.ExitCode
            Error = $stderr
        }
    } finally {
        $fileStream.Dispose()
        if (-not $process.HasExited) {
            $process.Kill()
        }
        $process.Dispose()
    }
}

function Collect-RawDatabaseBackup {
    param(
        [string]$Adb,
        [string]$Serial,
        [string]$PackageName,
        [string]$OutputDir,
        [System.Collections.Generic.List[string]]$ReportLines
    )

    $timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
    $target = Join-Path $OutputDir "aiearbudmemory-raw-db-backup-$timestamp.tar"
    $tar = Invoke-AdbRawToFile `
        -Adb $Adb `
        -Serial $Serial `
        -AdbArgs @("exec-out", "run-as", $PackageName, "tar", "-cf", "-", "databases") `
        -OutputPath $target

    $item = Get-Item -LiteralPath $target -ErrorAction SilentlyContinue
    if ($tar.ExitCode -ne 0 -or -not $item -or $item.Length -le 0) {
        Add-Line $ReportLines "raw_database_backup_status=failed"
        Add-Line $ReportLines "raw_database_backup_error=$($tar.Error)"
        if ($item -and $item.Length -le 0) {
            Remove-Item -LiteralPath $item.FullName -Force -ErrorAction SilentlyContinue
        }
        return $null
    }

    $hash = (Get-FileHash -Path $item.FullName -Algorithm SHA256).Hash
    Add-Line $ReportLines "raw_database_backup_status=collected"
    Add-Line $ReportLines "raw_database_backup_file=$($item.FullName)"
    Add-Line $ReportLines "raw_database_backup_bytes=$($item.Length)"
    Add-Line $ReportLines "raw_database_backup_sha256=$hash"
    Add-Line $ReportLines "backup_evidence_valid=True"
    Add-Line $ReportLines "backup_evidence_type=raw_room_database_tar"
    Add-Line $ReportLines "install_argument=-BackupEvidencePath `"$($item.FullName)`""

    return [pscustomobject]@{
        File = $item.FullName
        Sha256 = $hash
        Bytes = $item.Length
    }
}

$repoRoot = Resolve-RepoRoot
Set-Location $repoRoot
$adb = Resolve-Adb

$devicesOutput = & $adb devices
$deviceRows = $devicesOutput | Select-Object -Skip 1 | Where-Object { $_.Trim() -ne "" }
$authorized = $deviceRows | Where-Object { $_ -match "\sdevice$" }
$unauthorized = $deviceRows | Where-Object { $_ -match "\sunauthorized$" }

if ($unauthorized) {
    Write-Host "ADB sees an unauthorized device:"
    $unauthorized | ForEach-Object { Write-Host "  $_" }
    Write-Host "On the phone, allow USB debugging. If no prompt appears, revoke USB debugging authorizations and reconnect USB."
    exit 2
}
if (-not $authorized) {
    Write-Host "No authorized Android device found."
    Write-Host "Connect the phone by USB, enable USB debugging, then run this script again."
    exit 3
}
if ([string]::IsNullOrWhiteSpace($Serial)) {
    $Serial = ($authorized | Select-Object -First 1).Split("`t")[0].Trim()
}

$resolvedOutputDir = Resolve-OutputDir -Path $OutputDir -RepoRoot $repoRoot
New-Item -ItemType Directory -Force -Path $resolvedOutputDir | Out-Null
$reportPath = Join-Path $resolvedOutputDir "backup_evidence_collection_report.txt"
$reportLines = New-Object System.Collections.Generic.List[string]
Add-Line $reportLines "AiEarbudMemory backup evidence collection report"
Add-Line $reportLines "generated_at=$((Get-Date).ToString("o"))"
Add-Line $reportLines "device_serial=$Serial"
Add-Line $reportLines "package_name=$PackageName"
Add-Line $reportLines "no_install_or_uninstall_attempted=True"

$probe = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("shell", "run-as", $PackageName, "pwd")
if ($probe.ExitCode -ne 0 -or [string]::IsNullOrWhiteSpace($probe.Output)) {
    Add-Line $reportLines "status=run_as_unavailable"
    Add-Line $reportLines "run_as_error=$($probe.Output)"
    Add-Line $reportLines "manual_next_step=Open the old app, go to Library -> JSON backup or Settings -> Privacy/export -> Export local data, then copy the JSON file to this computer."
    Write-CollectionReport -Path $reportPath -Lines $reportLines
    Write-Host "run-as is not available for $PackageName on $Serial."
    Write-Host "Report: $reportPath"
    Write-Host "Manual next step: export a JSON backup from the old app and copy it to this computer."
    exit 4
}

if ([string]::IsNullOrWhiteSpace($RemoteFile)) {
    $listExports = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @(
        "shell",
        "run-as",
        $PackageName,
        "ls",
        "-1",
        "files/exports"
    )
    if ($listExports.ExitCode -eq 0) {
        $candidate = $listExports.Output.Split([Environment]::NewLine) |
            ForEach-Object { $_.Trim() } |
            Where-Object { $_ -match "^aiearbudmemory-export-[0-9]+\.json$" } |
            Sort-Object -Descending |
            Select-Object -First 1
        if ($candidate) {
            $RemoteFile = "files/exports/$candidate"
        }
    }
} elseif ($RemoteFile -notmatch "^files/exports/") {
    $RemoteFile = "files/exports/$RemoteFile"
}

if ([string]::IsNullOrWhiteSpace($RemoteFile)) {
    $listing = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @(
        "shell",
        "run-as",
        $PackageName,
        "ls",
        "-la",
        "files/exports"
    )
    Add-Line $reportLines "status=no_json_backup_found"
    Add-Line $reportLines "exports_listing=$($listing.Output -replace [Environment]::NewLine, ' | ')"
    if ($JsonOnly) {
        Add-Line $reportLines "manual_next_step=Open the old app, go to Library -> JSON backup or Settings -> Privacy/export -> Export local data, then rerun this script."
        Write-CollectionReport -Path $reportPath -Lines $reportLines
        Write-Host "No aiearbudmemory-export-*.json file was found in $PackageName files/exports."
        Write-Host "Report: $reportPath"
        Write-Host "Manual next step: in the old app tap Library -> JSON backup, then rerun this script."
        exit 5
    }

    Add-Line $reportLines "fallback=raw_room_database_tar"
    $rawBackup = Collect-RawDatabaseBackup `
        -Adb $adb `
        -Serial $Serial `
        -PackageName $PackageName `
        -OutputDir $resolvedOutputDir `
        -ReportLines $reportLines
    if ($rawBackup) {
        Write-CollectionReport -Path $reportPath -Lines $reportLines
        Write-Host "No JSON backup was found, so a raw Room database backup was collected instead."
        Write-Host "File: $($rawBackup.File)"
        Write-Host "SHA256: $($rawBackup.Sha256)"
        Write-Host "Report: $reportPath"
        Write-Host "Use this with install_signed_beta_apk.ps1:"
        Write-Host "  -BackupEvidencePath `"$($rawBackup.File)`""
        Write-Host "Optional JSON fallback conversion:"
        Write-Host "  .\tools\android\convert_raw_db_backup_to_json.ps1 -BackupEvidencePath `"$($rawBackup.File)`""
        exit 0
    }

    Add-Line $reportLines "manual_next_step=Open the old app, go to Library -> JSON backup or Settings -> Privacy/export -> Export local data, then rerun this script."
    Write-CollectionReport -Path $reportPath -Lines $reportLines
    Write-Host "No JSON backup was found and raw database collection failed."
    Write-Host "Report: $reportPath"
    Write-Host "Manual next step: in the old app tap Library -> JSON backup, then rerun this script."
    exit 5
}

$fileName = Split-Path -Leaf $RemoteFile
$localPath = Join-Path $resolvedOutputDir $fileName
$cat = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("exec-out", "run-as", $PackageName, "cat", $RemoteFile)
if ($cat.ExitCode -ne 0 -or [string]::IsNullOrWhiteSpace($cat.Output)) {
    Add-Line $reportLines "status=read_failed"
    Add-Line $reportLines "remote_file=$RemoteFile"
    Add-Line $reportLines "read_error=$($cat.Output)"
    Write-CollectionReport -Path $reportPath -Lines $reportLines
    throw "Failed to read remote backup file '$RemoteFile' through run-as. Report: $reportPath"
}

Set-Content -Path $localPath -Value $cat.Output -Encoding UTF8
$item = Get-Item -LiteralPath $localPath
$hash = (Get-FileHash -Path $item.FullName -Algorithm SHA256).Hash

Add-Line $reportLines "status=collected"
Add-Line $reportLines "remote_file=$RemoteFile"
Add-Line $reportLines "local_file=$($item.FullName)"
Add-Line $reportLines "backup_evidence_bytes=$($item.Length)"
Add-Line $reportLines "backup_evidence_sha256=$hash"

try {
    $json = Get-Content -Path $item.FullName -Raw -Encoding UTF8 | ConvertFrom-Json
    $expectedArrays = @(
        "domains",
        "sessions",
        "session_summaries",
        "open_questions",
        "output_artifacts",
        "turns",
        "memory_cards",
        "rag_events",
        "beta_events"
    )
    $missing = @()
    foreach ($name in $expectedArrays) {
        $count = Get-JsonArrayCount -Json $json -Name $name
        if ($null -eq $count) {
            $missing += $name
        } else {
            Add-Line $reportLines "backup_json_${name}_count=$count"
        }
    }
    if ($missing.Count -gt 0) {
        Add-Line $reportLines "backup_evidence_valid=False"
        Add-Line $reportLines "backup_evidence_error=JSON is missing expected arrays: $($missing -join ',')."
        Write-CollectionReport -Path $reportPath -Lines $reportLines
        throw "Collected JSON is missing expected AiEarbudMemory backup arrays. Report: $reportPath"
    }
    Add-Line $reportLines "backup_evidence_json_shape=AiEarbudMemoryLocalDataExport"
    Add-Line $reportLines "backup_evidence_valid=True"
} catch {
    Add-Line $reportLines "backup_evidence_valid=False"
    Add-Line $reportLines "backup_evidence_error=JSON parse/validation failed: $($_.Exception.Message)"
    Write-CollectionReport -Path $reportPath -Lines $reportLines
    throw
}

Add-Line $reportLines "install_argument=-BackupEvidencePath `"$($item.FullName)`""
Write-CollectionReport -Path $reportPath -Lines $reportLines

Write-Host "Backup evidence collected."
Write-Host "File: $($item.FullName)"
Write-Host "SHA256: $hash"
Write-Host "Report: $reportPath"
Write-Host "Use this with install_signed_beta_apk.ps1:"
Write-Host "  -BackupEvidencePath `"$($item.FullName)`""
