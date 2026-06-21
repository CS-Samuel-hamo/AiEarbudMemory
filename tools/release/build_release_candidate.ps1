param(
    [string]$StoreFile = $env:AEM_RELEASE_STORE_FILE,
    [string]$StorePassword = $env:AEM_RELEASE_STORE_PASSWORD,
    [string]$KeyAlias = $env:AEM_RELEASE_KEY_ALIAS,
    [string]$KeyPassword = $env:AEM_RELEASE_KEY_PASSWORD,
    [string]$LicensePublicKeyBase64 = $env:AEM_LICENSE_PUBLIC_KEY_BASE64,
    [string]$LicensePublicKeyFile,
    [switch]$AllowUnsigned,
    [switch]$AllowDirty,
    [switch]$SkipTests
)

$ErrorActionPreference = "Stop"

function Resolve-RepoRoot {
    $scriptDir = Split-Path -Parent $MyInvocation.ScriptName
    return (Resolve-Path (Join-Path $scriptDir "..\..")).Path
}

function Require-Value($Name, $Value) {
    if ([string]::IsNullOrWhiteSpace($Value)) {
        throw "Missing required release setting: $Name. Pass it as a parameter or environment variable."
    }
}

function Invoke-Step($Description, [scriptblock]$Block) {
    Write-Host ""
    Write-Host "== $Description =="
    $global:LASTEXITCODE = 0
    & $Block
    if ($global:LASTEXITCODE -ne 0) {
        throw "$Description failed with exit code $global:LASTEXITCODE"
    }
}

function Read-ApkOutputMetadata($RepoRoot, $Apk) {
    $metadataPath = Join-Path $Apk.DirectoryName "output-metadata.json"
    if (-not (Test-Path -LiteralPath $metadataPath)) {
        return [pscustomobject]@{
            ApplicationId = ""
            VersionCode = ""
            VersionName = ""
        }
    }

    try {
        $metadata = Get-Content -Path $metadataPath -Raw -Encoding UTF8 | ConvertFrom-Json
        $element = $metadata.elements |
            Where-Object { $_.outputFile -eq $Apk.Name } |
            Select-Object -First 1
        if (-not $element) {
            $element = $metadata.elements | Select-Object -First 1
        }
        return [pscustomobject]@{
            ApplicationId = "$($metadata.applicationId)"
            VersionCode = "$($element.versionCode)"
            VersionName = "$($element.versionName)"
        }
    } catch {
        Write-Warning "Could not parse APK output metadata at ${metadataPath}: $($_.Exception.Message)"
        return [pscustomobject]@{
            ApplicationId = ""
            VersionCode = ""
            VersionName = ""
        }
    }
}

function Git-Commit {
    try {
        $commit = (& git rev-parse --short HEAD 2>$null).Trim()
        if ([string]::IsNullOrWhiteSpace($commit)) {
            return "unknown"
        }
        return $commit
    } catch {
        return "unknown"
    }
}

function Git-Dirty {
    try {
        $status = (& git status --short 2>$null)
        return -not [string]::IsNullOrWhiteSpace(($status -join "").Trim())
    } catch {
        return $true
    }
}

$repoRoot = Resolve-RepoRoot
Set-Location $repoRoot

$gitCommit = Git-Commit
$gitDirty = Git-Dirty
if ($gitDirty -and -not $AllowDirty) {
    throw "Refusing to build a release candidate from a dirty git worktree. Commit or stash changes, or pass -AllowDirty only for internal validation."
}

if ($LicensePublicKeyFile) {
    $LicensePublicKeyBase64 = (Get-Content -Path $LicensePublicKeyFile -Raw).Trim()
}

if (-not $AllowUnsigned) {
    Require-Value "AEM_RELEASE_STORE_FILE" $StoreFile
    Require-Value "AEM_RELEASE_STORE_PASSWORD" $StorePassword
    Require-Value "AEM_RELEASE_KEY_ALIAS" $KeyAlias
    Require-Value "AEM_RELEASE_KEY_PASSWORD" $KeyPassword
    Require-Value "AEM_LICENSE_PUBLIC_KEY_BASE64" $LicensePublicKeyBase64
    if (-not (Test-Path -LiteralPath $StoreFile)) {
        throw "Release keystore does not exist: $StoreFile"
    }
} else {
    Write-Warning "AllowUnsigned is set. This build is for pipeline validation only and must not be treated as a commercial release candidate."
}
if ($AllowDirty) {
    Write-Warning "AllowDirty is set. This build is for internal validation only and should not be sent to external testers."
}

$env:AEM_RELEASE_STORE_FILE = $StoreFile
$env:AEM_RELEASE_STORE_PASSWORD = $StorePassword
$env:AEM_RELEASE_KEY_ALIAS = $KeyAlias
$env:AEM_RELEASE_KEY_PASSWORD = $KeyPassword
$env:AEM_LICENSE_PUBLIC_KEY_BASE64 = $LicensePublicKeyBase64

if (-not $env:JAVA_HOME -and (Test-Path "D:\androidstudio\jbr")) {
    $env:JAVA_HOME = "D:\androidstudio\jbr"
}
if ($env:JAVA_HOME) {
    $env:Path = "$env:JAVA_HOME\bin;$env:Path"
}

$gradleArgs = @(
    "-Dorg.gradle.jvmargs=-Xmx768m -XX:MaxMetaspaceSize=384m -XX:+UseSerialGC -Xshare:off -Dfile.encoding=GBK",
    "-Dfile.encoding=GBK",
    "-Dkotlin.compiler.execution.strategy=in-process"
)

if (-not $SkipTests) {
    Invoke-Step "Run unit tests" {
        & .\gradlew.bat @gradleArgs testDebugUnitTest --no-daemon --max-workers=1
    }
    Invoke-Step "Run offline license tool self-test" {
        & .\tools\license\test_license_tool.ps1
    }
    Invoke-Step "Run raw backup conversion self-test" {
        & .\tools\android\test_raw_db_backup_to_json.ps1
    }
}

Invoke-Step "Build release APK" {
    & .\gradlew.bat @gradleArgs assembleRelease --no-daemon --max-workers=1
}

$releaseDir = Join-Path $repoRoot "app\build\outputs\apk\release"
$apks = Get-ChildItem -Path $releaseDir -Filter "*.apk" -File | Sort-Object LastWriteTime -Descending
if (-not $apks) {
    throw "No release APK was produced under $releaseDir"
}

$releaseApk = $apks | Where-Object { $_.Name -notmatch "unsigned" } | Select-Object -First 1
$unsignedApk = $apks | Where-Object { $_.Name -match "unsigned" } | Select-Object -First 1

if ($AllowUnsigned) {
    $selectedApk = if ($releaseApk) { $releaseApk } else { $unsignedApk }
} else {
    if (-not $releaseApk) {
        throw "Expected a signed release APK, but only unsigned output was found. Check release signing variables."
    }
    $selectedApk = $releaseApk
}

if (-not $selectedApk) {
    throw "Release APK selection failed."
}

$buildConfigPath = Join-Path $repoRoot "app\build\generated\source\buildConfig\release\com\aiearbudmemory\BuildConfig.java"
$buildConfig = if (Test-Path $buildConfigPath) { Get-Content -Path $buildConfigPath -Raw } else { "" }
$signingFlag = if ($buildConfig -match 'RELEASE_SIGNING_CONFIGURED = true') { "true" } else { "false" }
$publicKeyConfigured = if ($buildConfig -match 'LICENSE_PUBLIC_KEY_BASE64 = "";') { "false" } else { "true" }
$apkMetadata = Read-ApkOutputMetadata -RepoRoot $repoRoot -Apk $selectedApk

if (-not $AllowUnsigned -and $signingFlag -ne "true") {
    throw "BuildConfig says RELEASE_SIGNING_CONFIGURED=false. Refusing to mark this as a release candidate."
}
if (-not $AllowUnsigned -and $publicKeyConfigured -ne "true") {
    throw "BuildConfig has no license public key. Refusing to mark this as a release candidate."
}

$reportDir = Join-Path $repoRoot "app\build\outputs\release_candidate"
New-Item -ItemType Directory -Force -Path $reportDir | Out-Null
$reportPath = Join-Path $reportDir "release_candidate_report.txt"
$report = @(
    "AiEarbudMemory release candidate report",
    "generated_at=$(Get-Date -Format o)",
    "git_commit=$gitCommit",
    "git_dirty=$gitDirty",
    "allow_dirty=$AllowDirty",
    "allow_unsigned=$AllowUnsigned",
    "apk=$($selectedApk.FullName)",
    "apk_bytes=$($selectedApk.Length)",
    "apk_application_id=$($apkMetadata.ApplicationId)",
    "apk_version_code=$($apkMetadata.VersionCode)",
    "apk_version_name=$($apkMetadata.VersionName)",
    "release_signing_configured=$signingFlag",
    "license_public_key_configured=$publicKeyConfigured",
    "tests_run=$(-not $SkipTests)"
) -join [Environment]::NewLine
Set-Content -Path $reportPath -Value $report -Encoding UTF8

Write-Host ""
Write-Host "Release candidate build completed"
Write-Host "APK: $($selectedApk.FullName)"
Write-Host "Report: $reportPath"
