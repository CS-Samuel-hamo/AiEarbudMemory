param(
    [string]$ApkPath = "app\build\outputs\apk\debug\app-debug.apk",
    [string]$Serial = "",
    [switch]$CheckOnly,
    [switch]$AllowKeepDataUninstall,
    [switch]$AllowDataLossUninstall,
    [switch]$NoLaunch,
    [switch]$ShowLogs
)

$ErrorActionPreference = "Stop"

if ($AllowKeepDataUninstall -and $AllowDataLossUninstall) {
    throw "Pass either -AllowKeepDataUninstall or -AllowDataLossUninstall, not both."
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

$adb = Resolve-Adb
$resolvedApk = Resolve-Path -LiteralPath $ApkPath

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

$apkInfo = Get-Item -LiteralPath $resolvedApk
$sizeMb = [math]::Round($apkInfo.Length / 1MB, 1)
$hash = (Get-FileHash -Path $apkInfo.FullName -Algorithm SHA256).Hash
Write-Host "Installing $($apkInfo.FullName) ($sizeMb MB) to $Serial"
Write-Host "SHA256: $hash"

$installedStatus = Get-InstalledPackageStatus -Adb $adb -Serial $Serial
Write-InstalledPackageStatus -Status $installedStatus

if ($CheckOnly) {
    Write-Host ""
    Write-Host "CheckOnly is set. No install or uninstall was attempted."
    Write-Host "If a later install fails with INSTALL_FAILED_UPDATE_INCOMPATIBLE, the phone has the same package id signed with another key."
    Write-Host "Use -AllowKeepDataUninstall to try preserving app data, or -AllowDataLossUninstall only when deleting old app-local data is acceptable."
    exit 0
}

$install = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("install", "-r", "-g", $apkInfo.FullName)
if ($install.ExitCode -ne 0) {
    Write-Host $install.Output
    $signatureMismatch = $install.Output -match "INSTALL_FAILED_UPDATE_INCOMPATIBLE|signatures do not match|inconsistent certificates"
    if ($signatureMismatch -and -not $AllowKeepDataUninstall -and -not $AllowDataLossUninstall) {
        Write-Host ""
        Write-Host "Install failed because the phone already has com.aiearbudmemory signed with a different key."
        Write-Host "No data was deleted."
        Write-Host "Try this first:"
        Write-Host "  .\tools\android\install_debug_apk.ps1 -CheckOnly"
        Write-Host "If the old app can still open, export a JSON backup from 资料库 or 设置 first."
        Write-Host "Then use:"
        Write-Host "  .\tools\android\install_debug_apk.ps1 -AllowKeepDataUninstall"
        Write-Host "Use -AllowDataLossUninstall only if deleting old app-local data is acceptable."
        exit 4
    }
    if (-not $signatureMismatch) {
        throw "adb install failed with exit code $($install.ExitCode)"
    } elseif ($AllowKeepDataUninstall) {
        Write-Warning "AllowKeepDataUninstall is set. Running 'adb uninstall -k com.aiearbudmemory' will remove the old APK but ask Android to keep app-local data."
        Write-Warning "Data preservation is device/OS dependent. Export a JSON backup first if the old build can still open."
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
        $install = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("install", "-r", "-g", $apkInfo.FullName)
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
        $install = Invoke-Adb -Adb $adb -Serial $Serial -AdbArgs @("install", "-r", "-g", $apkInfo.FullName)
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
    & $adb -s $Serial shell am start -n com.aiearbudmemory/.MainActivity
    if ($LASTEXITCODE -ne 0) {
        throw "adb start failed with exit code $LASTEXITCODE"
    }
}

Write-Host ""
Write-Host "Phone verification:"
Write-Host "  1. Open Diagnostics"
Write-Host "  2. Tap 测试本地 Embedding"
Write-Host "  3. Tap 测试本地 STT"
Write-Host "  4. Tap 测试本地 TTS 朗读"

if ($ShowLogs) {
    Write-Host ""
    Write-Host "Recent app logs:"
    & $adb -s $Serial logcat -d -t 300 |
        Select-String -Pattern "FATAL EXCEPTION|AndroidRuntime|aiearbudmemory|sherpa|onnx|SenseVoice|Piper|Embedding"
}
