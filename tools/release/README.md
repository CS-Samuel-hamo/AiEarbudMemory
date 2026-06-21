# AiEarbudMemory Release Candidate Build

`build_release_candidate.ps1` wraps the release build steps so a candidate is not
accidentally treated as commercial-ready without signing and a license public key.

## Signed Release Candidate

First create release secrets outside the repository:

```powershell
.\tools\release\bootstrap_release_secrets.ps1 -OutputDir "D:\secure\aiearbudmemory-release"
```

The bootstrap script generates:

- `aiearbudmemory-release.p12` for Android release signing
- `license-private.pem` for issuing offline Pro licenses
- `license-public-base64.txt` for app-side signed-license verification
- `release.env.ps1` with local environment variables for the release build
- `release-secrets-manifest.txt` with non-secret fingerprints and file paths

Keep the entire output directory outside the repository and backup it securely.
The Beta preparation script can load that repository-external environment with
`-ReleaseSecretsDir` or `-ReleaseEnvFile`; it refuses release environment files
inside the repository.

## Issue A Beta Pro License

Use non-sensitive tester labels such as `beta-001`; do not use names, emails,
phone numbers, payment ids, or API keys in license subjects.

```powershell
.\tools\release\issue_beta_license.ps1 `
  -SecretsDir "D:\secure\aiearbudmemory-release" `
  -Subject "beta-001" `
  -ValidDays 365
```

The license issuer writes, outside the repository:

- `<license-id>.license` containing the signed Pro token
- `<license-id>.manifest.txt` with non-secret issuance metadata and token SHA256
- `<license-id>.handoff.md` with tester activation instructions

The script verifies the token with the matching public key before writing the
handoff as complete. Existing license files are not overwritten unless `-Force`
is passed.

## Record Beta Distribution In A Ledger

Keep the ledger outside the repository. Use non-sensitive tester labels only.

```powershell
.\tools\release\update_beta_release_ledger.ps1 `
  -LedgerDir "D:\secure\aiearbudmemory-release\ledger" `
  -TesterLabel "beta-001" `
  -DistributionManifestPath "D:\path\to\distribution_manifest.txt" `
  -LicenseManifestPath "D:\secure\aiearbudmemory-release\issued-licenses\aem-pro-beta-001.manifest.txt" `
  -Notes "first external tester"
```

The ledger appends:

- `beta_release_ledger.csv`
- `beta_release_ledger.md`

It records APK SHA256, cohort, classification, release/handoff commits, test
state, license id, license subject label, and license token SHA256. It never
stores raw license tokens, private keys, API keys, emails, phone numbers, or
payment identifiers.

Withdraw a distribution by appending a withdrawal event:

```powershell
.\tools\release\update_beta_release_ledger.ps1 `
  -LedgerDir "D:\secure\aiearbudmemory-release\ledger" `
  -Action Withdraw `
  -TesterLabel "beta-001" `
  -Reason "build withdrawn after S1 voice-session regression"
```

## Audit A Beta Release

For the normal signed Beta path, prefer the orchestration entrypoint. It builds
the release candidate, packages the tester handoff, generates the store-review
pack, runs preflight, runs the signed Beta audit, and writes a run report:

```powershell
.\tools\release\prepare_beta_release.ps1 `
  -ReleaseSecretsDir "D:\secure\aiearbudmemory-release" `
  -TesterCohort "first-10-testers" `
  -LedgerDir "D:\secure\aiearbudmemory-release\ledger" `
  -TesterLabel "beta-001" `
  -LicenseManifestPath "D:\secure\aiearbudmemory-release\issued-licenses\aem-pro-beta-001.manifest.txt" `
  -SupportEmail "beta-support@example.com" `
  -PrivacyUrl "https://example.com/privacy" `
  -WebsiteUrl "https://example.com/aiearbudmemory"
```

When `-LedgerDir` and `-TesterLabel` are supplied for a signed candidate,
`prepare_beta_release.ps1` updates the external beta ledger before the final
audit. `-LicenseManifestPath` is optional but should be supplied when a tester
license has been issued.

For internal unsigned pipeline validation only:

```powershell
.\tools\release\prepare_beta_release.ps1 `
  -UnsignedValidation `
  -TesterCohort "internal-pipeline"
```

Before building or packaging, run a local environment preflight. It reports
missing signing variables, missing license public key, stale release reports,
distribution classification, and required store-review files without printing
secret values:

```powershell
.\tools\release\check_release_environment.ps1
```

For unsigned internal pipeline validation only:

```powershell
.\tools\release\check_release_environment.ps1 -AllowUnsignedValidation
```

Run the audit before sending an external tester package:

```powershell
.\tools\release\audit_beta_release.ps1 `
  -LedgerDir "D:\secure\aiearbudmemory-release\ledger" `
  -TesterLabel "beta-001"
```

The audit fails on mechanical release issues such as missing reports, non-candidate
classification, unsigned/untested builds, dirty or mismatched git commits,
APK hash/size mismatch, missing store review files, or missing ledger records.
It may still emit warnings for human-review items such as store-review warnings.

```powershell
$env:AEM_RELEASE_STORE_FILE='D:\secure\aiearbudmemory-release.p12'
$env:AEM_RELEASE_STORE_PASSWORD='store-password'
$env:AEM_RELEASE_KEY_ALIAS='aiearbudmemory'
$env:AEM_RELEASE_KEY_PASSWORD='key-password'
$env:AEM_LICENSE_PUBLIC_KEY_BASE64=(Get-Content 'D:\secure\license-public-base64.txt' -Raw).Trim()

.\tools\release\build_release_candidate.ps1
```

The script runs:

- `testDebugUnitTest`
- `tools/license/test_license_tool.ps1`
- `tools/android/test_raw_db_backup_to_json.ps1`
- `assembleRelease`
- release APK discovery
- `BuildConfig` checks for `RELEASE_SIGNING_CONFIGURED=true`
- `BuildConfig` checks for a non-empty license public key
- clean git worktree and build commit reporting
- APK application id, versionName, and versionCode from Gradle `output-metadata.json`
- a report at `app/build/outputs/release_candidate/release_candidate_report.txt`

By default, signed release candidates refuse a dirty git worktree. For internal
smoke validation only:

```powershell
.\tools\release\build_release_candidate.ps1 -AllowDirty -SkipTests
```

## Unsigned Pipeline Validation

Use this only to verify the release build path on a machine without signing
material:

```powershell
.\tools\release\build_release_candidate.ps1 -AllowUnsigned
```

Unsigned output is never a commercial release candidate. It exists to validate
the Gradle release path and produce a local report.

## Fast Local Check

```powershell
.\tools\release\build_release_candidate.ps1 -AllowUnsigned -SkipTests
```

If you are validating script changes from a dirty worktree, make that explicit:

```powershell
.\tools\release\build_release_candidate.ps1 -AllowUnsigned -AllowDirty -SkipTests
```

## Beta Distribution Handoff

After a release candidate build, create a tester handoff package:

```powershell
.\tools\release\package_beta_distribution.ps1 -TesterCohort "first-10-testers"
```

The default handoff path requires a signed build, configured license public key,
`tests_run=True`, a clean release build source, a clean current worktree, and a
current git commit that matches the release-candidate report. If you built with
`-SkipTests`, `-AllowDirty`, or changed commits after building, the handoff
script refuses to package it for testers.

The handoff script writes:

- `distribution_manifest.txt` with APK path, SHA256, size, versionName,
  versionCode, git commit, signing state, license public-key state, test state,
  source cleanliness, and release report path
- `tester_handout.md` with the real-phone validation flow testers should run

Unsigned builds are rejected by default. For internal pipeline validation only:

```powershell
.\tools\release\package_beta_distribution.ps1 -AllowUnsigned -TesterCohort "internal-pipeline"
```

For signed internal build-chain validation after `-SkipTests`, make the risk
explicit:

```powershell
.\tools\release\package_beta_distribution.ps1 -AllowUntested -TesterCohort "internal-signed-smoke"
```

For signed internal validation from dirty source or a commit mismatch, make that
risk explicit:

```powershell
.\tools\release\package_beta_distribution.ps1 -AllowDirtySource -TesterCohort "internal-source-smoke"
```

Use `-CopyApk` only when you intentionally want the APK copied into the
generated handoff folder. The default keeps the large APK in the Gradle output
directory and records its path plus SHA256.

Install a signed Beta APK on a connected phone with:

```powershell
.\tools\android\install_signed_beta_apk.ps1 `
  -DistributionManifestPath "D:\path\to\distribution_manifest.txt" `
  -CheckOnly
```

The installer verifies the signed release report, tests flag, license public
key flag, distribution classification, and APK SHA256 before calling ADB. If a
debug build with a different signing key is already installed, it does not
uninstall automatically. Run `-CheckOnly` first; it writes a non-destructive
phone preflight report under
`app\build\outputs\beta_phone_preflight\<timestamp>\install_preflight_report.txt`
unless `-PreflightReportPath` is supplied. Export or back up phone data, then
try `-AllowKeepDataUninstall` to ask Android to keep package data while
replacing the APK signing lineage. Uninstall-based migration requires either
`-BackupEvidencePath "D:\path\to\backup-or-export-file"` or the explicit
`-SkipBackupEvidenceCheck` override. Prefer the full local JSON backup export;
the installer records its size and SHA256 and validates the expected
AiEarbudMemory backup arrays when the evidence file is JSON. Use
`-AllowDataLossUninstall` only if deleting the old app data is acceptable.

Newer builds expose JSON backup through `资料库 -> 分享 JSON` and
`资料库 -> 保存 JSON`. After exporting JSON from the old app, try collecting the
latest backup evidence from the old debuggable install with:

```powershell
.\tools\android\collect_backup_evidence.ps1
```

The helper is read-only: it uses ADB `run-as` to copy the latest
`files/exports/aiearbudmemory-export-*.json` file and writes a local collection
report under `app\build\outputs\backup_evidence\<timestamp>`. If no JSON export
exists but `run-as` can read the old debug install, it falls back to a raw Room
database `.tar` backup. Treat that `.tar` as migration safety evidence, not as a
user-facing JSON import. Convert the raw `.tar` into a JSON fallback before
migration when possible:

```powershell
.\tools\android\convert_raw_db_backup_to_json.ps1 `
  -BackupEvidencePath "D:\path\to\aiearbudmemory-raw-db-backup.tar"
```

After a real install, `install_signed_beta_apk.ps1` automatically verifies that
the phone is running the signed Beta from the distribution manifest. You can
still re-run the verifier later, or use it when the APK was installed by another
route:

```powershell
.\tools\android\verify_signed_beta_install.ps1 `
  -DistributionManifestPath "D:\path\to\distribution_manifest.txt"
```

The verifier writes a report under `app\build\outputs\beta_phone_verify` and
does not install, uninstall, or clear app data.

## Store Review Pack

Generate a human-review package for store listing, data safety, permissions,
commercial terms, support process, and release evidence:

```powershell
.\tools\release\generate_store_review_pack.ps1 `
  -SupportEmail "beta-support@example.com" `
  -PrivacyUrl "https://example.com/privacy" `
  -WebsiteUrl "https://example.com/aiearbudmemory"
```

The generated pack includes:

- `permission_disclosure.md`
- `commercial_terms_draft.md`
- `data_safety_draft.md`
- `store_listing_draft.md`
- `support_incident_playbook.md`
- `release_evidence_summary.md`
- `review_warnings.md`
- `review_pack_manifest.txt`

This pack is a draft for human review. It is not legal approval, a final
privacy policy, final store metadata, final support ownership, final payment
terms, or final refund policy.

## Safety Rules

- Do not commit keystores, passwords, license private keys, generated licenses,
  or customer ledgers.
- The license public key can be built into the app, but should be rotated and
  versioned deliberately.
- Signed APK readiness does not replace store/legal review, crash-free
  monitoring, payment/refund handling, or support processes.
