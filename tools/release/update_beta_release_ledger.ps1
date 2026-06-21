param(
    [Parameter(Mandatory = $true)]
    [string]$LedgerDir,
    [ValidateSet("Distribute", "Withdraw", "Note")]
    [string]$Action = "Distribute",
    [Parameter(Mandatory = $true)]
    [string]$TesterLabel,
    [string]$DistributionManifestPath,
    [string]$LicenseManifestPath,
    [string]$Reason = "",
    [string]$Notes = "",
    [switch]$AllowValidationOnly
)

$ErrorActionPreference = "Stop"

function Resolve-RepoRoot {
    $scriptDir = Split-Path -Parent $MyInvocation.ScriptName
    return (Resolve-Path (Join-Path $scriptDir "..\..")).Path
}

function Assert-OutsideRepo($RepoRoot, $TargetPath, $Kind) {
    $repoFull = [System.IO.Path]::GetFullPath($RepoRoot).TrimEnd('\')
    $targetFull = [System.IO.Path]::GetFullPath($TargetPath).TrimEnd('\')
    if ($targetFull.Equals($repoFull, [System.StringComparison]::OrdinalIgnoreCase) -or
        $targetFull.StartsWith("$repoFull\", [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing to write $Kind inside the repository: $targetFull"
    }
}

function Assert-SafeLabel($Name, $Value) {
    if ([string]::IsNullOrWhiteSpace($Value) -or $Value -notmatch '^[A-Za-z0-9._-]{3,80}$') {
        throw "$Name must be a non-sensitive label using only letters, numbers, dot, underscore, or hyphen. Do not use names, emails, phone numbers, or payment ids."
    }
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

function Latest-DistributionManifest($RepoRoot) {
    $root = Join-Path $RepoRoot "app\build\outputs\beta_distribution"
    if (-not (Test-Path -LiteralPath $root)) {
        return ""
    }
    $latest = Get-ChildItem -Path $root -Directory |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1
    if (-not $latest) {
        return ""
    }
    $manifest = Join-Path $latest.FullName "distribution_manifest.txt"
    if (Test-Path -LiteralPath $manifest) {
        return $manifest
    }
    return ""
}

function Value-OrBlank($Values, $Name) {
    if ($Values.ContainsKey($Name)) {
        return $Values[$Name]
    }
    return ""
}

function Csv-Escape($Value) {
    $text = [string]$Value
    return '"' + ($text -replace '"', '""') + '"'
}

$repoRoot = Resolve-RepoRoot
Set-Location $repoRoot

Assert-SafeLabel "TesterLabel" $TesterLabel

$ledgerFull = [System.IO.Path]::GetFullPath($LedgerDir)
Assert-OutsideRepo $repoRoot $ledgerFull "beta release ledger"
New-Item -ItemType Directory -Force -Path $ledgerFull | Out-Null

if ($LicenseManifestPath -and $LicenseManifestPath.EndsWith(".license", [System.StringComparison]::OrdinalIgnoreCase)) {
    throw "Pass the non-secret license manifest, not the raw .license token file."
}

if ([string]::IsNullOrWhiteSpace($DistributionManifestPath) -and $Action -eq "Distribute") {
    $DistributionManifestPath = Latest-DistributionManifest $repoRoot
}
if ($Action -eq "Distribute" -and ([string]::IsNullOrWhiteSpace($DistributionManifestPath) -or -not (Test-Path -LiteralPath $DistributionManifestPath))) {
    throw "Distribute action requires a distribution manifest."
}
if ($LicenseManifestPath -and -not (Test-Path -LiteralPath $LicenseManifestPath)) {
    throw "License manifest does not exist: $LicenseManifestPath"
}

$distribution = Read-KeyValueReport $DistributionManifestPath
$license = Read-KeyValueReport $LicenseManifestPath

$classification = Value-OrBlank $distribution "classification"
if ($Action -eq "Distribute" -and $classification -ne "SIGNED_BETA_CANDIDATE" -and -not $AllowValidationOnly) {
    throw "Refusing to ledger a non-tester-ready distribution ($classification). Pass -AllowValidationOnly only for internal validation packages."
}

$licenseSubject = Value-OrBlank $license "subject"
if ($licenseSubject -and $licenseSubject -ne $TesterLabel) {
    throw "License manifest subject ($licenseSubject) does not match tester label ($TesterLabel)."
}

$ledgerCsv = Join-Path $ledgerFull "beta_release_ledger.csv"
$ledgerMd = Join-Path $ledgerFull "beta_release_ledger.md"
$timestamp = Get-Date -Format o
$extraCsvColumns = @("apk_version_name", "apk_version_code")

if (-not (Test-Path -LiteralPath $ledgerCsv)) {
    $header = @(
        "timestamp",
        "action",
        "tester_label",
        "cohort",
        "classification",
        "apk_sha256",
        "release_git_commit",
        "handoff_git_commit",
        "tests_run",
        "license_id",
        "license_subject",
        "license_token_sha256",
        "reason",
        "notes",
        "apk_version_name",
        "apk_version_code"
    ) -join ","
    Set-Content -Path $ledgerCsv -Value $header -Encoding UTF8
} else {
    $existingLines = Get-Content -Path $ledgerCsv -Encoding UTF8
    if ($existingLines.Count -gt 0) {
        $headerColumns = $existingLines[0].Split(",")
        $missingColumns = $extraCsvColumns | Where-Object { $_ -notin $headerColumns }
        if ($missingColumns.Count -gt 0) {
            $migrated = New-Object System.Collections.Generic.List[string]
            $newHeader = @($existingLines[0]) + $missingColumns
            $migrated.Add(($newHeader -join ","))
            foreach ($line in ($existingLines | Select-Object -Skip 1)) {
                if ([string]::IsNullOrWhiteSpace($line)) {
                    $migrated.Add($line)
                } else {
                    $emptyValues = ($missingColumns | ForEach-Object { Csv-Escape "" }) -join ","
                    $migrated.Add((@($line, $emptyValues) -join ","))
                }
            }
            Set-Content -Path $ledgerCsv -Value $migrated.ToArray() -Encoding UTF8
        }
    }
}

$rowValues = @(
    $timestamp,
    $Action,
    $TesterLabel,
    (Value-OrBlank $distribution "tester_cohort"),
    $classification,
    (Value-OrBlank $distribution "apk_sha256"),
    (Value-OrBlank $distribution "release_git_commit"),
    (Value-OrBlank $distribution "git_commit"),
    (Value-OrBlank $distribution "tests_run"),
    (Value-OrBlank $license "license_id"),
    $licenseSubject,
    (Value-OrBlank $license "token_sha256"),
    $Reason,
    $Notes,
    (Value-OrBlank $distribution "apk_version_name"),
    (Value-OrBlank $distribution "apk_version_code")
)
$row = ($rowValues | ForEach-Object { Csv-Escape $_ }) -join ","
Add-Content -Path $ledgerCsv -Value $row -Encoding UTF8

if (-not (Test-Path -LiteralPath $ledgerMd)) {
    Set-Content -Path $ledgerMd -Value "# AiEarbudMemory Beta Release Ledger`r`n" -Encoding UTF8
}

$entry = @(
    "",
    "## $timestamp - $Action - $TesterLabel",
    "",
    "- Cohort: $(Value-OrBlank $distribution "tester_cohort")",
    "- Classification: $classification",
    "- APK SHA256: $(Value-OrBlank $distribution "apk_sha256")",
    "- APK version: $(Value-OrBlank $distribution "apk_version_name") ($(Value-OrBlank $distribution "apk_version_code"))",
    "- Release commit: $(Value-OrBlank $distribution "release_git_commit")",
    "- Handoff commit: $(Value-OrBlank $distribution "git_commit")",
    "- Tests run: $(Value-OrBlank $distribution "tests_run")",
    "- License id: $(Value-OrBlank $license "license_id")",
    "- License subject: $licenseSubject",
    "- License token SHA256: $(Value-OrBlank $license "token_sha256")",
    "- Reason: $Reason",
    "- Notes: $Notes"
) -join [Environment]::NewLine
Add-Content -Path $ledgerMd -Value $entry -Encoding UTF8

Write-Host "Beta release ledger updated"
Write-Host "CSV: $ledgerCsv"
Write-Host "Markdown: $ledgerMd"
