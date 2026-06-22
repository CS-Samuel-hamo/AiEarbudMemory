param(
    [string]$ApkPath,
    [string]$ReleaseReportPath = "app\build\outputs\release_candidate\release_candidate_report.txt",
    [string]$DistributionManifestPath,
    [string]$PreflightReportPath = "",
    [string]$BackupEvidencePath = "",
    [string]$Serial = "",
    [switch]$CheckOnly,
    [switch]$AllowKeepDataUninstall,
    [switch]$AllowDataLossUninstall,
    [switch]$SkipBackupEvidenceCheck,
    [switch]$NoLaunch,
    [switch]$ShowLogs,
    [switch]$SkipPostInstallVerify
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

function Read-KeyValueReport($Path) {
    $values = @{}
    if ([string]::IsNullOrWhiteSpace($Path) -or -not (Test-Path -LiteralPath $Path)) {
        return $values
    }
    foreach ($line in Get-Content -Path $Path -Encoding UTF8) {
        $index = $line.IndexOf("=")
        if ($index -gt 0) {
            $key = $line.Substring(0, $index).Trim()
            $value = $line.Substring($index + 1).Trim()
            $values[$key] = $value
        }
    }
    return $values
}

function Report-Value($Values, $Name) {
    if ($Values.ContainsKey($Name) -and -not [string]::IsNullOrWhiteSpace($Values[$Name])) {
        return $Values[$Name]
    }
    return ""
}

function Report-FirstValue($Primary, $Secondary, $Name) {
    $value = Report-Value $Primary $Name
    if (-not [string]::IsNullOrWhiteSpace($value)) {
        return $value
    }
    return Report-Value $Secondary $Name
}

function Require-TrueField($Values, $Name, $Message) {
    $value = Report-Value $Values $Name
    if (-not "$value".Equals("true", [System.StringComparison]::OrdinalIgnoreCase)) {
        throw $Message
    }
}

function Latest-Directory($Path) {
    if (-not (Test-Path -LiteralPath $Path)) {
        return $null
    }
    return Get-ChildItem -Path $Path -Directory |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1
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

function Get-InstalledPackageStatus($Adb, $Serial) {
    $lines = New-Object System.Collections.Generic.List[string]
    $packagePath = Invoke-Adb -Adb $Adb -Serial $Serial -AdbArgs @("shell", "pm", "path", "com.aiearbudmemory")
    if ($packagePath.ExitCode -ne 0 -or -not ($packagePath.Output -match "package:")) {
        $lines.Add("Installed package: com.aiearbudmemory not found on $Serial")
        return [pscustomobject]@{
            Present = $false
            Lines = $lines.ToArray()
        }
    }

    $lines.Add("Installed package: com.aiearbudmemory is present on $Serial")
    $packagePath.Output.Split([Environment]::NewLine) |
        Where-Object { -not [string]::IsNullOrWhiteSpace($_) } |
        ForEach-Object { $lines.Add("  $_") }

    $dump = Invoke-Adb -Adb $Adb -Serial $Serial -AdbArgs @("shell", "dumpsys", "package", "com.aiearbudmemory")
    if ($dump.ExitCode -eq 0) {
        $interesting = $dump.Output.Split([Environment]::NewLine) |
            Where-Object {
                $_ -match "versionCode=|versionName=|firstInstallTime=|lastUpdateTime=|installerPackageName=|signing|Signing"
            } |
            Select-Object -First 12
        foreach ($line in $interesting) {
            $lines.Add("  $($line.Trim())")
        }
    }

    return [pscustomobject]@{
        Present = $true
        Lines = $lines.ToArray()
    }
}

function Write-InstalledPackageStatus($Status) {
    foreach ($line in $Status.Lines) {
        Write-Host $line
    }
}

function Resolve-PreflightReportPath($Path, $RepoRoot) {
    if ([string]::IsNullOrWhiteSpace($Path)) {
        $timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
        $dir = Join-Path $RepoRoot (Join-Path "app\build\outputs\beta_phone_preflight" $timestamp)
        return (Join-Path $dir "install_preflight_report.txt")
    }
    if ([System.IO.Path]::IsPathRooted($Path)) {
        return $Path
    }
    return (Join-Path $RepoRoot $Path)
}

function Resolve-UserPath($Path, $RepoRoot) {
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

function Get-BackupEvidenceStatus {
    param(
        [string]$Path,
        [string]$RepoRoot,
        [switch]$SkipCheck
    )

    $lines = New-Object System.Collections.Generic.List[string]
    if ($SkipCheck) {
        $lines.Add("backup_evidence_skipped=True")
        $lines.Add("backup_evidence_warning=SkipBackupEvidenceCheck was explicitly supplied.")
        return [pscustomobject]@{
            Valid = $true
            Skipped = $true
            Path = ""
            Lines = $lines.ToArray()
        }
    }

    if ([string]::IsNullOrWhiteSpace($Path)) {
        $lines.Add("backup_evidence_supplied=False")
        $lines.Add("backup_evidence_valid=False")
        $lines.Add("backup_evidence_error=No backup evidence file supplied.")
        return [pscustomobject]@{
            Valid = $false
            Skipped = $false
            Path = ""
            Lines = $lines.ToArray()
        }
    }

    $resolvedPath = Resolve-UserPath -Path $Path -RepoRoot $RepoRoot
    if (-not (Test-Path -LiteralPath $resolvedPath)) {
        $lines.Add("backup_evidence_supplied=True")
        $lines.Add("backup_evidence_path=$resolvedPath")
        $lines.Add("backup_evidence_valid=False")
        $lines.Add("backup_evidence_error=File does not exist.")
        return [pscustomobject]@{
            Valid = $false
            Skipped = $false
            Path = $resolvedPath
            Lines = $lines.ToArray()
        }
    }

    $item = Get-Item -LiteralPath $resolvedPath
    if ($item.PSIsContainer) {
        $lines.Add("backup_evidence_supplied=True")
        $lines.Add("backup_evidence_path=$resolvedPath")
        $lines.Add("backup_evidence_valid=False")
        $lines.Add("backup_evidence_error=Path is a directory, not a file.")
        return [pscustomobject]@{
            Valid = $false
            Skipped = $false
            Path = $resolvedPath
            Lines = $lines.ToArray()
        }
    }
    if ($item.Length -le 0) {
        $lines.Add("backup_evidence_supplied=True")
        $lines.Add("backup_evidence_path=$resolvedPath")
        $lines.Add("backup_evidence_bytes=0")
        $lines.Add("backup_evidence_valid=False")
        $lines.Add("backup_evidence_error=File is empty.")
        return [pscustomobject]@{
            Valid = $false
            Skipped = $false
            Path = $resolvedPath
            Lines = $lines.ToArray()
        }
    }

    $hash = (Get-FileHash -Path $item.FullName -Algorithm SHA256).Hash
    $lines.Add("backup_evidence_supplied=True")
    $lines.Add("backup_evidence_path=$($item.FullName)")
    $lines.Add("backup_evidence_bytes=$($item.Length)")
    $lines.Add("backup_evidence_sha256=$hash")

    if ($item.Extension.Equals(".json", [System.StringComparison]::OrdinalIgnoreCase)) {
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
                    $lines.Add("backup_json_${name}_count=$count")
                }
            }
            if ($missing.Count -gt 0) {
                $lines.Add("backup_evidence_valid=False")
                $lines.Add("backup_evidence_error=JSON is missing expected AiEarbudMemory backup arrays: $($missing -join ',').")
                return [pscustomobject]@{
                    Valid = $false
                    Skipped = $false
                    Path = $item.FullName
                    Lines = $lines.ToArray()
                }
            }
            $lines.Add("backup_evidence_json_shape=AiEarbudMemoryLocalDataExport")
        } catch {
            $lines.Add("backup_evidence_valid=False")
            $lines.Add("backup_evidence_error=JSON parse failed: $($_.Exception.Message)")
            return [pscustomobject]@{
                Valid = $false
                Skipped = $false
                Path = $item.FullName
                Lines = $lines.ToArray()
            }
        }
    } else {
        if ($item.Extension.Equals(".tar", [System.StringComparison]::OrdinalIgnoreCase)) {
            $lines.Add("backup_evidence_type=raw_room_database_tar")
            $lines.Add("backup_evidence_warning=Raw database backup is migration evidence, not a user-facing JSON import.")
        } else {
            $lines.Add("backup_evidence_type=non_json_file")
        }
        $lines.Add("backup_evidence_json_shape=not_checked_non_json")
    }

    $lines.Add("backup_evidence_valid=True")
    return [pscustomobject]@{
        Valid = $true
        Skipped = $false
        Path = $item.FullName
        Lines = $lines.ToArray()
    }
}

function Write-BackupEvidenceStatus($Status) {
    foreach ($line in $Status.Lines) {
        Write-Host $line
    }
}

function Add-ReportLine($Lines, $Text) {
    [void]$Lines.Add($Text)
}

function Write-PreflightReport {
    param(
        [string]$Path,
        [string]$RepoRoot,
        [string]$Serial,
        [System.IO.FileInfo]$Apk,
        [string]$Hash,
        [double]$SizeMb,
        [hashtable]$Release,
        [hashtable]$Distribution,
        [string]$ReleaseReportPath,
        [string]$DistributionManifestPath,
        [pscustomobject]$InstalledStatus,
        [pscustomobject]$BackupEvidenceStatus
    )

    $resolvedPath = Resolve-PreflightReportPath -Path $Path -RepoRoot $RepoRoot
    $reportDir = Split-Path -Parent $resolvedPath
    New-Item -ItemType Directory -Force -Path $reportDir | Out-Null

    $lines = New-Object System.Collections.Generic.List[string]
    Add-ReportLine $lines "AiEarbudMemory signed Beta install preflight"
    Add-ReportLine $lines "generated_at=$((Get-Date).ToString("o"))"
    Add-ReportLine $lines "device_serial=$Serial"
    Add-ReportLine $lines "check_only=True"
    Add-ReportLine $lines "apk=$($Apk.FullName)"
    Add-ReportLine $lines "apk_bytes=$($Apk.Length)"
    Add-ReportLine $lines "apk_size_mb=$SizeMb"
    Add-ReportLine $lines "apk_sha256=$Hash"
    Add-ReportLine $lines "expected_apk_application_id=$(Report-FirstValue $Distribution $Release "apk_application_id")"
    Add-ReportLine $lines "expected_apk_version_code=$(Report-FirstValue $Distribution $Release "apk_version_code")"
    Add-ReportLine $lines "expected_apk_version_name=$(Report-FirstValue $Distribution $Release "apk_version_name")"
    Add-ReportLine $lines "release_report=$ReleaseReportPath"
    Add-ReportLine $lines "distribution_manifest=$DistributionManifestPath"
    Add-ReportLine $lines "release_git_commit=$(Report-Value $Release "git_commit")"
    Add-ReportLine $lines "release_git_dirty=$(Report-Value $Release "git_dirty")"
    Add-ReportLine $lines "distribution_git_commit=$(Report-Value $Distribution "git_commit")"
    Add-ReportLine $lines "distribution_git_dirty=$(Report-Value $Distribution "git_dirty")"
    Add-ReportLine $lines "classification=$(Report-Value $Distribution "classification")"
    Add-ReportLine $lines "tests_run=$(Report-Value $Release "tests_run")"
    Add-ReportLine $lines "release_signing_configured=$(Report-Value $Release "release_signing_configured")"
    Add-ReportLine $lines "license_public_key_configured=$(Report-Value $Release "license_public_key_configured")"
    Add-ReportLine $lines "installed_package_present=$($InstalledStatus.Present)"
    Add-ReportLine $lines ""
    Add-ReportLine $lines "[installed_package]"
    foreach ($line in $InstalledStatus.Lines) {
        Add-ReportLine $lines $line
    }
    Add-ReportLine $lines ""
    Add-ReportLine $lines "[backup_evidence]"
    foreach ($line in $BackupEvidenceStatus.Lines) {
        Add-ReportLine $lines $line
    }
    Add-ReportLine $lines ""
    Add-ReportLine $lines "[recommendation]"
    Add-ReportLine $lines "normal_install_may_fail_if_signing_differs=True"
    Add-ReportLine $lines "safe_next_step=export_or_back_up_old_app_data_before_signature_migration"
    Add-ReportLine $lines "backup_evidence_required_before_uninstall_migration=True"
    Add-ReportLine $lines "keep_data_migration_flag=-AllowKeepDataUninstall"
    Add-ReportLine $lines "data_loss_migration_flag=-AllowDataLossUninstall"
    Add-ReportLine $lines "no_install_or_uninstall_attempted=True"

    Set-Content -Path $resolvedPath -Value $lines.ToArray() -Encoding UTF8
    return $resolvedPath
}

$repoRoot = Resolve-RepoRoot
Set-Location $repoRoot

if ($AllowKeepDataUninstall -and $AllowDataLossUninstall) {
    throw "Pass either -AllowKeepDataUninstall or -AllowDataLossUninstall, not both."
}

if ([string]::IsNullOrWhiteSpace($DistributionManifestPath)) {
    $latestDistribution = Latest-Directory (Join-Path $repoRoot "app\build\outputs\beta_distribution")
    if ($latestDistribution) {
        $candidate = Join-Path $latestDistribution.FullName "distribution_manifest.txt"
        if (Test-Path -LiteralPath $candidate) {
            $DistributionManifestPath = $candidate
        }
    }
}

$release = Read-KeyValueReport $ReleaseReportPath
$distribution = Read-KeyValueReport $DistributionManifestPath

if ([string]::IsNullOrWhiteSpace($ApkPath)) {
    $ApkPath = Report-Value $release "apk"
}
if ([string]::IsNullOrWhiteSpace($ApkPath)) {
    throw "No APK path supplied and release report has no apk field. Build a signed release candidate first."
}
if (-not (Test-Path -LiteralPath $ApkPath)) {
    throw "APK does not exist: $ApkPath"
}

Require-TrueField $release "tests_run" "Release report does not show tests_run=True."
Require-TrueField $release "release_signing_configured" "Release report does not show release signing configured. Refusing to install as signed Beta."
Require-TrueField $release "license_public_key_configured" "Release report does not show license public key configured. Refusing to install as signed Beta."

if ((Report-Value $release "allow_unsigned").Equals("true", [System.StringComparison]::OrdinalIgnoreCase)) {
    throw "Release report was built with allow_unsigned=True. Use install_debug_apk.ps1 or rebuild a signed Beta candidate."
}

$apk = Get-Item -LiteralPath $ApkPath
if ($apk.Name -match "unsigned") {
    throw "APK filename looks unsigned: $($apk.Name)"
}

if ($distribution.Count -gt 0) {
    $classification = Report-Value $distribution "classification"
    if ($classification -ne "SIGNED_BETA_CANDIDATE") {
        throw "Distribution manifest classification is '$classification', expected SIGNED_BETA_CANDIDATE."
    }
    $reportedApk = Report-Value $distribution "apk"
    if ($reportedApk -and ([System.IO.Path]::GetFullPath($reportedApk) -ne [System.IO.Path]::GetFullPath($apk.FullName))) {
        throw "Distribution manifest APK differs from selected APK. manifest='$reportedApk' selected='$($apk.FullName)'"
    }
    $reportedHash = Report-Value $distribution "apk_sha256"
    if ($reportedHash) {
        $actualHash = (Get-FileHash -Path $apk.FullName -Algorithm SHA256).Hash
        if ($actualHash -ne $reportedHash) {
            throw "APK SHA256 mismatch. manifest='$reportedHash' actual='$actualHash'"
        }
    }
}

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

$sizeMb = [math]::Round($apk.Length / 1MB, 1)
$hash = (Get-FileHash -Path $apk.FullName -Algorithm SHA256).Hash
Write-Host "Installing signed Beta APK to $Serial"
Write-Host "APK: $($apk.FullName)"
Write-Host "Size: $sizeMb MB"
Write-Host "SHA256: $hash"
$candidateVersionName = Report-FirstValue $distribution $release "apk_version_name"
$candidateVersionCode = Report-FirstValue $distribution $release "apk_version_code"
if ($candidateVersionName -or $candidateVersionCode) {
    Write-Host "Version: $candidateVersionName ($candidateVersionCode)"
}
$installedStatus = Get-InstalledPackageStatus -Adb $adb -Serial $Serial
Write-InstalledPackageStatus -Status $installedStatus

$backupEvidenceStatus = Get-BackupEvidenceStatus `
    -Path $BackupEvidencePath `
    -RepoRoot $repoRoot `
    -SkipCheck:$SkipBackupEvidenceCheck

if ($BackupEvidencePath -or $SkipBackupEvidenceCheck) {
    Write-BackupEvidenceStatus -Status $backupEvidenceStatus
}

if (-not $CheckOnly -and ($AllowKeepDataUninstall -or $AllowDataLossUninstall) -and $installedStatus.Present) {
    if (-not $backupEvidenceStatus.Valid) {
        Write-BackupEvidenceStatus -Status $backupEvidenceStatus
        throw "A valid backup evidence file is required before uninstall-based signature migration. Export/copy a backup to this computer and pass -BackupEvidencePath, or explicitly pass -SkipBackupEvidenceCheck."
    }
    if (-not [string]::IsNullOrWhiteSpace($backupEvidenceStatus.Path)) {
        Write-Host "Backup evidence accepted: $($backupEvidenceStatus.Path)"
    }
}

if ($CheckOnly) {
    $preflightReport = Write-PreflightReport `
        -Path $PreflightReportPath `
        -RepoRoot $repoRoot `
        -Serial $Serial `
        -Apk $apk `
        -Hash $hash `
        -SizeMb $sizeMb `
        -Release $release `
        -Distribution $distribution `
        -ReleaseReportPath $ReleaseReportPath `
        -DistributionManifestPath $DistributionManifestPath `
        -InstalledStatus $installedStatus `
        -BackupEvidenceStatus $backupEvidenceStatus

    Write-Host ""
    Write-Host "CheckOnly is set. No install or uninstall was attempted."
    Write-Host "Preflight report: $preflightReport"
    Write-Host "If the installed package uses a different signing key, normal install will fail with INSTALL_FAILED_UPDATE_INCOMPATIBLE."
    Write-Host "After exporting a backup from the old app, use -AllowKeepDataUninstall to try Android's keep-data migration path."
    exit 0
}

$install = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("install", "-r", "-g", $apk.FullName)
if ($install.ExitCode -ne 0) {
    Write-Host $install.Output
    $signatureMismatch = $install.Output -match "INSTALL_FAILED_UPDATE_INCOMPATIBLE|signatures do not match|inconsistent certificates"
    if ($signatureMismatch -and -not $AllowKeepDataUninstall -and -not $AllowDataLossUninstall) {
        Write-Host ""
        Write-Host "Install failed because the phone likely has a debug build signed with a different key."
        Write-Host "No data was deleted."
        Write-Host "First try exporting a backup from the old app."
        Write-Host "Then rerun with -AllowKeepDataUninstall to try Android's keep-data uninstall path."
        Write-Host "Use -AllowDataLossUninstall only if deleting old app-local data is acceptable."
        exit 4
    }
    if (-not $signatureMismatch) {
        throw "adb install failed with exit code $($install.ExitCode)"
    } elseif ($AllowKeepDataUninstall) {
        Write-Warning "AllowKeepDataUninstall is set. Running 'adb uninstall -k com.aiearbudmemory' will remove the old APK but ask Android to keep app-local data."
        Write-Warning "Data preservation is device/OS dependent. Keep an app export/backup if the old build can still open."
        $uninstall = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("uninstall", "-k", "com.aiearbudmemory")
        Write-Host $uninstall.Output
        if ($uninstall.ExitCode -ne 0) {
            $requiresCmdPackage = $uninstall.Output -match "cmd package uninstall -k"
            if (-not $requiresCmdPackage) {
                throw "adb uninstall -k failed with exit code $($uninstall.ExitCode)"
            }
            Write-Warning "This device requires 'adb shell cmd package uninstall -k'. Retrying the keep-data uninstall path."
            $uninstall = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("shell", "cmd", "package", "uninstall", "-k", "com.aiearbudmemory")
            Write-Host $uninstall.Output
            if ($uninstall.ExitCode -ne 0) {
                throw "adb shell cmd package uninstall -k failed with exit code $($uninstall.ExitCode)"
            }
        }
        $install = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("install", "-r", "-g", $apk.FullName)
        Write-Host $install.Output
        if ($install.ExitCode -ne 0) {
            throw "adb install after keep-data uninstall failed with exit code $($install.ExitCode)"
        }
    } elseif ($AllowDataLossUninstall) {
        Write-Warning "AllowDataLossUninstall is set. Uninstalling com.aiearbudmemory will delete app-local data on the phone."
        $uninstall = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("uninstall", "com.aiearbudmemory")
        Write-Host $uninstall.Output
        if ($uninstall.ExitCode -ne 0) {
            throw "adb uninstall failed with exit code $($uninstall.ExitCode)"
        }
        $install = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("install", "-r", "-g", $apk.FullName)
        Write-Host $install.Output
        if ($install.ExitCode -ne 0) {
            throw "adb install after uninstall failed with exit code $($install.ExitCode)"
        }
    }
} else {
    Write-Host $install.Output
}

$launchedByInstaller = $false
if (-not $NoLaunch) {
    Write-Host "Starting AiEarbudMemory"
    $start = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("shell", "am", "start", "-n", "com.aiearbudmemory/.MainActivity")
    Write-Host $start.Output
    if ($start.ExitCode -ne 0) {
        throw "adb start failed with exit code $($start.ExitCode)"
    }
    $launchedByInstaller = $true
}

if ($SkipPostInstallVerify) {
    Write-Warning "SkipPostInstallVerify is set. Phone package verification was not run."
} else {
    $verifyScript = Join-Path $repoRoot "tools\android\verify_signed_beta_install.ps1"
    if (-not (Test-Path -LiteralPath $verifyScript)) {
        throw "Post-install verifier not found: $verifyScript"
    }

    $verifyArgs = @(
        "-NoProfile",
        "-ExecutionPolicy",
        "Bypass",
        "-File",
        $verifyScript,
        "-DistributionManifestPath",
        $DistributionManifestPath,
        "-Serial",
        $Serial
    )
    if ($launchedByInstaller -or $NoLaunch) {
        $verifyArgs += "-NoLaunch"
    }
    if ($ShowLogs) {
        $verifyArgs += "-ShowLogs"
    }

    Write-Host ""
    Write-Host "Running post-install signed Beta verification"
    & powershell.exe @verifyArgs
    $verifyExitCode = $LASTEXITCODE
    if ($verifyExitCode -ne 0) {
        throw "Post-install signed Beta verification failed with exit code $verifyExitCode"
    }
}

Write-Host ""
Write-Host "Signed Beta install completed."
Write-Host "Next phone checks:"
Write-Host "  1. Open Settings and confirm build/readiness status."
Write-Host "  2. Activate beta-001 Pro license from the tester handoff."
Write-Host "  3. Run the tester handout flow: provider checks, domain, conversation, summary, memory, artifact, export, continue-last."

if ($ShowLogs) {
    Write-Host ""
    Write-Host "Recent app logs:"
    & $adb -s $Serial logcat -d -t 300 |
        Select-String -Pattern "FATAL EXCEPTION|AndroidRuntime|aiearbudmemory|license|release|Beta|Room|Audio|TTS"
}
