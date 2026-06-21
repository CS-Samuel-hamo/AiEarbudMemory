param(
    [string]$ReleaseReportPath,
    [string]$DistributionManifestPath,
    [string]$StoreReviewPackDir,
    [string]$LedgerDir,
    [string]$TesterLabel
)

$ErrorActionPreference = "Stop"

function Resolve-RepoRoot {
    $scriptDir = Split-Path -Parent $MyInvocation.ScriptName
    return (Resolve-Path (Join-Path $scriptDir "..\..")).Path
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

function Latest-Directory($Path) {
    if (-not (Test-Path -LiteralPath $Path)) {
        return $null
    }
    return Get-ChildItem -Path $Path -Directory |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1
}

function Report-Value($Values, $Name) {
    if ($Values.ContainsKey($Name) -and -not [string]::IsNullOrWhiteSpace($Values[$Name])) {
        return $Values[$Name]
    }
    return ""
}

function Is-TrueValue($Value) {
    return "$Value".Equals("true", [System.StringComparison]::OrdinalIgnoreCase)
}

function Normalize-PathOrBlank($Path) {
    if ([string]::IsNullOrWhiteSpace($Path)) {
        return ""
    }
    return [System.IO.Path]::GetFullPath($Path)
}

function File-Exists($Path) {
    return -not [string]::IsNullOrWhiteSpace($Path) -and (Test-Path -LiteralPath $Path)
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

if ([string]::IsNullOrWhiteSpace($ReleaseReportPath)) {
    $candidate = Join-Path $repoRoot "app\build\outputs\release_candidate\release_candidate_report.txt"
    if (Test-Path -LiteralPath $candidate) {
        $ReleaseReportPath = $candidate
    }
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
if ([string]::IsNullOrWhiteSpace($StoreReviewPackDir)) {
    $latestStoreReview = Latest-Directory (Join-Path $repoRoot "app\build\outputs\store_review")
    if ($latestStoreReview) {
        $StoreReviewPackDir = $latestStoreReview.FullName
    }
}

$release = Read-KeyValueReport $ReleaseReportPath
$distribution = Read-KeyValueReport $DistributionManifestPath
$checks = New-Object System.Collections.Generic.List[object]

function Add-Result($Level, $Name, $Detail) {
    $script:checks.Add([pscustomobject]@{
        Level = $Level
        Name = $Name
        Detail = $Detail
    })
}

function Add-Pass($Name, $Detail) { Add-Result "PASS" $Name $Detail }
function Add-Warn($Name, $Detail) { Add-Result "WARN" $Name $Detail }
function Add-Fail($Name, $Detail) { Add-Result "FAIL" $Name $Detail }

if (File-Exists $ReleaseReportPath) {
    Add-Pass "release_report_exists" $ReleaseReportPath
} else {
    Add-Fail "release_report_exists" "Missing release report. Build a release candidate first."
}

if (File-Exists $DistributionManifestPath) {
    Add-Pass "distribution_manifest_exists" $DistributionManifestPath
} else {
    Add-Fail "distribution_manifest_exists" "Missing distribution manifest. Package beta distribution first."
}

$currentCommit = Git-Commit
$currentDirty = Git-Dirty
if ($currentDirty) {
    Add-Fail "current_git_clean" "Current git worktree is dirty."
} else {
    Add-Pass "current_git_clean" "Current git worktree is clean at $currentCommit."
}

$classification = Report-Value $distribution "classification"
if ($classification -eq "SIGNED_BETA_CANDIDATE") {
    Add-Pass "distribution_classification" $classification
} else {
    Add-Fail "distribution_classification" "Expected SIGNED_BETA_CANDIDATE, got '$classification'."
}

if (Is-TrueValue (Report-Value $release "release_signing_configured")) {
    Add-Pass "release_signing_configured" "Release report says signing is configured."
} else {
    Add-Fail "release_signing_configured" "Release report does not show signing configured."
}

if (Is-TrueValue (Report-Value $release "license_public_key_configured")) {
    Add-Pass "license_public_key_configured" "Release report says license public key is configured."
} else {
    Add-Fail "license_public_key_configured" "Release report does not show license public key configured."
}

if (Is-TrueValue (Report-Value $release "tests_run") -and Is-TrueValue (Report-Value $distribution "tests_run")) {
    Add-Pass "tests_run" "Release report and distribution manifest both show tests_run=True."
} else {
    Add-Fail "tests_run" "Release tests must be true in both release report and distribution manifest."
}

if (Is-TrueValue (Report-Value $release "git_dirty")) {
    Add-Fail "release_git_clean" "Release report was built from dirty source."
} else {
    Add-Pass "release_git_clean" "Release report git_dirty is false."
}

if (Is-TrueValue (Report-Value $distribution "git_dirty") -or Is-TrueValue (Report-Value $distribution "release_git_dirty")) {
    Add-Fail "distribution_git_clean" "Distribution manifest shows dirty current or release source."
} else {
    Add-Pass "distribution_git_clean" "Distribution manifest git dirty flags are false."
}

$releaseCommit = Report-Value $release "git_commit"
$distributionReleaseCommit = Report-Value $distribution "release_git_commit"
$distributionCommit = Report-Value $distribution "git_commit"
if ($releaseCommit -and $distributionReleaseCommit -and $releaseCommit -eq $distributionReleaseCommit -and $distributionCommit -eq $currentCommit) {
    Add-Pass "commit_match" "release=$releaseCommit distribution_release=$distributionReleaseCommit current=$currentCommit"
} else {
    Add-Fail "commit_match" "Expected release, distribution, and current commits to match. release='$releaseCommit' distribution_release='$distributionReleaseCommit' current='$currentCommit'."
}

$distributionReleaseReport = Report-Value $distribution "release_report"
if ($distributionReleaseReport) {
    if ((Normalize-PathOrBlank $distributionReleaseReport) -eq (Normalize-PathOrBlank $ReleaseReportPath)) {
        Add-Pass "distribution_release_report_match" $distributionReleaseReport
    } else {
        Add-Fail "distribution_release_report_match" "Distribution references '$distributionReleaseReport' but audit uses '$ReleaseReportPath'."
    }
} else {
    Add-Fail "distribution_release_report_match" "Distribution manifest has no release_report field."
}

$reportedApk = Report-Value $distribution "apk"
$reportedHash = Report-Value $distribution "apk_sha256"
$reportedBytes = Report-Value $distribution "apk_bytes"
$releaseVersionCode = Report-Value $release "apk_version_code"
$releaseVersionName = Report-Value $release "apk_version_name"
$distributionVersionCode = Report-Value $distribution "apk_version_code"
$distributionVersionName = Report-Value $distribution "apk_version_name"
if (-not [string]::IsNullOrWhiteSpace($reportedApk) -and (Test-Path -LiteralPath $reportedApk)) {
    $apk = Get-Item -LiteralPath $reportedApk
    $actualHash = (Get-FileHash -Path $apk.FullName -Algorithm SHA256).Hash
    if ($reportedHash -eq $actualHash) {
        Add-Pass "apk_sha256_match" $actualHash
    } else {
        Add-Fail "apk_sha256_match" "Manifest hash '$reportedHash' does not match actual '$actualHash'."
    }
    if ("$($apk.Length)" -eq "$reportedBytes") {
        Add-Pass "apk_size_match" "$($apk.Length) bytes"
    } else {
        Add-Fail "apk_size_match" "Manifest size '$reportedBytes' does not match actual '$($apk.Length)'."
    }
} else {
    Add-Fail "apk_exists" "APK path from distribution manifest is missing: $reportedApk"
}

if ($releaseVersionCode -and $releaseVersionName -and $distributionVersionCode -and $distributionVersionName) {
    if ($releaseVersionCode -eq $distributionVersionCode -and $releaseVersionName -eq $distributionVersionName) {
        Add-Pass "apk_version_metadata" "$distributionVersionName ($distributionVersionCode)"
    } else {
        Add-Fail "apk_version_metadata" "Release version '$releaseVersionName ($releaseVersionCode)' differs from distribution '$distributionVersionName ($distributionVersionCode)'."
    }
} else {
    Add-Fail "apk_version_metadata" "Release report and distribution manifest must include apk_version_name and apk_version_code."
}

if (-not [string]::IsNullOrWhiteSpace($StoreReviewPackDir) -and (Test-Path -LiteralPath $StoreReviewPackDir)) {
    $requiredReviewFiles = @(
        "permission_disclosure.md",
        "commercial_terms_draft.md",
        "data_safety_draft.md",
        "store_listing_draft.md",
        "support_incident_playbook.md",
        "release_evidence_summary.md",
        "review_warnings.md",
        "review_pack_manifest.txt"
    )
    $missingReviewFiles = @()
    foreach ($file in $requiredReviewFiles) {
        if (-not (Test-Path -LiteralPath (Join-Path $StoreReviewPackDir $file))) {
            $missingReviewFiles += $file
        }
    }
    if ($missingReviewFiles.Count -eq 0) {
        Add-Pass "store_review_pack_files" $StoreReviewPackDir
    } else {
        Add-Fail "store_review_pack_files" "Missing files: $($missingReviewFiles -join ', ')"
    }
    $warningsPath = Join-Path $StoreReviewPackDir "review_warnings.md"
    if (Test-Path -LiteralPath $warningsPath) {
        $warningText = Get-Content -Path $warningsPath -Raw -Encoding UTF8
        $warningBullets = ([regex]::Matches($warningText, "(?m)^- ")).Count
        if ($warningBullets -gt 0) {
            Add-Warn "store_review_warnings" "$warningBullets warning(s) in review_warnings.md."
        } else {
            Add-Pass "store_review_warnings" "No generated warning bullets."
        }
    }
} else {
    Add-Warn "store_review_pack_exists" "No store review pack found; generate one before human review."
}

if ($LedgerDir) {
    $ledgerCsv = Join-Path $LedgerDir "beta_release_ledger.csv"
    if (Test-Path -LiteralPath $ledgerCsv) {
        $rows = Import-Csv -Path $ledgerCsv
        $matchingRows = $rows | Where-Object {
            $_.action -eq "Distribute" -and
            ([string]::IsNullOrWhiteSpace($TesterLabel) -or $_.tester_label -eq $TesterLabel) -and
            $_.apk_sha256 -eq $reportedHash -and
            $_.classification -eq "SIGNED_BETA_CANDIDATE"
        }
        if ($matchingRows) {
            Add-Pass "ledger_distribution_record" "Found $(@($matchingRows).Count) matching distribution record(s)."
        } else {
            Add-Fail "ledger_distribution_record" "No matching Distribute row for APK SHA256 '$reportedHash'."
        }
    } else {
        Add-Fail "ledger_distribution_record" "Ledger CSV does not exist: $ledgerCsv"
    }
} else {
    Add-Warn "ledger_distribution_record" "No ledger directory supplied; distribution ledger was not audited."
}

Write-Host "AiEarbudMemory beta release audit"
foreach ($check in $checks) {
    Write-Host "[$($check.Level)] $($check.Name): $($check.Detail)"
}

$failCount = @($checks | Where-Object { $_.Level -eq "FAIL" }).Count
$warnCount = @($checks | Where-Object { $_.Level -eq "WARN" }).Count
Write-Host ""
Write-Host "Summary: $failCount failure(s), $warnCount warning(s)."

if ($failCount -gt 0) {
    exit 1
}
