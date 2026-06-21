param(
    [string]$DistributionManifestPath = "",
    [string]$Serial = "",
    [string]$ReportPath = "",
    [string]$PackageName = "com.aiearbudmemory",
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

function Resolve-ReportPath($Path, $RepoRoot) {
    if ([string]::IsNullOrWhiteSpace($Path)) {
        $timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
        $dir = Join-Path $RepoRoot (Join-Path "app\build\outputs\beta_phone_verify" $timestamp)
        return (Join-Path $dir "signed_beta_phone_verify_report.txt")
    }
    if ([System.IO.Path]::IsPathRooted($Path)) {
        return $Path
    }
    return (Join-Path $RepoRoot $Path)
}

function Add-Line($Lines, $Text) {
    [void]$Lines.Add($Text)
}

function Write-Report($Path, $Lines) {
    $dir = Split-Path -Parent $Path
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    Set-Content -Path $Path -Value $Lines.ToArray() -Encoding UTF8
}

$repoRoot = Resolve-RepoRoot
Set-Location $repoRoot

if ([string]::IsNullOrWhiteSpace($DistributionManifestPath)) {
    $latestDistribution = Latest-Directory (Join-Path $repoRoot "app\build\outputs\beta_distribution")
    if ($latestDistribution) {
        $candidate = Join-Path $latestDistribution.FullName "distribution_manifest.txt"
        if (Test-Path -LiteralPath $candidate) {
            $DistributionManifestPath = $candidate
        }
    }
}
if ([string]::IsNullOrWhiteSpace($DistributionManifestPath) -or -not (Test-Path -LiteralPath $DistributionManifestPath)) {
    throw "Distribution manifest does not exist. Pass -DistributionManifestPath."
}

$distribution = Read-KeyValueReport $DistributionManifestPath
$classification = Report-Value $distribution "classification"
if ($classification -ne "SIGNED_BETA_CANDIDATE") {
    throw "Distribution manifest classification is '$classification', expected SIGNED_BETA_CANDIDATE."
}

$expectedHash = Report-Value $distribution "apk_sha256"
if ([string]::IsNullOrWhiteSpace($expectedHash)) {
    throw "Distribution manifest has no apk_sha256."
}
$expectedVersionCode = Report-Value $distribution "apk_version_code"
$expectedVersionName = Report-Value $distribution "apk_version_name"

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

$resolvedReportPath = Resolve-ReportPath -Path $ReportPath -RepoRoot $repoRoot
$lines = New-Object System.Collections.Generic.List[string]
Add-Line $lines "AiEarbudMemory signed Beta phone verification"
Add-Line $lines "generated_at=$((Get-Date).ToString("o"))"
Add-Line $lines "device_serial=$Serial"
Add-Line $lines "package_name=$PackageName"
Add-Line $lines "distribution_manifest=$DistributionManifestPath"
Add-Line $lines "distribution_git_commit=$(Report-Value $distribution "git_commit")"
Add-Line $lines "distribution_release_git_commit=$(Report-Value $distribution "release_git_commit")"
Add-Line $lines "classification=$classification"
Add-Line $lines "expected_apk_sha256=$expectedHash"
Add-Line $lines "expected_apk_version_code=$expectedVersionCode"
Add-Line $lines "expected_apk_version_name=$expectedVersionName"

$packagePathResult = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("shell", "pm", "path", $PackageName)
if ($packagePathResult.ExitCode -ne 0 -or -not ($packagePathResult.Output -match "package:")) {
    Add-Line $lines "installed_package_present=False"
    Add-Line $lines "verification_status=failed"
    Add-Line $lines "failure_reason=Package not installed."
    Write-Report -Path $resolvedReportPath -Lines $lines
    Write-Host "Package $PackageName is not installed on $Serial."
    Write-Host "Report: $resolvedReportPath"
    exit 4
}

$remoteApkPath = ($packagePathResult.Output.Split([Environment]::NewLine) |
    Where-Object { $_ -match "^package:" } |
    Select-Object -First 1).Trim().Substring("package:".Length)

Add-Line $lines "installed_package_present=True"
Add-Line $lines "installed_apk_path=$remoteApkPath"

$remoteHashResult = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("shell", "sha256sum", $remoteApkPath)
$hashAvailable = $false
$installedHash = ""
if ($remoteHashResult.ExitCode -eq 0 -and $remoteHashResult.Output -match "^[0-9a-fA-F]{64}") {
    $hashAvailable = $true
    $installedHash = $Matches[0].ToUpperInvariant()
    Add-Line $lines "installed_apk_sha256=$installedHash"
    Add-Line $lines "installed_apk_sha256_match=$($installedHash -eq $expectedHash)"
} else {
    Add-Line $lines "installed_apk_sha256=unavailable"
    Add-Line $lines "installed_apk_sha256_error=$($remoteHashResult.Output)"
}

$dump = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("shell", "dumpsys", "package", $PackageName)
$versionAvailable = $false
$versionOk = $true
if ($dump.ExitCode -eq 0) {
    $installedVersionCode = ""
    $installedVersionName = ""
    if ($dump.Output -match "versionCode=(\d+)") {
        $installedVersionCode = $Matches[1]
    }
    if ($dump.Output -match "versionName=([^\r\n]+)") {
        $installedVersionName = $Matches[1].Trim()
    }
    if ($installedVersionCode -or $installedVersionName) {
        $versionAvailable = $true
        Add-Line $lines "installed_version_code=$installedVersionCode"
        Add-Line $lines "installed_version_name=$installedVersionName"
        if ($expectedVersionCode) {
            Add-Line $lines "installed_version_code_match=$($installedVersionCode -eq $expectedVersionCode)"
            $versionOk = $versionOk -and ($installedVersionCode -eq $expectedVersionCode)
        }
        if ($expectedVersionName) {
            Add-Line $lines "installed_version_name_match=$($installedVersionName -eq $expectedVersionName)"
            $versionOk = $versionOk -and ($installedVersionName -eq $expectedVersionName)
        }
    }
    $interesting = $dump.Output.Split([Environment]::NewLine) |
        Where-Object {
            $_ -match "versionCode=|versionName=|firstInstallTime=|lastUpdateTime=|installerPackageName=|signing|Signing"
        } |
        Select-Object -First 16
    Add-Line $lines ""
    Add-Line $lines "[package_dump]"
    foreach ($line in $interesting) {
        Add-Line $lines $line.Trim()
    }
}

$launchOk = $true
if (-not $NoLaunch) {
    $launch = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("shell", "am", "start", "-W", "-n", "$PackageName/.MainActivity")
    Add-Line $lines ""
    Add-Line $lines "[launch]"
    Add-Line $lines "launch_exit_code=$($launch.ExitCode)"
    $launch.Output.Split([Environment]::NewLine) |
        Where-Object { -not [string]::IsNullOrWhiteSpace($_) } |
        ForEach-Object { Add-Line $lines $_.Trim() }
    $launchOk = $launch.ExitCode -eq 0 -and -not ($launch.Output -match "Error|Exception")
    Add-Line $lines "launch_ok=$launchOk"
}

if ($ShowLogs) {
    $logs = & $adb -s $Serial logcat -d -t 300 |
        Select-String -Pattern "FATAL EXCEPTION|AndroidRuntime|aiearbudmemory|license|release|Beta|Room|Audio|TTS"
    Add-Line $lines ""
    Add-Line $lines "[recent_logs]"
    foreach ($line in $logs) {
        Add-Line $lines $line.ToString()
    }
}

$hashOk = (-not $hashAvailable) -or ($installedHash -eq $expectedHash)
$verified = $hashOk -and $versionOk -and $launchOk
Add-Line $lines ""
Add-Line $lines "[result]"
Add-Line $lines "verification_status=$(if ($verified) { "passed" } else { "failed" })"
Add-Line $lines "hash_verified=$hashOk"
Add-Line $lines "version_verified=$versionOk"
Add-Line $lines "launch_verified=$launchOk"
Write-Report -Path $resolvedReportPath -Lines $lines

Write-Host "Signed Beta phone verification report: $resolvedReportPath"
if (-not $hashOk) {
    Write-Host "Installed APK hash does not match the distribution manifest."
    exit 6
}
if (-not $versionOk) {
    Write-Host "Installed APK version does not match the distribution manifest."
    exit 8
}
if (-not $launchOk) {
    Write-Host "App launch verification failed."
    exit 7
}
Write-Host "Signed Beta phone verification passed."
