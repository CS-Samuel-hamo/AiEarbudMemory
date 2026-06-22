# AiEarbudMemory

AiEarbudMemory is a native Kotlin Android app that turns an existing Bluetooth headset into an AI learning and memory entry point.

The product does not require a special AI headset. Users can bring their own OpenAI-compatible LLM API, use local STT/Embedding/TTS where available, keep memory local-first, and export learning outputs such as notes, question trees, decision memos, and action plans.

## Product Positioning

One-line product:

> Use ordinary Bluetooth earbuds or a phone microphone to talk with your chosen AI, then turn the conversation into long-term memory, searchable learning assets, and exportable outputs.

Commercial positioning:

- The app is the product; earbuds are the input device.
- No dependency on Doubao, ChatGPT app, Kimi, headset vendor apps, manufacturer headset SDKs, root access, or AccessibilityService.
- Default route is BYO AI: users configure their own LLM/STT/TTS/Embedding/Web Search providers.
- The paid value is workflow, memory management, artifact generation, export, templates, and optional sync, not reselling unlimited model calls.

External category checks:

- Plaud sells value around recording-to-structured-output workflows, templates, and transcription minutes, not only hardware: <https://support.plaud.ai/hc/en-us/articles/50742099278617-Comparison>
- Notion AI shows that AI features around a workspace and knowledge workflow can be a paid layer: <https://www.notion.com/pricing>
- Limitless/Pendant-style memory hardware illustrates why AiEarbudMemory should avoid hardware and cloud-cost commitments in the first phase: <https://www.limitless.ai/new>

## Core Workflow

```text
Bluetooth headset / phone microphone / text
-> Session
-> Session Summary
-> user-confirmed Memory Card
-> Open Questions
-> Output Artifact
-> export / reuse / continue next time
```

Important product rule:

- Full sessions are saved as logs.
- Long-term memory is not auto-written.
- `记住这个` creates a preview first.
- Only user confirmation writes to long-term memory.
- Web search snippets are temporary unless the user explicitly saves them.

## Information Architecture

The app uses five main tabs:

- Home: current domain, continue last session, start voice/text learning, recent outputs, today’s open questions.
- Conversation: current session turns, used memory/web context, summarize, remember, generate outputs.
- Domain: long-term learning spaces with goals, current question, memories, summaries, questions, and outputs.
- Library: Memories, Session Summaries, Open Questions, Output Artifacts.
- Settings: LLM, STT, TTS, Embedding, Web Search, prompt preferences, privacy/export, advanced diagnostics.

## Current Implementation Status

Implemented:

- Native Kotlin Android app with Jetpack Compose.
- Room database for domains, sessions, turns, memory cards, FTS, embeddings, RAG events, summaries, open questions, and output artifacts.
- Local-first memory cards with merge/update behavior.
- Domain-scoped RAG retrieval so unrelated domains are not mixed by default.
- RAG diagnostics show retrieval scope, selected memory titles/domains, and warn if a scoped retrieval hits another domain.
- Session summary and open-question generation.
- Output artifacts: study notes, question trees, weekly reviews, industry maps, decision memos, action plans, and article drafts.
- Output artifact view/edit/copy/export Markdown flow.
- Free Markdown artifact exports include a short AiEarbudMemory Free footer; Pro exports are clean Markdown.
- Home workspace overview with active domain, asset counts, and a next-step hint driven by the first-output state.
- Home first-loop guidance has been upgraded into a "10-minute first output" beta script with progress, the current acceptance check, a stage-aware primary action, Library/Artifact placement, and direct open/export actions once an artifact exists.
- Home now includes a first-loop completion report that checks whether a tester has completed the full trial path: home goal selection, real domain, conversation, summary, confirmed memory, generated artifact, Markdown export, and continue-last validation.
- Home now keeps setup checks and audio device diagnostics out of the normal path; they appear in Settings advanced tools or when an error needs recovery.
- Library overview with domain-scoped counts, user-triggered text/Markdown material import, a local output-template selector, current-domain Markdown bundle export, Obsidian-style Markdown folder export, and full local JSON backup export/import with system share/save/open actions.
- Conversation screen presents the current learning session with domain context, turn counts, memory/evidence visibility, suggested starter prompts, and workflow actions for summary, memory preview, and artifacts.
- Domain screen now acts as a domain dashboard with learning goal, main question, progress hint, next action, asset map, question tree, open questions, key memories, and recent artifacts.
- Open questions now support a usable learning-loop state flow: continue from a question, mark it in progress, resolve, reopen, or archive it.
- Domain search scans the active domain across memories, session summaries, open questions, and output artifacts, with direct actions to open or continue from each result.
- Continue-last restores the latest domain summary, active open questions, and top related memories, then shows those assets in the conversation evidence panel.
- Memory detail view shows type, usage hint, confidence, keyword/topic/entity/source metadata, continue-from-memory prompt, pin/edit actions, and deletion confirmation.
- Artifact detail view shows user-facing type/status/source metadata, supports edit/copy/export, marks successful exports, can continue a new question from the artifact, and requires confirmation before deletion.
- Local output-template selector is available in Conversation, Library overview, and Artifact Library. It currently includes study note, question tree, weekly review, industry map, decision memo, action plan, and article draft; remote template packs remain future Plus work.
- Output templates now include local parameters for depth, purpose, counterargument/risk sections, and next-action sections. These options are injected into artifact prompts and visible before generation.
- Conversation workflow router for commands such as `总结本轮`, `继续上次`, `生成学习笔记`, `生成问题树`, `生成行业地图`, `生成决策备忘录`, `生成行动计划`, `生成周复盘`, and `整理成文章草稿`.
- Natural-language export workflow for `导出成果` / `导出最新成果` / `保存成 Markdown`, which exports the latest artifact in the active domain and opens the artifact library.
- Material import uses Android's document picker for TXT, Markdown, HTML, selectable-text PDF, DOCX, PPTX, and XLSX files, converts selected files into current-domain `source` memory cards, records the source format, indexes them for FTS/embedding retrieval, and can turn a source card into a `source_summary` artifact plus open questions. When a real LLM route is available the summary can be LLM-enhanced; otherwise it falls back to local rules. Scanned PDF OCR and legacy binary Office formats remain future work.
- Current-domain Markdown exports now support a single-file asset bundle, an Obsidian-style folder package with `index.md`, `memories/`, `summaries/`, `questions/`, and `artifacts/`, a shareable/saveable ZIP package through Android's system share sheet and Create Document picker, direct writing into a user-selected Android folder/vault through Open Document Tree, and manual artifact export to Notion as a child page using the user's own Notion integration token.
- Current-domain weekly review generation turns recent summaries, open questions, related memories, and artifacts into a Markdown review with progress, learnings, unresolved questions, next actions, and review risks. This is local/manual; automatic weekly/monthly review scheduling remains future work.
- Settings-backed prompt presets: Direct Structured, Research Analysis, Socratic Deepening.
- Local Free/Pro license state for commercial beta validation.
- Free limits are enforced locally: one user domain, 20 active long-term memories, and 5 output artifacts.
- Settings includes a productized Free/Pro entitlement panel with usage counts, limit warnings, Pro unlocks, and explicit notes that Pro does not include model credits or cloud sync.
- Settings includes local commercial-validation buttons for Pro buy-once willingness, not-enough-value feedback, and Plus interest in cloud sync/templates.
- Settings explains the Free export footer policy so users can tell why Pro produces clean Markdown.
- Settings includes quick setup presets for the recommended beta route: local STT, local Embedding, Android system TTS, DeepSeek/OpenAI-compatible LLM, research prompt, and DuckDuckGo search without a search API key.
- Settings includes an LLM self-test button that saves the draft configuration, runs the same provider route used by conversations, and clearly distinguishes trial-mode success from real API success or failure.
- Settings includes a Web Search self-test button that saves the draft configuration, runs the same search provider route used by conversations, and reports source count plus cross-check status.
- Settings includes a Beta readiness panel that separates what can be tested now, what blocks commercial release, provider self-test status, the recommended tester script, and the manual beta problem-report export path. The readiness panel blocks real-phone Beta readiness when the app is still a debug, old, or unsigned release build.
- Settings includes a release hardening checklist that distinguishes local Beta readiness from formal commercial-release blockers such as payment/licensing, release signing, legal review, store compliance, and crash monitoring.
- Settings shows a store compliance checklist for privacy disclosure, data export/delete, key storage, permission declarations, provider data disclosure, TTS/model licensing, payment terms, listing assets, and support/incident process.
- Settings includes a real-phone Beta test script with one-tap step actions plus pass/fail marking for signed-beta install verification, migration/restore validation, provider, home goal selection, domain, voice, conversation, summary, memory, artifact, export, and continue-last.
- Settings advanced diagnostics can export and clear local crash reports captured by the app-level uncaught-exception handler; crash summaries include the current build/version and current-version crash count.
- Settings includes a local Beta metrics panel for first-output progress, home goal selection, generated/exported artifacts, continue-last usage, provider self-test pass/fail counts, and voice success/problem counts.
- Settings includes a privacy disclosure panel that explains local storage, outbound provider conditions, memory confirmation, temporary web search context, export, diagnostics, and local data clearing.
- Provider API keys are stored through a local SecretStore instead of ordinary DataStore; production Android uses Keystore-backed encryption, while tests use an in-memory store.
- When a Free limit is reached, the app shows actions to manage old content, export a backup, or activate Pro.
- Output artifacts can be deleted from the artifact detail screen, so Free users can stay within the local limit.
- Advanced diagnostics can be exported manually from Settings; diagnostics redact common API key, token, and bearer-secret patterns.
- Beta problem reports can be exported manually with redacted diagnostics, triage hints, recent turns, audio/provider/RAG state, and reproduction prompts for testers.
- Beta problem reports and diagnostics include the first-loop completion report, so testers can show exactly where the learning workflow stalled.
- Beta problem reports and diagnostics include the release hardening checklist and store compliance checklist, so tester feedback can be separated from formal launch blockers.
- Beta problem reports and diagnostics include the real-phone Beta script status and any step-level pass/fail markers.
- Beta problem reports and diagnostics include a versioned local crash summary when crash reports exist, so current-version crashes can block Beta readiness before more testers receive the build.
- Beta problem reports and diagnostics include local commercial-validation signals for Pro and Plus interest.
- Beta problem reports and local JSON export include local-only `beta_events` so tester feedback can be tied to the funnel step without external analytics, including domain bundle exports.
- Web search settings with DuckDuckGo default and Tavily/Brave advanced options.
- Local SenseVoice STT, local BGE-small-zh embedding, Android system TTS as the default route, and an optional local Piper TTS prototype path.
- Local Piper TTS is visibly marked in the app as prototype-only; switching to Android system TTS removes the bundled prototype voice from the default commercial beta path.
- Bluetooth communication audio routing with phone microphone fallback.
- Trial mode is on by default; internally this is `MOCK_MODE=true`, so fresh installs and tests do not call external APIs.
- Unit tests that do not call external APIs.

Known commercial-release issue:

- The currently bundled Piper Xiao Ya TTS model is for prototype validation only. The default route is now Android system TTS; if Piper is selected for release, it must be replaced with a commercial-use model or a properly licensed provider.

## Business Model

Planned tiers:

- Free: one domain, limited long-term memories and artifacts, trial/local route, manual Markdown export.
- Pro one-time purchase: unlimited local domains, memories, sessions, artifacts, BYO providers, local STT/Embedding/TTS, Markdown/JSON export.
- Plus subscription later: cloud sync, encrypted backup, web search aggregation, template/prompt packs, weekly/monthly reviews, multi-device sync.

Default decision:

- First commercial validation should focus on Free + Pro one-time purchase.
- Plus should wait until retention and workflow value are proven.
- Pro does not include model credits.
- Subscription should not lock local core functionality.

Current local beta licensing:

- Free is the default.
- Pro can be activated locally for beta testing with a development activation code.
- The current local code path records its activation source as `LocalBetaCode`; it unlocks local Pro limits for beta validation but does not satisfy formal commercial-release readiness.
- Pro can also be activated with an offline signed license token when the app is built with `AEM_LICENSE_PUBLIC_KEY_BASE64`; signed licenses record `SignedLicense` and can satisfy the production authorization readiness gate.
- Signed license private keys must stay outside the app and repository.
- Formal commercial readiness requires a production source such as app-store purchase validation, a signed license, or server-side license validation.
- The current local code path is a product-validation scaffold, not a final anti-tamper licensing system.
- Formal release can replace `LicenseRepository` with app-store purchase, signed license files, or server validation without changing the core local learning workflow.

Offline license tooling:

- `tools/license/LicenseTool.java` generates P-256 signing keys, issues signed Pro license tokens, and verifies tokens with the public key.
- `tools/license/test_license_tool.ps1` compiles the tool in a temp directory and runs a generate/issue/verify self-test.
- `tools/release/issue_beta_license.ps1` safely issues per-tester signed Pro tokens from the repository-external release secrets directory, verifies each token, writes a manifest and handoff, and rejects direct personal identifiers in license subjects.
- Generated private keys and license tokens are ignored by git; keep production key material outside this workspace.

Migration backup tooling:

- `tools/android/convert_raw_db_backup_to_json.ps1` converts a raw Room database `.tar` backup into a JSON fallback with the same top-level arrays as the in-app local backup export.
- `tools/android/test_raw_db_backup_to_json.ps1` creates a temporary SQLite backup fixture, runs the converter, and verifies that provider configs and embedding vectors are not exported.
- The Android app can import a local JSON backup through `资料库 -> 导入 JSON`; restore is merge-style by id, omits provider API keys, and rebuilds memory/turn FTS indexes.

## Provider Settings

Settings supports:

```text
LLM_BASE_URL
LLM_API_KEY
LLM_MODEL
STT_BASE_URL
STT_API_KEY
STT_MODEL
EMBEDDING_BASE_URL
EMBEDDING_API_KEY
EMBEDDING_MODEL
EMBEDDING_DIM
WEB_SEARCH_PROVIDER
WEB_SEARCH_BASE_URL
WEB_SEARCH_API_KEY
WEB_SEARCH_MAX_RESULTS
TTS_PROVIDER
CUSTOM_SYSTEM_PROMPT
```

Local defaults:

- STT: `local://sensevoice-int8`
- Embedding: `local://bge-small-zh-v1.5`
- TTS: Android system TTS by default; optional `local_piper_prototype` through AudioTrack for prototype-only testing
- Web Search: off by default, DuckDuckGo route available without a search API key

LLM behavior:

- OpenAI-compatible chat completions.
- Suitable for DeepSeek-style APIs.
- Prompt priority is safety/privacy constraints, product behavior constraints, user prompt preset/custom prompt, domain context, then current question.

## Build And Validation

Windows validation commands used for this workspace:

```powershell
$env:JAVA_HOME='D:\androidstudio\jbr'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat "-Dorg.gradle.jvmargs=-Xmx512m -XX:MaxMetaspaceSize=256m -XX:+UseSerialGC -Xss512k -Xshare:off -Dfile.encoding=GBK" "-Dfile.encoding=GBK" "-Dkotlin.compiler.execution.strategy=in-process" testDebugUnitTest --no-daemon --max-workers=1
.\tools\license\test_license_tool.ps1
.\tools\android\test_raw_db_backup_to_json.ps1
.\gradlew.bat "-Dorg.gradle.jvmargs=-Xmx512m -XX:MaxMetaspaceSize=256m -XX:+UseSerialGC -Xss512k -Xshare:off -Dfile.encoding=GBK" "-Dfile.encoding=GBK" "-Dkotlin.compiler.execution.strategy=in-process" assembleDebug --no-daemon --max-workers=1
```

Debug APK:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Release candidate signing:

Generate local release secrets outside the repository:

```powershell
.\tools\release\bootstrap_release_secrets.ps1 -OutputDir "D:\secure\aiearbudmemory-release"
```

```powershell
$env:AEM_RELEASE_STORE_FILE='D:\path\to\aiearbudmemory-release.p12'
$env:AEM_RELEASE_STORE_PASSWORD='store-password'
$env:AEM_RELEASE_KEY_ALIAS='aiearbudmemory'
$env:AEM_RELEASE_KEY_PASSWORD='key-password'
$env:AEM_LICENSE_PUBLIC_KEY_BASE64='base64-x509-ec-public-key'
.\tools\release\build_release_candidate.ps1
```

For pipeline validation on a machine without signing material:

```powershell
.\tools\release\build_release_candidate.ps1 -AllowUnsigned -SkipTests
```

For local script validation from a dirty worktree, add `-AllowDirty` and keep it internal.

Beta tester handoff:

```powershell
.\tools\release\package_beta_distribution.ps1 -TesterCohort "first-10-testers"
```

Beta Pro license handoff:

```powershell
.\tools\release\issue_beta_license.ps1 -SecretsDir "D:\secure\aiearbudmemory-release" -Subject "beta-001" -ValidDays 365
```

Beta release ledger:

```powershell
.\tools\release\update_beta_release_ledger.ps1 `
  -LedgerDir "D:\secure\aiearbudmemory-release\ledger" `
  -TesterLabel "beta-001" `
  -DistributionManifestPath "D:\path\to\distribution_manifest.txt" `
  -LicenseManifestPath "D:\secure\aiearbudmemory-release\issued-licenses\aem-pro-beta-001.manifest.txt"
```

Beta release audit:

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

```powershell
.\tools\release\check_release_environment.ps1
```

```powershell
.\tools\release\audit_beta_release.ps1 `
  -LedgerDir "D:\secure\aiearbudmemory-release\ledger" `
  -TesterLabel "beta-001"
```

The default handoff requires a signed build, configured license public key, `tests_run=True`, a clean release build source, and a current git commit that matches the release-candidate report.
The first signed Beta line uses Android `versionName=0.1.0-beta.1` and `versionCode=2`, so tester phones and verification reports can distinguish it from the earlier `0.1.0-phase-a` demo install.
Release reports, distribution manifests, the external beta ledger, phone preflight reports, and phone verification reports all carry APK version metadata so SHA checks and human-readable version checks stay aligned.
When `prepare_beta_release.ps1` receives `-LedgerDir` and `-TesterLabel`, it writes the external beta ledger before the final audit; pass `-LicenseManifestPath` to attach the issued tester license manifest.

For internal unsigned pipeline validation only:

```powershell
.\tools\release\package_beta_distribution.ps1 -AllowUnsigned -TesterCohort "internal-pipeline"
```

For signed internal validation after `-SkipTests`, use:

```powershell
.\tools\release\package_beta_distribution.ps1 -AllowUntested -TesterCohort "internal-signed-smoke"
```

For signed internal validation from dirty source or a commit mismatch, use:

```powershell
.\tools\release\package_beta_distribution.ps1 -AllowDirtySource -TesterCohort "internal-source-smoke"
```

Store review draft pack:

```powershell
.\tools\release\generate_store_review_pack.ps1 `
  -SupportEmail "beta-support@example.com" `
  -PrivacyUrl "https://example.com/privacy" `
  -WebsiteUrl "https://example.com/aiearbudmemory"
```

The generated review pack includes permission disclosure, commercial terms,
data-safety, store listing, support/incident, release-evidence, warning, and
manifest drafts. These are review materials only; final payment, refund,
privacy, support, and store-submission approval still require human review.

Do not commit release keystores, passwords, or license private keys. The license public key is safe to ship, but should still be versioned deliberately. The app records whether the current build is debug, unsigned release, or signed release candidate; debug APKs and unsigned release builds stay blocked in commercial-release readiness.

Install debug APK:

```powershell
.\tools\android\install_debug_apk.ps1
```

or:

```powershell
$adb="$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
& $adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

Install signed Beta APK:

```powershell
.\tools\android\install_signed_beta_apk.ps1 `
  -DistributionManifestPath "D:\path\to\distribution_manifest.txt" `
  -CheckOnly
```

If the phone already has a debug build, Android may reject the signed Beta
because the signing certificates differ. The signed Beta installer will not
uninstall automatically. Run `-CheckOnly` first; it writes a non-destructive
phone preflight report under
`app\build\outputs\beta_phone_preflight\<timestamp>\install_preflight_report.txt`
unless `-PreflightReportPath` is supplied. Export data from the old app,
then try `-AllowKeepDataUninstall` to ask Android to keep app data while
replacing the signing lineage. Uninstall-based migration requires either
`-BackupEvidencePath "D:\path\to\backup-or-export-file"` or the explicit
`-SkipBackupEvidenceCheck` override. Prefer the full local JSON backup export;
the installer records its size and SHA256 and validates the expected
AiEarbudMemory backup arrays when the evidence file is JSON. Use
`-AllowDataLossUninstall` only if deleting old app-local data is acceptable.

If the old app can still open, tap `资料库 -> 分享 JSON` or
`资料库 -> 保存 JSON`; older builds may show `资料库 -> JSON 备份` or
`设置 -> 隐私与导出 -> 导出本地数据`. Then collect the latest JSON evidence with:

```powershell
.\tools\android\collect_backup_evidence.ps1
```

If no JSON export exists but the old debuggable app still allows ADB `run-as`,
the collector falls back to a raw Room database `.tar` evidence file. This is
acceptable as migration safety evidence, but JSON remains the preferred
user-readable backup. Convert a raw `.tar` into a JSON fallback before migration
when possible:

```powershell
.\tools\android\convert_raw_db_backup_to_json.ps1 `
  -BackupEvidencePath "D:\path\to\aiearbudmemory-raw-db-backup.tar"
```

The conversion helper exports the same top-level arrays as the in-app JSON
backup path and intentionally omits provider configs and embedding vectors.
The app can restore that JSON fallback from `资料库 -> 导入 JSON`; restore is
merge-style by id and does not import provider API keys.

After a real install, the signed Beta installer automatically runs the phone
verification helper against the distribution manifest. You can still re-run the
same verifier later, or use it when an APK was installed by another route:

```powershell
.\tools\android\verify_signed_beta_install.ps1 `
  -DistributionManifestPath "D:\path\to\distribution_manifest.txt"
```

If ADB shows `unauthorized`, approve USB debugging on the phone. If no prompt appears, revoke USB debugging authorizations in Android Developer Options, reconnect USB, and run `adb devices` again.
