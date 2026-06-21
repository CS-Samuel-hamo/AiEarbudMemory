param(
    [string]$ApkPath = "app\build\outputs\apk\debug\app-debug.apk",
    [string]$Serial = "",
    [switch]$ShowLogs
)

$ErrorActionPreference = "Stop"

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
Write-Host "Installing $($apkInfo.FullName) ($sizeMb MB) to $Serial"

& $adb -s $Serial install -r -g $apkInfo.FullName
if ($LASTEXITCODE -ne 0) {
    throw "adb install failed with exit code $LASTEXITCODE"
}

Write-Host "Starting AiEarbudMemory"
& $adb -s $Serial shell am start -n com.aiearbudmemory/.MainActivity
if ($LASTEXITCODE -ne 0) {
    throw "adb start failed with exit code $LASTEXITCODE"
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
