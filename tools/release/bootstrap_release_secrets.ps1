param(
    [Parameter(Mandatory = $true)]
    [string]$OutputDir,
    [string]$KeyAlias = "aiearbudmemory",
    [string]$DistinguishedName = "CN=AiEarbudMemory,O=AiEarbudMemory,C=CN",
    [ValidateSet("PKCS12", "JKS")]
    [string]$StoreType = "PKCS12",
    [int]$ValidityDays = 10000,
    [string]$StorePassword,
    [string]$KeyPassword,
    [switch]$Force
)

$ErrorActionPreference = "Stop"

function Resolve-RepoRoot {
    $scriptDir = Split-Path -Parent $MyInvocation.ScriptName
    return (Resolve-Path (Join-Path $scriptDir "..\..")).Path
}

function Resolve-Tool($Name) {
    if ($env:JAVA_HOME) {
        $candidate = Join-Path $env:JAVA_HOME "bin\$Name.exe"
        if (Test-Path -LiteralPath $candidate) {
            return $candidate
        }
    }
    $command = Get-Command $Name -ErrorAction SilentlyContinue
    if ($command) {
        return $command.Source
    }
    throw "Required Java tool not found: $Name. Set JAVA_HOME to a JDK path."
}

function New-Secret {
    param([int]$Bytes = 24)
    $buffer = New-Object byte[] $Bytes
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $rng.GetBytes($buffer)
    } finally {
        $rng.Dispose()
    }
    return [Convert]::ToBase64String($buffer).TrimEnd("=")
}

function ConvertTo-Sha256Hex($Text) {
    $sha256 = [System.Security.Cryptography.SHA256]::Create()
    try {
        $hash = $sha256.ComputeHash([System.Text.Encoding]::UTF8.GetBytes($Text))
        return ([System.BitConverter]::ToString($hash)).Replace("-", "")
    } finally {
        $sha256.Dispose()
    }
}

function Quote-PowerShellSingle($Value) {
    return "'" + ($Value -replace "'", "''") + "'"
}

function Invoke-Native($Description, [scriptblock]$Block) {
    Write-Host ""
    Write-Host "== $Description =="
    $global:LASTEXITCODE = 0
    & $Block
    if ($global:LASTEXITCODE -ne 0) {
        throw "$Description failed with exit code $global:LASTEXITCODE"
    }
}

function Assert-OutsideRepo($RepoRoot, $TargetDir) {
    $repoFull = [System.IO.Path]::GetFullPath($RepoRoot).TrimEnd('\')
    $targetFull = [System.IO.Path]::GetFullPath($TargetDir).TrimEnd('\')
    if ($targetFull.Equals($repoFull, [System.StringComparison]::OrdinalIgnoreCase) -or
        $targetFull.StartsWith("$repoFull\", [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing to write release secrets inside the repository: $targetFull"
    }
}

function Require-EmptyOrForce($Path, $ForceEnabled) {
    if ((Test-Path -LiteralPath $Path) -and -not $ForceEnabled) {
        $children = @(Get-ChildItem -LiteralPath $Path -Force)
        if ($children.Count -gt 0) {
            throw "Output directory is not empty: $Path. Pass -Force to overwrite generated files."
        }
    }
}

$repoRoot = Resolve-RepoRoot
$outputFull = [System.IO.Path]::GetFullPath($OutputDir)
Assert-OutsideRepo $repoRoot $outputFull
Require-EmptyOrForce $outputFull $Force

New-Item -ItemType Directory -Force -Path $outputFull | Out-Null

$java = Resolve-Tool "java"
$javac = Resolve-Tool "javac"
$keytool = Resolve-Tool "keytool"

if ([string]::IsNullOrWhiteSpace($StorePassword)) {
    $StorePassword = New-Secret
}
if ([string]::IsNullOrWhiteSpace($KeyPassword)) {
    $KeyPassword = $StorePassword
}

$keystoreExtension = if ($StoreType -eq "PKCS12") { "p12" } else { "jks" }
$keystorePath = Join-Path $outputFull "aiearbudmemory-release.$keystoreExtension"
$licensePrivatePath = Join-Path $outputFull "license-private.pem"
$licensePublicPath = Join-Path $outputFull "license-public-base64.txt"
$classesDir = Join-Path $outputFull "license-tool-classes"
$envPath = Join-Path $outputFull "release.env.ps1"
$manifestPath = Join-Path $outputFull "release-secrets-manifest.txt"

if ($Force) {
    foreach ($path in @($keystorePath, $licensePrivatePath, $licensePublicPath, $envPath, $manifestPath)) {
        if (Test-Path -LiteralPath $path) {
            Remove-Item -LiteralPath $path -Force
        }
    }
    if (Test-Path -LiteralPath $classesDir) {
        $classesFull = [System.IO.Path]::GetFullPath($classesDir)
        $outputPrefix = $outputFull.TrimEnd('\') + "\"
        if (-not $classesFull.StartsWith($outputPrefix, [System.StringComparison]::OrdinalIgnoreCase)) {
            throw "Refusing to delete classes directory outside output directory: $classesFull"
        }
        Remove-Item -LiteralPath $classesDir -Recurse -Force
    }
}

Invoke-Native "Generate Android release keystore" {
    & $keytool -genkeypair `
        -v `
        -keystore $keystorePath `
        -storetype $StoreType `
        -storepass $StorePassword `
        -keypass $KeyPassword `
        -alias $KeyAlias `
        -keyalg RSA `
        -keysize 4096 `
        -validity $ValidityDays `
        -dname $DistinguishedName
}

New-Item -ItemType Directory -Force -Path $classesDir | Out-Null
Invoke-Native "Compile offline license tool" {
    & $javac -d $classesDir (Join-Path $repoRoot "tools\license\LicenseTool.java")
}
Invoke-Native "Generate offline license keypair" {
    & $java -cp $classesDir LicenseTool generate-keypair `
        --private-out $licensePrivatePath `
        --public-out $licensePublicPath
}

$licensePublicKeyBase64 = (Get-Content -Path $licensePublicPath -Raw -Encoding UTF8).Trim()

$envLines = @(
    "# AiEarbudMemory local release environment.",
    "# Keep this file outside the repository. It contains release signing secrets.",
    "`$env:AEM_RELEASE_STORE_FILE=$(Quote-PowerShellSingle $keystorePath)",
    "`$env:AEM_RELEASE_STORE_PASSWORD=$(Quote-PowerShellSingle $StorePassword)",
    "`$env:AEM_RELEASE_KEY_ALIAS=$(Quote-PowerShellSingle $KeyAlias)",
    "`$env:AEM_RELEASE_KEY_PASSWORD=$(Quote-PowerShellSingle $KeyPassword)",
    "`$env:AEM_LICENSE_PUBLIC_KEY_BASE64=$(Quote-PowerShellSingle $licensePublicKeyBase64)"
)
Set-Content -Path $envPath -Value ($envLines -join [Environment]::NewLine) -Encoding UTF8

$keystoreHash = (Get-FileHash -Path $keystorePath -Algorithm SHA256).Hash
$publicKeyHash = ConvertTo-Sha256Hex $licensePublicKeyBase64

$manifest = @(
    "AiEarbudMemory release secrets manifest",
    "generated_at=$(Get-Date -Format o)",
    "output_dir=$outputFull",
    "keystore=$keystorePath",
    "keystore_sha256=$keystoreHash",
    "keystore_type=$StoreType",
    "key_alias=$KeyAlias",
    "distinguished_name=$DistinguishedName",
    "validity_days=$ValidityDays",
    "license_private_key=$licensePrivatePath",
    "license_public_key=$licensePublicPath",
    "license_public_key_sha256=$publicKeyHash",
    "env_file=$envPath"
) -join [Environment]::NewLine
Set-Content -Path $manifestPath -Value $manifest -Encoding UTF8

Write-Host ""
Write-Host "Release secret bootstrap completed"
Write-Host "Output directory: $outputFull"
Write-Host "Environment file: $envPath"
Write-Host "Manifest: $manifestPath"
Write-Host ""
Write-Host "Next:"
Write-Host "  . '$envPath'"
Write-Host "  .\tools\release\build_release_candidate.ps1"
