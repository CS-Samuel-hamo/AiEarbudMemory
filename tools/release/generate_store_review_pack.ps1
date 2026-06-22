param(
    [string]$OutputDir,
    [string]$ReleaseReportPath,
    [string]$DistributionManifestPath,
    [string]$SupportEmail = "support@example.com",
    [string]$PrivacyUrl = "TBD",
    [string]$WebsiteUrl = "TBD"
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

function Manifest-Permissions($ManifestPath) {
    if (-not (Test-Path -LiteralPath $ManifestPath)) {
        return @()
    }
    $text = Get-Content -Path $ManifestPath -Raw -Encoding UTF8
    $matches = [regex]::Matches($text, '<uses-permission\s+android:name="([^"]+)"')
    $permissions = @()
    foreach ($match in $matches) {
        $permissions += $match.Groups[1].Value
    }
    return $permissions | Sort-Object -Unique
}

function Permission-Purpose($Permission) {
    switch ($Permission) {
        "android.permission.RECORD_AUDIO" { return "Captures user-initiated voice input for local STT or configured STT provider." }
        "android.permission.INTERNET" { return "Connects only to user-configured LLM/STT/TTS/Embedding/Web Search/Notion providers when those features are used." }
        "android.permission.MODIFY_AUDIO_SETTINGS" { return "Routes communication audio between phone microphone, earpiece, speaker, and Bluetooth communication devices." }
        "android.permission.BLUETOOTH_CONNECT" { return "Lists and selects available Bluetooth communication audio devices on Android 12+." }
        "android.permission.POST_NOTIFICATIONS" { return "Shows required foreground voice-session notifications and user-visible status." }
        "android.permission.FOREGROUND_SERVICE" { return "Keeps user-started voice sessions active while recording/playing audio." }
        "android.permission.FOREGROUND_SERVICE_MICROPHONE" { return "Declares microphone foreground-service use on Android 14+ for user-started voice sessions." }
        default { return "Review required before store submission." }
    }
}

function Report-Value($Values, $Name) {
    if ($Values.ContainsKey($Name) -and -not [string]::IsNullOrWhiteSpace($Values[$Name])) {
        return $Values[$Name]
    }
    return "n/a"
}

function Write-Text($Path, $Lines) {
    Set-Content -Path $Path -Value ($Lines -join [Environment]::NewLine) -Encoding UTF8
}

$repoRoot = Resolve-RepoRoot
Set-Location $repoRoot

if ([string]::IsNullOrWhiteSpace($OutputDir)) {
    $timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
    $OutputDir = Join-Path $repoRoot "app\build\outputs\store_review\$timestamp"
}
$outputFull = [System.IO.Path]::GetFullPath($OutputDir)
New-Item -ItemType Directory -Force -Path $outputFull | Out-Null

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

$releaseReport = Read-KeyValueReport $ReleaseReportPath
$distributionReport = Read-KeyValueReport $DistributionManifestPath
$permissions = Manifest-Permissions (Join-Path $repoRoot "app\src\main\AndroidManifest.xml")
$gitCommit = try { (& git rev-parse --short HEAD 2>$null).Trim() } catch { "unknown" }
if ([string]::IsNullOrWhiteSpace($gitCommit)) { $gitCommit = "unknown" }
$gitDirty = try {
    $status = (& git status --short 2>$null)
    -not [string]::IsNullOrWhiteSpace(($status -join "").Trim())
} catch {
    $true
}

$packManifestPath = Join-Path $outputFull "review_pack_manifest.txt"
Write-Text $packManifestPath @(
    "AiEarbudMemory store review pack manifest",
    "generated_at=$(Get-Date -Format o)",
    "git_commit=$gitCommit",
    "git_dirty=$gitDirty",
    "release_report=$ReleaseReportPath",
    "distribution_manifest=$DistributionManifestPath",
    "support_email=$SupportEmail",
    "privacy_url=$PrivacyUrl",
    "website_url=$WebsiteUrl",
    "human_review_required=true"
)

$permissionLines = @(
    "# Permission Disclosure Draft",
    "",
    "Human review required before store submission.",
    "",
    "| Permission | Purpose |",
    "| --- | --- |"
)
foreach ($permission in $permissions) {
    $permissionLines += "| $permission | $(Permission-Purpose $permission) |"
}
Write-Text (Join-Path $outputFull "permission_disclosure.md") $permissionLines

$dataSafetyLines = @(
    "# Data Safety Draft",
    "",
    "Human review required before store submission. This draft reflects the local-first Beta design and must be reconciled with the final app-store data safety form.",
    "",
    "## Local Storage",
    "",
    "- Domains, sessions, turns, memory cards, summaries, open questions, output artifacts, embeddings, RAG events, beta events, local settings, and local crash summaries are stored on device.",
    "- Provider API keys are stored through SecretStore; production Android uses Keystore-backed local encryption.",
    "- Long-term memory is not auto-created; the user must confirm memory preview before save.",
    "",
    "## Data That May Leave The Device",
    "",
    "- STT provider may receive audio only when configured and used.",
    "- LLM provider may receive the current question plus compact memory/session/web context.",
    "- TTS provider may receive assistant reply text.",
    "- Embedding provider may receive selected memory/material text if a non-local route is configured.",
    "- Web search provider may receive explicit search queries and extracted keywords.",
    "- Notion export sends only the selected artifact and configured parent page ID using the user's own token.",
    "",
    "## Data Not Collected By Default",
    "",
    "- No external analytics service in the current Beta path.",
    "- No automatic cloud sync.",
    "- No automatic upload of full local history, full memory database, API keys, raw database exports, or deleted records.",
    "",
    "## User Controls",
    "",
    "- Manual local export.",
    "- Manual Markdown/domain bundle export.",
    "- Manual beta problem report and crash report export with redaction.",
    "- Delete/archive memory cards and clear local data.",
    "- Free/Pro does not lock existing local data."
)
Write-Text (Join-Path $outputFull "data_safety_draft.md") $dataSafetyLines

$listingLines = @(
    "# Store Listing Draft",
    "",
    "Human review required. Replace placeholders before any commercial store submission.",
    "",
    "## App Name",
    "",
    "AiEarbudMemory",
    "",
    "## Short Description",
    "",
    "Turn ordinary Bluetooth earbuds into an AI learning and memory workspace with local-first notes, summaries, and exportable outputs.",
    "",
    "## Long Description",
    "",
    "AiEarbudMemory is an Android app for people who learn through repeated AI conversation. Use a phone microphone or compatible Bluetooth headset, connect your own OpenAI-compatible LLM provider, keep memory local-first, and turn sessions into summaries, memory cards, open questions, learning notes, question trees, decision memos, and action plans.",
    "",
    "The app does not require a special AI headset and does not include unlimited AI model credits. Users choose their own provider routes where applicable. Long-term memory is saved only after user confirmation, and artifacts can be exported as Markdown.",
    "",
    "## Core Features",
    "",
    "- Bluetooth or phone-microphone voice sessions.",
    "- BYO OpenAI-compatible LLM route suitable for DeepSeek-style APIs.",
    "- Local SenseVoice STT, local BGE-small-zh embedding, and Android system TTS default route.",
    "- Local-first domains, sessions, summaries, memory cards, open questions, and output artifacts.",
    "- Explicit memory preview before long-term save.",
    "- Markdown export and beta problem-report export.",
    "- Free/Pro local entitlement model; Pro does not include model credits or cloud sync.",
    "",
    "## Required Assets Before Submission",
    "",
    "- Final app icon.",
    "- Phone screenshots showing Home, Conversation, Domains, Library, Settings, Privacy, and Beta/diagnostics states.",
    "- Final privacy policy URL: $PrivacyUrl",
    "- Support email or support page: $SupportEmail",
    "- Final website URL: $WebsiteUrl",
    "- Store-specific data safety form.",
    "- Human-reviewed payment/refund wording."
)
Write-Text (Join-Path $outputFull "store_listing_draft.md") $listingLines

$commercialTermsLines = @(
    "# Commercial Terms Draft",
    "",
    "Human legal and store-policy review required before any paid release. This draft is release-review material only, not final customer-facing terms.",
    "",
    "## Product And Purchase Scope",
    "",
    "- AiEarbudMemory is Android software that helps users use ordinary Bluetooth earbuds or the phone microphone as an AI learning input.",
    "- The app does not sell dedicated headset hardware.",
    "- The app does not include unlimited AI model usage, bundled model credits, provider subscriptions, or third-party API balances.",
    "- Users are responsible for any fees, quotas, terms, and availability of their configured LLM, STT, TTS, Embedding, Web Search, Notion, or other external providers.",
    "",
    "## Free Tier Draft",
    "",
    "- Free is intended for trial and local workflow validation.",
    "- Free may limit the number of domains, active long-term memories, and output artifacts.",
    "- Free artifact exports may include an AiEarbudMemory Free footer.",
    "- Existing local data should remain accessible and exportable through the available local export paths, subject to final store-policy review.",
    "",
    "## Pro One-Time Purchase Draft",
    "",
    "- Pro is intended to unlock local productivity limits: local domains, memory cards, sessions, artifacts, BYO provider configuration, and cleaner local exports.",
    "- Pro does not include AI model credits, cloud sync, provider fees, or guaranteed access to any third-party model.",
    "- Pro should continue to work for local features without a Plus subscription.",
    "- Beta signed licenses are validation handoffs for testers and are not payment receipts.",
    "- Production Pro entitlement must come from a reviewed commercial source such as app-store purchase validation, signed license issuance, or server-side license validation.",
    "",
    "## Plus Subscription Draft",
    "",
    "- Plus is a future optional service layer, not part of the first paid Beta unless explicitly launched.",
    "- Candidate Plus services include cloud sync, encrypted backup, remote template packs, search aggregation, scheduled reviews, and multi-device sync.",
    "- Canceling Plus should not lock the user's local data or already exported artifacts.",
    "- Plus must clearly disclose included services, renewal period, cancellation path, and any usage limits before launch.",
    "",
    "## Refund And Cancellation Draft",
    "",
    "- Final refund handling must follow the selected store, payment channel, and local consumer-protection rules.",
    "- For app-store purchases, refund requests should follow the store's official refund mechanism unless a separate reviewed policy applies.",
    "- For direct signed-license sales, define the refund window, eligibility, abuse prevention, support contact, and license revocation process before launch.",
    "- Subscription cancellation must disclose whether service access ends immediately or at the end of the paid period.",
    "",
    "## Data Access After Tier Changes",
    "",
    "- Downgrading from Pro or canceling Plus should not delete local domains, sessions, memories, summaries, questions, artifacts, or exports.",
    "- If Free limits apply after downgrade, creation of new limited items may be restricted until the user upgrades, deletes/archives old content, or exports data.",
    "- API keys, raw provider secrets, license private keys, and payment identifiers must not be included in diagnostic exports or public support materials.",
    "",
    "## Support And Disclosures",
    "",
    "- Support contact before submission: $SupportEmail",
    "- Privacy policy before submission: $PrivacyUrl",
    "- Website before submission: $WebsiteUrl",
    "- Store listing and in-app purchase screens must clearly say that users bring their own AI providers unless a future paid plan explicitly includes provider credits.",
    "- Any future bundled model quota must state quota amount, reset period, overage behavior, eligible models, and geographic/provider restrictions.",
    "",
    "## Human Review Checklist",
    "",
    "- Confirm final Free/Pro limits and whether existing data remains readable/exportable after downgrade.",
    "- Confirm the final payment channel and refund path.",
    "- Confirm whether Pro is app-store purchase, signed license, direct sale, or a combination.",
    "- Confirm Plus is not advertised before account, sync, payment, cancellation, and data-retention behavior are implemented.",
    "- Confirm all screenshots and store copy avoid implying unlimited AI usage or included model credits."
)
Write-Text (Join-Path $outputFull "commercial_terms_draft.md") $commercialTermsLines

$supportLines = @(
    "# Support And Incident Playbook Draft",
    "",
    "Human owner required before commercial launch.",
    "",
    "## Support Entry Points",
    "",
    "- Support email/page: $SupportEmail",
    "- In-app beta problem report export.",
    "- In-app local crash report export.",
    "",
    "## First Response Checklist",
    "",
    "1. Confirm app version, APK SHA256, and tester cohort from distribution manifest.",
    "2. Ask for a beta problem report export, not screenshots of API keys.",
    "3. Confirm whether the issue is provider setup, voice capture, Bluetooth route, LLM response, TTS playback, memory save, artifact export, license activation, or crash.",
    "4. For provider issues, ask for provider type/model/base URL only; never ask for raw API keys.",
    "5. For privacy issues, preserve local reports and stop further distribution of the affected build until triaged.",
    "",
    "## Severity",
    "",
    "- S0: privacy/security leak, data loss, license private key exposure, or crash loop on launch.",
    "- S1: voice/session flow unusable, activation broken for signed licenses, export data corruption.",
    "- S2: provider-specific failures, Bluetooth fallback confusion, artifact quality issues.",
    "- S3: copy, layout, or non-blocking usability issues.",
    "",
    "## Response Targets",
    "",
    "- S0: stop distribution immediately, collect minimal redacted evidence, prepare patch/rollback.",
    "- S1: triage within 24 hours for active beta cohort.",
    "- S2/S3: batch into beta release notes and roadmap.",
    "",
    "## Rollback",
    "",
    "1. Stop sending current APK/handoff links.",
    "2. Mark the affected distribution manifest as withdrawn in the release ledger.",
    "3. Rebuild from a clean commit after fix.",
    "4. Generate a new release candidate, handoff manifest, and tester note.",
    "5. Keep previous local user data accessible; do not force wipe unless the user chooses it."
)
Write-Text (Join-Path $outputFull "support_incident_playbook.md") $supportLines

$releaseLines = @(
    "# Release Evidence Summary",
    "",
    "Human review required before external store submission.",
    "",
    "## Release Candidate",
    "",
    "- Report path: $ReleaseReportPath",
    "- APK: $(Report-Value $releaseReport "apk")",
    "- APK bytes: $(Report-Value $releaseReport "apk_bytes")",
    "- APK version: $(Report-Value $releaseReport "apk_version_name") ($(Report-Value $releaseReport "apk_version_code"))",
    "- Release git commit: $(Report-Value $releaseReport "git_commit")",
    "- Release git dirty: $(Report-Value $releaseReport "git_dirty")",
    "- Signing configured: $(Report-Value $releaseReport "release_signing_configured")",
    "- License public key configured: $(Report-Value $releaseReport "license_public_key_configured")",
    "- Tests run: $(Report-Value $releaseReport "tests_run")",
    "",
    "## Beta Distribution",
    "",
    "- Manifest path: $DistributionManifestPath",
    "- Classification: $(Report-Value $distributionReport "classification")",
    "- Tester cohort: $(Report-Value $distributionReport "tester_cohort")",
    "- APK SHA256: $(Report-Value $distributionReport "apk_sha256")",
    "- APK version: $(Report-Value $distributionReport "apk_version_name") ($(Report-Value $distributionReport "apk_version_code"))",
    "- Handoff git commit: $(Report-Value $distributionReport "git_commit")",
    "- Handoff git dirty: $(Report-Value $distributionReport "git_dirty")",
    "- Release git commit: $(Report-Value $distributionReport "release_git_commit")",
    "- Release git dirty: $(Report-Value $distributionReport "release_git_dirty")",
    "- Tests run: $(Report-Value $distributionReport "tests_run")",
    "",
    "## Known Launch Blockers",
    "",
    "- Legal/privacy policy review.",
    "- Store listing screenshots and visual assets.",
    "- Payment/refund/support terms.",
    "- Production crash-free metric decision if external telemetry is introduced.",
    "- TTS/model licensing review for any non-system bundled model route."
)
Write-Text (Join-Path $outputFull "release_evidence_summary.md") $releaseLines

$warningLines = @(
    "# Store Review Warnings",
    "",
    "These warnings are generated from local release evidence. Human review is still required.",
    ""
)
$initialWarningLineCount = $warningLines.Count
if ((Report-Value $releaseReport "tests_run") -ne "True" -and (Report-Value $releaseReport "tests_run") -ne "true") {
    $warningLines += "- Release candidate report does not show tests_run=True."
}
if ((Report-Value $releaseReport "git_commit") -eq "n/a" -or (Report-Value $releaseReport "git_dirty") -eq "n/a") {
    $warningLines += "- Release candidate report lacks git_commit/git_dirty fields; rebuild with the current release script before external distribution."
}
if ((Report-Value $distributionReport "classification") -ne "SIGNED_BETA_CANDIDATE") {
    $warningLines += "- Latest distribution manifest is not classified as SIGNED_BETA_CANDIDATE."
}
if ((Report-Value $distributionReport "tests_run") -ne "True" -and (Report-Value $distributionReport "tests_run") -ne "true") {
    $warningLines += "- Latest distribution manifest does not show tests_run=True."
}
if ([string]::IsNullOrWhiteSpace((Report-Value $distributionReport "apk_version_name")) -or [string]::IsNullOrWhiteSpace((Report-Value $distributionReport "apk_version_code"))) {
    $warningLines += "- Latest distribution manifest lacks APK version metadata."
}
if ($gitDirty) {
    $warningLines += "- Current git worktree is dirty; store review pack is not from a clean source state."
}
if ($SupportEmail -eq "support@example.com") {
    $warningLines += "- Support email still uses the default placeholder; replace it before store submission."
}
if ($PrivacyUrl -eq "TBD") {
    $warningLines += "- Privacy URL is still TBD; replace it before store submission."
}
if ($WebsiteUrl -eq "TBD") {
    $warningLines += "- Website URL is still TBD; replace it before store submission."
}
if ($warningLines.Count -eq $initialWarningLineCount) {
    $warningLines += "No automated warning bullets were generated beyond mandatory human review."
}
Write-Text (Join-Path $outputFull "review_warnings.md") $warningLines

Write-Host "Store review pack generated"
Write-Host "Output: $outputFull"
Write-Host "Manifest: $packManifestPath"
