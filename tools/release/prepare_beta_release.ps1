param(
    [string]$TesterCohort = "first-10-testers",
    [string]$Notes = "",
    [string]$SupportEmail = "support@example.com",
    [string]$PrivacyUrl = "TBD",
    [string]$WebsiteUrl = "TBD",
    [string]$ReleaseEnvFile,
    [string]$ReleaseSecretsDir,
    [string]$LedgerDir,
    [string]$TesterLabel,
    [string]$LicenseManifestPath,
    [switch]$UnsignedValidation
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

function Invoke-Step($Description, [scriptblock]$Block) {
    Write-Host ""
    Write-Host "== $Description =="
    $global:LASTEXITCODE = 0
    & $Block
    if ($global:LASTEXITCODE -ne 0) {
        throw "$Description failed with exit code $global:LASTEXITCODE"
    }
}

function Assert-OutsideRepo($RepoRoot, $TargetPath, $Description) {
    $repoFull = [System.IO.Path]::GetFullPath($RepoRoot).TrimEnd('\')
    $targetFull = [System.IO.Path]::GetFullPath($TargetPath).TrimEnd('\')
    if ($targetFull.Equals($repoFull, [System.StringComparison]::OrdinalIgnoreCase) -or
        $targetFull.StartsWith("$repoFull\", [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing to load $Description from inside the repository: $targetFull"
    }
}

$repoRoot = Resolve-RepoRoot
Set-Location $repoRoot

if ($ReleaseEnvFile -and $ReleaseSecretsDir) {
    throw "Pass either -ReleaseEnvFile or -ReleaseSecretsDir, not both."
}
if ($ReleaseSecretsDir) {
    $ReleaseEnvFile = Join-Path ([System.IO.Path]::GetFullPath($ReleaseSecretsDir)) "release.env.ps1"
}
if ($ReleaseEnvFile) {
    $releaseEnvFull = [System.IO.Path]::GetFullPath($ReleaseEnvFile)
    Assert-OutsideRepo $repoRoot $releaseEnvFull "release environment file"
    if ([System.IO.Path]::GetFileName($releaseEnvFull) -ne "release.env.ps1") {
        throw "Release environment file must be named release.env.ps1: $releaseEnvFull"
    }
    if (-not (Test-Path -LiteralPath $releaseEnvFull)) {
        throw "Release environment file does not exist: $releaseEnvFull"
    }
    Write-Host "Loading release environment from: $releaseEnvFull"
    . $releaseEnvFull
}

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$runDir = Join-Path $repoRoot "app\build\outputs\beta_release_runs\$timestamp"
New-Item -ItemType Directory -Force -Path $runDir | Out-Null

$releaseReportPath = Join-Path $repoRoot "app\build\outputs\release_candidate\release_candidate_report.txt"
$buildParams = @{}
$packageParams = @{
    TesterCohort = $TesterCohort
    Notes = $Notes
}
$preflightParams = @{}

if ($UnsignedValidation) {
    Write-Warning "UnsignedValidation is set. This run is internal pipeline validation only and must not be sent to external testers."
    $buildParams["AllowUnsigned"] = $true
    $packageParams["AllowUnsigned"] = $true
    $preflightParams["AllowUnsignedValidation"] = $true
}

Invoke-Step "Build release candidate" {
    & .\tools\release\build_release_candidate.ps1 @buildParams
}

Invoke-Step "Package beta distribution handoff" {
    & .\tools\release\package_beta_distribution.ps1 @packageParams
}

$latestDistribution = Latest-Directory (Join-Path $repoRoot "app\build\outputs\beta_distribution")
if (-not $latestDistribution) {
    throw "Could not find beta distribution output directory."
}
$distributionManifestPath = Join-Path $latestDistribution.FullName "distribution_manifest.txt"
if (-not (Test-Path -LiteralPath $distributionManifestPath)) {
    throw "Distribution manifest missing after packaging: $distributionManifestPath"
}

$storeReviewPackDir = Join-Path $repoRoot "app\build\outputs\store_review\$timestamp"
Invoke-Step "Generate store review pack" {
    & .\tools\release\generate_store_review_pack.ps1 `
        -OutputDir $storeReviewPackDir `
        -ReleaseReportPath $releaseReportPath `
        -DistributionManifestPath $distributionManifestPath `
        -SupportEmail $SupportEmail `
        -PrivacyUrl $PrivacyUrl `
        -WebsiteUrl $WebsiteUrl
}

Invoke-Step "Run release environment preflight" {
    & .\tools\release\check_release_environment.ps1 `
        @preflightParams `
        -ReleaseReportPath $releaseReportPath `
        -DistributionManifestPath $distributionManifestPath `
        -StoreReviewPackDir $storeReviewPackDir
}

$ledgerStatus = if ($UnsignedValidation) {
    "skipped_unsigned_validation"
} elseif (-not [string]::IsNullOrWhiteSpace($LedgerDir) -and -not [string]::IsNullOrWhiteSpace($TesterLabel)) {
    $ledgerParams = @{
        LedgerDir = $LedgerDir
        TesterLabel = $TesterLabel
        DistributionManifestPath = $distributionManifestPath
        Notes = $Notes
    }
    if (-not [string]::IsNullOrWhiteSpace($LicenseManifestPath)) {
        $ledgerParams["LicenseManifestPath"] = $LicenseManifestPath
    }
    Invoke-Step "Update beta release ledger" {
        & .\tools\release\update_beta_release_ledger.ps1 @ledgerParams
    }
    "updated"
} elseif (-not [string]::IsNullOrWhiteSpace($LedgerDir) -or -not [string]::IsNullOrWhiteSpace($TesterLabel)) {
    "skipped_missing_ledger_dir_or_tester_label"
} else {
    "not_requested"
}

$auditStatus = if ($UnsignedValidation) {
    "skipped_unsigned_validation"
} else {
    $auditParams = @{
        ReleaseReportPath = $releaseReportPath
        DistributionManifestPath = $distributionManifestPath
        StoreReviewPackDir = $storeReviewPackDir
    }
    if (-not [string]::IsNullOrWhiteSpace($LedgerDir)) {
        $auditParams["LedgerDir"] = $LedgerDir
    }
    if (-not [string]::IsNullOrWhiteSpace($TesterLabel)) {
        $auditParams["TesterLabel"] = $TesterLabel
    }
    Invoke-Step "Run beta release audit" {
        & .\tools\release\audit_beta_release.ps1 @auditParams
    }
    "completed"
}

$distribution = Read-KeyValueReport $distributionManifestPath
$release = Read-KeyValueReport $releaseReportPath
$runReportPath = Join-Path $runDir "beta_release_run_report.txt"
$runReport = @(
    "AiEarbudMemory beta release preparation report",
    "generated_at=$(Get-Date -Format o)",
    "unsigned_validation=$UnsignedValidation",
    "tester_cohort=$TesterCohort",
    "release_env_file_loaded=$(-not [string]::IsNullOrWhiteSpace($ReleaseEnvFile))",
    "release_env_file=$ReleaseEnvFile",
    "release_report=$releaseReportPath",
    "release_git_commit=$($release["git_commit"])",
    "release_tests_run=$($release["tests_run"])",
    "release_signing_configured=$($release["release_signing_configured"])",
    "license_public_key_configured=$($release["license_public_key_configured"])",
    "distribution_manifest=$distributionManifestPath",
    "distribution_classification=$($distribution["classification"])",
    "distribution_apk_sha256=$($distribution["apk_sha256"])",
    "distribution_apk_version_name=$($distribution["apk_version_name"])",
    "distribution_apk_version_code=$($distribution["apk_version_code"])",
    "store_review_pack=$storeReviewPackDir",
    "ledger_status=$ledgerStatus",
    "ledger_dir=$LedgerDir",
    "tester_label=$TesterLabel",
    "license_manifest=$LicenseManifestPath",
    "audit_status=$auditStatus",
    "notes=$Notes"
) -join [Environment]::NewLine
Set-Content -Path $runReportPath -Value $runReport -Encoding UTF8

Write-Host ""
Write-Host "Beta release preparation completed"
Write-Host "Run report: $runReportPath"
Write-Host "Release report: $releaseReportPath"
Write-Host "Distribution manifest: $distributionManifestPath"
Write-Host "Store review pack: $storeReviewPackDir"
Write-Host "Ledger status: $ledgerStatus"
Write-Host "Audit status: $auditStatus"
