param(
    [string]$ApkPath,
    [string]$ReleaseReportPath = "app\build\outputs\release_candidate\release_candidate_report.txt",
    [string]$DistributionManifestPath,
    [string]$Serial = "",
    [switch]$CheckOnly,
    [switch]$AllowKeepDataUninstall,
    [switch]$AllowDataLossUninstall,
    [switch]$NoLaunch,
    [switch]$ShowLogs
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

function Write-InstalledPackageStatus($Adb, $Serial) {
    $packagePath = Invoke-Adb -Adb $Adb -Serial $Serial -AdbArgs @("shell", "pm", "path", "com.aiearbudmemory")
    if ($packagePath.ExitCode -ne 0 -or -not ($packagePath.Output -match "package:")) {
        Write-Host "Installed package: com.aiearbudmemory not found on $Serial"
        return
    }

    Write-Host "Installed package: com.aiearbudmemory is present on $Serial"
    $packagePath.Output.Split([Environment]::NewLine) |
        Where-Object { -not [string]::IsNullOrWhiteSpace($_) } |
        ForEach-Object { Write-Host "  $_" }

    $dump = Invoke-Adb -Adb $Adb -Serial $Serial -AdbArgs @("shell", "dumpsys", "package", "com.aiearbudmemory")
    if ($dump.ExitCode -eq 0) {
        $interesting = $dump.Output.Split([Environment]::NewLine) |
            Where-Object {
                $_ -match "versionCode=|versionName=|firstInstallTime=|lastUpdateTime=|installerPackageName=|signing|Signing"
            } |
            Select-Object -First 12
        foreach ($line in $interesting) {
            Write-Host "  $($line.Trim())"
        }
    }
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
Write-InstalledPackageStatus -Adb $adb -Serial $Serial

if ($CheckOnly) {
    Write-Host ""
    Write-Host "CheckOnly is set. No install or uninstall was attempted."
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
            throw "adb uninstall -k failed with exit code $($uninstall.ExitCode)"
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

if (-not $NoLaunch) {
    Write-Host "Starting AiEarbudMemory"
    $start = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("shell", "am", "start", "-n", "com.aiearbudmemory/.MainActivity")
    Write-Host $start.Output
    if ($start.ExitCode -ne 0) {
        throw "adb start failed with exit code $($start.ExitCode)"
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
