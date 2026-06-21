$ErrorActionPreference = "Stop"

$toolDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$workDir = Join-Path ([System.IO.Path]::GetTempPath()) ("aiearbudmemory-license-tool-" + [System.Guid]::NewGuid().ToString("N"))

New-Item -ItemType Directory -Path $workDir | Out-Null

try {
    $classesDir = Join-Path $workDir "classes"
    New-Item -ItemType Directory -Path $classesDir | Out-Null

    javac -d $classesDir (Join-Path $toolDir "LicenseTool.java")
    if ($LASTEXITCODE -ne 0) {
        throw "javac failed"
    }

    $privateKey = Join-Path $workDir "private.pem"
    $publicKey = Join-Path $workDir "public_base64.txt"
    $tokenFile = Join-Path $workDir "license.token"

    java -cp $classesDir LicenseTool generate-keypair --private-out $privateKey --public-out $publicKey
    if ($LASTEXITCODE -ne 0) {
        throw "generate-keypair failed"
    }

    java -cp $classesDir LicenseTool issue `
        --private-key $privateKey `
        --subject "tool-test-user" `
        --license-id "tool-test-license-001" `
        --issued-at "1000" `
        --expires-at "4102444800000" `
        --out $tokenFile
    if ($LASTEXITCODE -ne 0) {
        throw "issue failed"
    }

    $token = (Get-Content -Path $tokenFile -Raw).Trim()
    if (-not $token.StartsWith("AEM-LICENSE-v1.")) {
        throw "Generated token has unexpected prefix"
    }

    java -cp $classesDir LicenseTool verify --public-key-base64 "@$publicKey" --token "@$tokenFile"
    if ($LASTEXITCODE -ne 0) {
        throw "verify failed"
    }

    Write-Host "LicenseTool self-test passed"
} finally {
    Remove-Item -LiteralPath $workDir -Recurse -Force -ErrorAction SilentlyContinue
}
