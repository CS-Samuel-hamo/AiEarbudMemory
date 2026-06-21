param(
    [string]$StoreFile = $env:AEM_RELEASE_STORE_FILE,
    [string]$StorePassword = $env:AEM_RELEASE_STORE_PASSWORD,
    [string]$KeyAlias = $env:AEM_RELEASE_KEY_ALIAS,
    [string]$KeyPassword = $env:AEM_RELEASE_KEY_PASSWORD,
    [string]$LicensePublicKeyBase64 = $env:AEM_LICENSE_PUBLIC_KEY_BASE64,
    [string]$LicensePublicKeyFile,
    [string]$ReleaseReportPath,
    [string]$DistributionManifestPath,
    [string]$StoreReviewPackDir,
    [switch]$AllowUnsignedValidation
)

$ErrorActionPreference = "Stop"

function Resolve-RepoRoot {
    $scriptDir = Split-Path -Parent $MyInvocation.ScriptName
    return (Resolve-Path (Join-Path $scriptDir "..\..")).Path
}

function Latest-Directory($Path) {
    if (-not (Test-Path -LiteralPath $Path)) {
        return $null
    }
    return Get-ChildItem -Path $Path -Directory |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1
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

function Is-TrueValue($Value) {
    return "$Value".Equals("true", [System.StringComparison]::OrdinalIgnoreCase)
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
if ($LicensePublicKeyFile) {
    if (Test-Path -LiteralPath $LicensePublicKeyFile) {
        $LicensePublicKeyBase64 = (Get-Content -Path $LicensePublicKeyFile -Raw).Trim()
    } else {
        $LicensePublicKeyBase64 = ""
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

$currentCommit = Git-Commit
$currentDirty = Git-Dirty
if ($currentDirty) {
    Add-Fail "git_clean" "Current git worktree is dirty at $currentCommit."
} else {
    Add-Pass "git_clean" "Current git worktree is clean at $currentCommit."
}

$signingInputs = @(
    @{ Name = "AEM_RELEASE_STORE_FILE"; Value = $StoreFile },
    @{ Name = "AEM_RELEASE_STORE_PASSWORD"; Value = $StorePassword },
    @{ Name = "AEM_RELEASE_KEY_ALIAS"; Value = $KeyAlias },
    @{ Name = "AEM_RELEASE_KEY_PASSWORD"; Value = $KeyPassword }
)
foreach ($input in $signingInputs) {
    if ([string]::IsNullOrWhiteSpace($input.Value)) {
        if ($AllowUnsignedValidation) {
            Add-Warn $input.Name "Missing; unsigned pipeline validation can continue, but signed Beta cannot."
        } else {
            Add-Fail $input.Name "Missing; required for signed Beta release candidate."
        }
    } else {
        Add-Pass $input.Name "Set. Value is intentionally not printed."
    }
}
if ([string]::IsNullOrWhiteSpace($StoreFile)) {
    if ($AllowUnsignedValidation) {
        Add-Warn "release_keystore_exists" "No keystore path supplied."
    } else {
        Add-Fail "release_keystore_exists" "No keystore path supplied."
    }
} elseif (Test-Path -LiteralPath $StoreFile) {
    Add-Pass "release_keystore_exists" $StoreFile
} else {
    Add-Fail "release_keystore_exists" "Keystore path does not exist: $StoreFile"
}

if ([string]::IsNullOrWhiteSpace($LicensePublicKeyBase64)) {
    if ($AllowUnsignedValidation) {
        Add-Warn "license_public_key" "Missing; unsigned pipeline validation can continue, but signed Beta cannot activate signed Pro licenses."
    } else {
        Add-Fail "license_public_key" "Missing; required for signed Beta release candidate."
    }
} else {
    Add-Pass "license_public_key" "Set with length $($LicensePublicKeyBase64.Length). Raw key is intentionally not printed."
}

if (-not [string]::IsNullOrWhiteSpace($ReleaseReportPath) -and (Test-Path -LiteralPath $ReleaseReportPath)) {
    Add-Pass "release_report_exists" $ReleaseReportPath
    $releaseCommit = Report-Value $release "git_commit"
    if ($releaseCommit -eq $currentCommit) {
        Add-Pass "release_report_commit" "release=$releaseCommit current=$currentCommit"
    } else {
        Add-Fail "release_report_commit" "Release report commit '$releaseCommit' does not match current '$currentCommit'."
    }
    if (Is-TrueValue (Report-Value $release "tests_run")) {
        Add-Pass "release_tests_run" "tests_run=True"
    } else {
        Add-Fail "release_tests_run" "Release report does not show tests_run=True."
    }
      if (Is-TrueValue (Report-Value $release "allow_unsigned")) {
          if ($AllowUnsignedValidation) {
              Add-Warn "release_signed" "Release report is unsigned validation only."
        } else {
            Add-Fail "release_signed" "Release report was built with allow_unsigned=True."
        }
    } elseif (Is-TrueValue (Report-Value $release "release_signing_configured")) {
        Add-Pass "release_signed" "Release signing configured."
      } else {
          Add-Fail "release_signed" "Release signing is not configured."
      }
      $releaseVersionName = Report-Value $release "apk_version_name"
      $releaseVersionCode = Report-Value $release "apk_version_code"
      if ($releaseVersionName -and $releaseVersionCode) {
          Add-Pass "release_apk_version" "$releaseVersionName ($releaseVersionCode)"
      } else {
          Add-Fail "release_apk_version" "Release report must include apk_version_name and apk_version_code."
      }
  } else {
      Add-Fail "release_report_exists" "Build a release candidate first."
  }

if (-not [string]::IsNullOrWhiteSpace($DistributionManifestPath) -and (Test-Path -LiteralPath $DistributionManifestPath)) {
    Add-Pass "distribution_manifest_exists" $DistributionManifestPath
    $classification = Report-Value $distribution "classification"
    if ($classification -eq "SIGNED_BETA_CANDIDATE") {
        Add-Pass "distribution_classification" $classification
    } elseif ($AllowUnsignedValidation -and $classification -eq "UNSIGNED_PIPELINE_VALIDATION_ONLY") {
        Add-Warn "distribution_classification" $classification
    } else {
        Add-Fail "distribution_classification" "Expected SIGNED_BETA_CANDIDATE, got '$classification'."
    }
      if (Is-TrueValue (Report-Value $distribution "tests_run")) {
          Add-Pass "distribution_tests_run" "tests_run=True"
      } else {
          Add-Fail "distribution_tests_run" "Distribution manifest does not show tests_run=True."
      }
      $distributionVersionName = Report-Value $distribution "apk_version_name"
      $distributionVersionCode = Report-Value $distribution "apk_version_code"
      if ($distributionVersionName -and $distributionVersionCode) {
          Add-Pass "distribution_apk_version" "$distributionVersionName ($distributionVersionCode)"
      } else {
          Add-Fail "distribution_apk_version" "Distribution manifest must include apk_version_name and apk_version_code."
      }
  } else {
      Add-Warn "distribution_manifest_exists" "Package beta distribution after building a candidate."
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
} else {
    Add-Warn "store_review_pack_exists" "Generate store review pack before release audit."
}

Write-Host "AiEarbudMemory release environment preflight"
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
