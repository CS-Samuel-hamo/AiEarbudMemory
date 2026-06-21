param(
    [string]$ApkPath,
    [string]$ReportPath,
    [string]$TesterCohort = "manual-beta",
    [string]$Notes = "",
    [switch]$AllowUnsigned,
    [switch]$AllowUntested,
    [switch]$CopyApk
)

$ErrorActionPreference = "Stop"

function Resolve-RepoRoot {
    $scriptDir = Split-Path -Parent $MyInvocation.ScriptName
    return (Resolve-Path (Join-Path $scriptDir "..\..")).Path
}

function Read-KeyValueReport($Path) {
    $values = @{}
    if (-not (Test-Path -LiteralPath $Path)) {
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

function Latest-ReleaseApk($RepoRoot) {
    $releaseDir = Join-Path $RepoRoot "app\build\outputs\apk\release"
    if (-not (Test-Path -LiteralPath $releaseDir)) {
        return $null
    }
    return Get-ChildItem -Path $releaseDir -Filter "*.apk" -File |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1
}

function Report-Bool($Values, $Name) {
    return $Values.ContainsKey($Name) -and $Values[$Name].Equals("true", [System.StringComparison]::OrdinalIgnoreCase)
}

$repoRoot = Resolve-RepoRoot
Set-Location $repoRoot

if ([string]::IsNullOrWhiteSpace($ReportPath)) {
    $ReportPath = Join-Path $repoRoot "app\build\outputs\release_candidate\release_candidate_report.txt"
}

$report = Read-KeyValueReport $ReportPath

if ([string]::IsNullOrWhiteSpace($ApkPath) -and $report.ContainsKey("apk")) {
    $ApkPath = $report["apk"]
}
if ([string]::IsNullOrWhiteSpace($ApkPath)) {
    $latestApk = Latest-ReleaseApk $repoRoot
    if ($latestApk) {
        $ApkPath = $latestApk.FullName
    }
}
if ([string]::IsNullOrWhiteSpace($ApkPath) -or -not (Test-Path -LiteralPath $ApkPath)) {
    throw "No APK found. Build a release candidate first or pass -ApkPath."
}

$apk = Get-Item -LiteralPath $ApkPath
$reportAllowsUnsigned = Report-Bool $report "allow_unsigned"
$apkLooksUnsigned = $apk.Name -match "unsigned"
$signingConfigured = Report-Bool $report "release_signing_configured"
$licenseKeyConfigured = Report-Bool $report "license_public_key_configured"
$testsRun = Report-Bool $report "tests_run"
$isUnsigned = $reportAllowsUnsigned -or $apkLooksUnsigned -or (-not $signingConfigured)

if ($isUnsigned -and -not $AllowUnsigned) {
    throw "Refusing to create a beta distribution package from an unsigned build. Pass -AllowUnsigned only for internal pipeline validation."
}

if (-not $isUnsigned -and -not $licenseKeyConfigured) {
    throw "Refusing to create a beta distribution package without the license public key configured."
}

if (-not $isUnsigned -and -not $testsRun -and -not $AllowUntested) {
    throw "Refusing to create a beta distribution package from a signed build that skipped tests. Rebuild without -SkipTests, or pass -AllowUntested only for internal validation."
}

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$outputDir = Join-Path $repoRoot "app\build\outputs\beta_distribution\$timestamp"
New-Item -ItemType Directory -Force -Path $outputDir | Out-Null

$hash = Get-FileHash -Path $apk.FullName -Algorithm SHA256
$gitCommit = try {
    (& git rev-parse --short HEAD 2>$null).Trim()
} catch {
    "unknown"
}
if ([string]::IsNullOrWhiteSpace($gitCommit)) {
    $gitCommit = "unknown"
}

$classification = if ($isUnsigned) {
    "UNSIGNED_PIPELINE_VALIDATION_ONLY"
} elseif (-not $testsRun) {
    "SIGNED_UNTESTED_VALIDATION_ONLY"
} else {
    "SIGNED_BETA_CANDIDATE"
}

$copiedApkPath = ""
if ($CopyApk) {
    $targetApk = Join-Path $outputDir $apk.Name
    Copy-Item -LiteralPath $apk.FullName -Destination $targetApk -Force
    $copiedApkPath = $targetApk
}

$manifestPath = Join-Path $outputDir "distribution_manifest.txt"
$manifest = @(
    "AiEarbudMemory beta distribution manifest",
    "generated_at=$(Get-Date -Format o)",
    "classification=$classification",
    "tester_cohort=$TesterCohort",
    "git_commit=$gitCommit",
    "apk=$($apk.FullName)",
    "apk_copied_to=$copiedApkPath",
    "apk_bytes=$($apk.Length)",
    "apk_sha256=$($hash.Hash)",
    "release_report=$ReportPath",
    "release_signing_configured=$signingConfigured",
    "license_public_key_configured=$licenseKeyConfigured",
    "tests_run=$testsRun",
    "allow_unsigned_flag=$AllowUnsigned",
    "allow_untested_flag=$AllowUntested",
    "notes=$Notes"
) -join [Environment]::NewLine
Set-Content -Path $manifestPath -Value $manifest -Encoding UTF8

$handoutPath = Join-Path $outputDir "tester_handout.md"
$handout = @(
    "# AiEarbudMemory Beta Tester Handout",
    "",
    "Classification: $classification",
    "",
    "APK:",
    "",
    "- Path: $($apk.FullName)",
    "- SHA256: $($hash.Hash)",
    "- Size: $($apk.Length) bytes",
    "- Tests run: $testsRun",
    "",
    "Tester flow:",
    "",
    "1. Install this exact APK and confirm the SHA256 if the file was transferred.",
    "2. Open Settings and run provider checks, or keep MOCK_MODE for offline workflow testing.",
    "3. Create a real learning domain.",
    "4. Run at least three conversation turns.",
    "5. Generate a session summary.",
    "6. Say or tap remember-this, review the memory preview, and confirm only if correct.",
    "7. Generate a learning note or question tree artifact.",
    "8. Export Markdown and verify the exported file is readable.",
    "9. Use continue-last to resume the same domain.",
    "10. Export a beta problem report if any step fails.",
    "",
    "Rules:",
    "",
    "- Do not treat unsigned validation builds as commercial release candidates.",
    "- Do not send signed-but-untested validation builds to external testers.",
    "- Do not send API keys, license private keys, or payment data in tester feedback.",
    "- Search results and external provider responses should not be saved as long-term memory unless the tester explicitly confirms the memory preview.",
    "",
    "Notes:",
    "",
    $Notes
) -join [Environment]::NewLine
Set-Content -Path $handoutPath -Value $handout -Encoding UTF8

Write-Host "Beta distribution package created"
Write-Host "Manifest: $manifestPath"
Write-Host "Handout: $handoutPath"
