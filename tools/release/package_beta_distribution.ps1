param(
    [string]$ApkPath,
    [string]$ReportPath,
    [string]$TesterCohort = "manual-beta",
    [string]$Notes = "",
    [switch]$AllowUnsigned,
    [switch]$AllowUntested,
    [switch]$AllowDirtySource,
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
$reportGitDirty = Report-Bool $report "git_dirty"
$reportGitCommit = if ($report.ContainsKey("git_commit")) { $report["git_commit"] } else { "unknown" }
$apkApplicationId = if ($report.ContainsKey("apk_application_id")) { $report["apk_application_id"] } else { "" }
$apkVersionCode = if ($report.ContainsKey("apk_version_code")) { $report["apk_version_code"] } else { "" }
$apkVersionName = if ($report.ContainsKey("apk_version_name")) { $report["apk_version_name"] } else { "" }
$currentGitCommit = Git-Commit
$currentGitDirty = Git-Dirty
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

if (-not $isUnsigned -and $reportGitDirty -and -not $AllowDirtySource) {
    throw "Refusing to create a beta distribution package from a release build made with a dirty git worktree. Rebuild from clean git, or pass -AllowDirtySource only for internal validation."
}

if (-not $isUnsigned -and $currentGitDirty -and -not $AllowDirtySource) {
    throw "Refusing to create a beta distribution package while the current git worktree is dirty. Commit or stash changes, or pass -AllowDirtySource only for internal validation."
}

if (-not $isUnsigned -and $reportGitCommit -ne "unknown" -and $currentGitCommit -ne "unknown" -and $reportGitCommit -ne $currentGitCommit -and -not $AllowDirtySource) {
    throw "Refusing to create a beta distribution package because current git commit ($currentGitCommit) differs from release build commit ($reportGitCommit). Rebuild the release candidate, or pass -AllowDirtySource only for internal validation."
}

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$outputDir = Join-Path $repoRoot "app\build\outputs\beta_distribution\$timestamp"
New-Item -ItemType Directory -Force -Path $outputDir | Out-Null

$hash = Get-FileHash -Path $apk.FullName -Algorithm SHA256
$classification = if ($isUnsigned) {
    "UNSIGNED_PIPELINE_VALIDATION_ONLY"
} elseif ($reportGitDirty -or $currentGitDirty -or ($reportGitCommit -ne "unknown" -and $currentGitCommit -ne "unknown" -and $reportGitCommit -ne $currentGitCommit)) {
    "SIGNED_SOURCE_UNVERIFIED_VALIDATION_ONLY"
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
    "git_commit=$currentGitCommit",
    "git_dirty=$currentGitDirty",
    "release_git_commit=$reportGitCommit",
    "release_git_dirty=$reportGitDirty",
    "apk=$($apk.FullName)",
    "apk_copied_to=$copiedApkPath",
    "apk_bytes=$($apk.Length)",
    "apk_sha256=$($hash.Hash)",
    "apk_application_id=$apkApplicationId",
    "apk_version_code=$apkVersionCode",
    "apk_version_name=$apkVersionName",
    "release_report=$ReportPath",
    "release_signing_configured=$signingConfigured",
    "license_public_key_configured=$licenseKeyConfigured",
    "tests_run=$testsRun",
    "allow_unsigned_flag=$AllowUnsigned",
    "allow_untested_flag=$AllowUntested",
    "allow_dirty_source_flag=$AllowDirtySource",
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
    "- Version: $apkVersionName ($apkVersionCode)",
    "- Tests run: $testsRun",
    "- Release commit: $reportGitCommit",
    "- Current commit: $currentGitCommit",
    "",
    "Tester flow:",
    "",
    "1. Run tools/android/install_signed_beta_apk.ps1 with -CheckOnly and this distribution_manifest.txt before installing.",
    "2. If an older app is already installed, export/copy a backup first. Prefer the full local JSON backup export; newer builds expose it as Library -> Share JSON or Save JSON.",
    "3. Run tools/android/collect_backup_evidence.ps1 to pull and validate the latest JSON backup when the old install is debuggable. If no JSON exists, it can collect a raw Room database .tar as migration evidence.",
    "4. If only a raw .tar backup exists, run tools/android/convert_raw_db_backup_to_json.ps1 to create a user-readable JSON fallback before migration.",
    "5. Install this exact APK with tools/android/install_signed_beta_apk.ps1 and -BackupEvidencePath, then confirm the SHA256 if the file was transferred.",
    "6. The installer runs post-install phone verification automatically; re-run tools/android/verify_signed_beta_install.ps1 only when needed.",
    "7. If upgrading from an older app, open Library and confirm old sessions/memories survived. If they are missing, use Library -> Import JSON with the validated backup. If there was no old data, mark this migration/restore check as passed.",
    "8. Open Settings and run provider checks, or keep MOCK_MODE for offline workflow testing.",
    "9. Create a real learning domain.",
    "10. Run at least three conversation turns.",
    "11. Generate a session summary.",
    "12. Say or tap remember-this, review the memory preview, and confirm only if correct.",
    "13. Generate a learning note or question tree artifact.",
    "14. Export Markdown and verify the exported file is readable.",
    "15. Use continue-last to resume the same domain.",
    "16. Export a beta problem report if any step fails.",
    "",
    "Rules:",
    "",
    "- Do not treat unsigned validation builds as commercial release candidates.",
    "- Do not send signed-but-untested validation builds to external testers.",
    "- Do not send dirty-source or commit-mismatched validation builds to external testers.",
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
