param(
    [Parameter(Mandatory = $true)]
    [string]$BackupEvidencePath,
    [string]$OutputDir = "",
    [string]$OutputJson = "",
    [string]$ReportPath = ""
)

$ErrorActionPreference = "Stop"

function Resolve-RepoRoot {
    $scriptDir = Split-Path -Parent $MyInvocation.ScriptName
    return (Resolve-Path (Join-Path $scriptDir "..\..")).Path
}

$repoRoot = Resolve-RepoRoot
$python = Get-Command python -ErrorAction SilentlyContinue
if (-not $python) {
    throw "python was not found on PATH. Install Python 3 or run the helper with an available Python interpreter."
}

$helper = Join-Path $repoRoot "tools\android\raw_db_backup_to_json.py"
if (-not (Test-Path -LiteralPath $helper)) {
    throw "Raw backup conversion helper not found: $helper"
}

$args = @(
    $helper,
    "--backup-evidence-path",
    $BackupEvidencePath
)

if (-not [string]::IsNullOrWhiteSpace($OutputDir)) {
    $args += @("--output-dir", $OutputDir)
}
if (-not [string]::IsNullOrWhiteSpace($OutputJson)) {
    $args += @("--output-json", $OutputJson)
}
if (-not [string]::IsNullOrWhiteSpace($ReportPath)) {
    $args += @("--report-path", $ReportPath)
}

& $python.Source @args
if ($LASTEXITCODE -ne 0) {
    throw "Raw backup conversion failed with exit code $LASTEXITCODE"
}
