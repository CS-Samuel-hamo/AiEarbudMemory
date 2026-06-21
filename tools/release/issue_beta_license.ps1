param(
    [string]$SecretsDir,
    [string]$PrivateKeyPath,
    [string]$PublicKeyFile,
    [string]$PublicKeyBase64 = $env:AEM_LICENSE_PUBLIC_KEY_BASE64,
    [string]$OutputDir,
    [Parameter(Mandatory = $true)]
    [string]$Subject,
    [string]$LicenseId,
    [int]$ValidDays = 365,
    [string]$ExpiresAt,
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

function Invoke-Native($Description, [scriptblock]$Block) {
    Write-Host ""
    Write-Host "== $Description =="
    $global:LASTEXITCODE = 0
    & $Block
    if ($global:LASTEXITCODE -ne 0) {
        throw "$Description failed with exit code $global:LASTEXITCODE"
    }
}

function Assert-OutsideRepo($RepoRoot, $TargetPath, $Kind) {
    $repoFull = [System.IO.Path]::GetFullPath($RepoRoot).TrimEnd('\')
    $targetFull = [System.IO.Path]::GetFullPath($TargetPath).TrimEnd('\')
    if ($targetFull.Equals($repoFull, [System.StringComparison]::OrdinalIgnoreCase) -or
        $targetFull.StartsWith("$repoFull\", [System.StringComparison]::OrdinalIgnoreCase)) {
        throw "Refusing to use $Kind inside the repository: $targetFull"
    }
}

function Assert-SafeLabel($Name, $Value) {
    if ([string]::IsNullOrWhiteSpace($Value) -or $Value -notmatch '^[A-Za-z0-9._-]{3,80}$') {
        throw "$Name must be a non-sensitive label using only letters, numbers, dot, underscore, or hyphen. Do not use names, emails, phone numbers, or payment ids."
    }
}

function Unix-Millis([datetime]$DateTime) {
    $epoch = [datetime]::SpecifyKind([datetime]"1970-01-01T00:00:00Z", [System.DateTimeKind]::Utc)
    return [int64](($DateTime.ToUniversalTime() - $epoch).TotalMilliseconds)
}

$repoRoot = Resolve-RepoRoot
Set-Location $repoRoot

if ($SecretsDir) {
    $secretsFull = [System.IO.Path]::GetFullPath($SecretsDir)
    if ([string]::IsNullOrWhiteSpace($PrivateKeyPath)) {
        $PrivateKeyPath = Join-Path $secretsFull "license-private.pem"
    }
    if ([string]::IsNullOrWhiteSpace($PublicKeyFile)) {
        $PublicKeyFile = Join-Path $secretsFull "license-public-base64.txt"
    }
    if ([string]::IsNullOrWhiteSpace($OutputDir)) {
        $OutputDir = Join-Path $secretsFull "issued-licenses"
    }
}

if ([string]::IsNullOrWhiteSpace($PrivateKeyPath)) {
    throw "Missing private key. Pass -SecretsDir or -PrivateKeyPath."
}
if ([string]::IsNullOrWhiteSpace($OutputDir)) {
    throw "Missing output directory. Pass -SecretsDir or -OutputDir."
}

Assert-SafeLabel "Subject" $Subject
if ([string]::IsNullOrWhiteSpace($LicenseId)) {
    $LicenseId = "aem-pro-$Subject"
}
Assert-SafeLabel "LicenseId" $LicenseId
if ($ValidDays -le 0) {
    throw "ValidDays must be greater than zero."
}

$privateFull = [System.IO.Path]::GetFullPath($PrivateKeyPath)
$outputFull = [System.IO.Path]::GetFullPath($OutputDir)
Assert-OutsideRepo $repoRoot $privateFull "license private key"
Assert-OutsideRepo $repoRoot $outputFull "license output directory"

if (-not (Test-Path -LiteralPath $privateFull)) {
    throw "License private key does not exist: $privateFull"
}

if ($PublicKeyFile) {
    $PublicKeyFile = [System.IO.Path]::GetFullPath($PublicKeyFile)
    Assert-OutsideRepo $repoRoot $PublicKeyFile "license public key file"
    if (-not (Test-Path -LiteralPath $PublicKeyFile)) {
        throw "License public key file does not exist: $PublicKeyFile"
    }
} elseif ([string]::IsNullOrWhiteSpace($PublicKeyBase64)) {
    throw "Missing public key. Pass -SecretsDir, -PublicKeyFile, or -PublicKeyBase64."
}

New-Item -ItemType Directory -Force -Path $outputFull | Out-Null

$tokenPath = Join-Path $outputFull "$LicenseId.license"
$manifestPath = Join-Path $outputFull "$LicenseId.manifest.txt"
$handoutPath = Join-Path $outputFull "$LicenseId.handoff.md"

if (-not $Force) {
    foreach ($path in @($tokenPath, $manifestPath, $handoutPath)) {
        if (Test-Path -LiteralPath $path) {
            throw "Refusing to overwrite existing license output: $path. Pass -Force to replace it."
        }
    }
}

$issuedAtMs = Unix-Millis ([datetime]::UtcNow)
if ($ExpiresAt) {
    $expiresAtMs = Unix-Millis ([datetime]::Parse($ExpiresAt))
} else {
    $expiresAtMs = Unix-Millis ([datetime]::UtcNow.AddDays($ValidDays))
}
if ($expiresAtMs -le $issuedAtMs) {
    throw "License expiry must be in the future."
}

$javac = Resolve-Tool "javac"
$java = Resolve-Tool "java"
$classesDir = Join-Path ([System.IO.Path]::GetTempPath()) ("aiearbudmemory-license-issuer-" + [System.Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Force -Path $classesDir | Out-Null

try {
    Invoke-Native "Compile offline license tool" {
        & $javac -d $classesDir (Join-Path $repoRoot "tools\license\LicenseTool.java")
    }

    Invoke-Native "Issue signed Pro license" {
        & $java -cp $classesDir LicenseTool issue `
            --private-key $privateFull `
            --subject $Subject `
            --license-id $LicenseId `
            --issued-at "$issuedAtMs" `
            --not-before "$issuedAtMs" `
            --expires-at "$expiresAtMs" `
            --out $tokenPath
    }

    $verifyPublicArg = if ($PublicKeyFile) { "@$PublicKeyFile" } else { $PublicKeyBase64 }
    Invoke-Native "Verify signed Pro license" {
        & $java -cp $classesDir LicenseTool verify `
            --public-key-base64 $verifyPublicArg `
            --token "@$tokenPath"
    }
} finally {
    $classesFull = [System.IO.Path]::GetFullPath($classesDir)
    $tempFull = [System.IO.Path]::GetFullPath([System.IO.Path]::GetTempPath()).TrimEnd('\') + "\"
    if ($classesFull.StartsWith($tempFull, [System.StringComparison]::OrdinalIgnoreCase)) {
        Remove-Item -LiteralPath $classesFull -Recurse -Force -ErrorAction SilentlyContinue
    }
}

$tokenHash = (Get-FileHash -Path $tokenPath -Algorithm SHA256).Hash
$publicKeyFingerprint = ""
if ($PublicKeyFile) {
    $publicKeyFingerprint = (Get-FileHash -Path $PublicKeyFile -Algorithm SHA256).Hash
}

$manifest = @(
    "AiEarbudMemory beta Pro license manifest",
    "generated_at=$(Get-Date -Format o)",
    "license_id=$LicenseId",
    "subject=$Subject",
    "issued_at_ms=$issuedAtMs",
    "expires_at_ms=$expiresAtMs",
    "valid_days=$ValidDays",
    "token_file=$tokenPath",
    "token_sha256=$tokenHash",
    "public_key_file=$PublicKeyFile",
    "public_key_sha256=$publicKeyFingerprint"
) -join [Environment]::NewLine
Set-Content -Path $manifestPath -Value $manifest -Encoding UTF8

$handout = @(
    "# AiEarbudMemory Pro License Handoff",
    "",
    "License id: $LicenseId",
    "Tester label: $Subject",
    "Expires at ms: $expiresAtMs",
    "",
    "Token file:",
    "",
    $tokenPath,
    "",
    "How to activate:",
    "",
    "1. Install the signed AiEarbudMemory beta build.",
    "2. Open Settings.",
    "3. Paste the full token from the .license file into the Pro activation field.",
    "4. Confirm the app shows Pro signed authorization.",
    "",
    "Rules:",
    "",
    "- Do not post this token publicly.",
    "- Do not include real names, emails, phone numbers, payment data, or API keys in feedback.",
    "- This token proves local Pro authorization only; payment, refunds, support, and store review are separate."
) -join [Environment]::NewLine
Set-Content -Path $handoutPath -Value $handout -Encoding UTF8

Write-Host ""
Write-Host "Beta Pro license issued"
Write-Host "License: $tokenPath"
Write-Host "Manifest: $manifestPath"
Write-Host "Handout: $handoutPath"
