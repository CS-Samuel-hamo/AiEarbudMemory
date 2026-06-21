# AiEarbudMemory Offline License Tool

This tool creates offline signed Pro license tokens for early paid or beta users.

Token format:

```text
AEM-LICENSE-v1.<payloadBase64Url>.<signatureBase64Url>
```

The app verifies the token with the public key configured at build time through
`AEM_LICENSE_PUBLIC_KEY_BASE64`. Keep the private key outside the repository and
outside the app.

## Self-Test

```powershell
$env:JAVA_HOME='D:\androidstudio\jbr'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
.\tools\license\test_license_tool.ps1
```

## Generate A Keypair

```powershell
$out='D:\secure\aiearbudmemory-license'
New-Item -ItemType Directory -Force $out
javac -d "$out\classes" .\tools\license\LicenseTool.java
java -cp "$out\classes" LicenseTool generate-keypair `
  --private-out "$out\private.pem" `
  --public-out "$out\public_base64.txt"
```

Build release candidates with:

```powershell
$env:AEM_LICENSE_PUBLIC_KEY_BASE64=(Get-Content "$out\public_base64.txt" -Raw).Trim()
```

## Issue A Pro License

For normal Beta/Pro handoff, prefer the release wrapper because it refuses repo
outputs, enforces non-sensitive tester labels, verifies the token, and writes a
handoff:

```powershell
.\tools\release\issue_beta_license.ps1 `
  -SecretsDir "D:\secure\aiearbudmemory-release" `
  -Subject "beta-001" `
  -ValidDays 365
```

Low-level manual command:

```powershell
java -cp "$out\classes" LicenseTool issue `
  --private-key "$out\private.pem" `
  --subject "customer-001" `
  --license-id "aem-pro-0001" `
  --issued-at "1767225600000" `
  --expires-at "1893456000000" `
  --out "$out\aem-pro-0001.license"
```

The `subject` should be a non-sensitive label. Avoid direct personal contact or
payment data in license tokens.

## Verify A License

```powershell
java -cp "$out\classes" LicenseTool verify `
  --public-key-base64 "@$out\public_base64.txt" `
  --token "@$out\aem-pro-0001.license"
```

## Safety Rules

- Do not commit `private.pem`, generated license tokens, or customer/license
  ledgers.
- Rotate keys deliberately; old app builds only know the public key they were
  built with.
- Signed licenses can satisfy the app's production authorization readiness gate,
  but payment processing, refunds, support, and store/legal review are separate.
