# AiEarbudMemory Product Specification

## 1. Product Goal

AiEarbudMemory is a commercial-oriented native Android app that lets users use ordinary Bluetooth earbuds, a phone microphone, or text input to talk with their chosen AI and turn the conversation into long-term domain learning assets.

The product goal is not "sell an AI headset." The goal is to make an existing headset an AI input route for:

- domain learning conversations
- user-confirmed long-term memory
- session summaries for continuity
- open questions for deeper learning
- exportable output artifacts

MVP principles:

- Native Kotlin Android app.
- Works with common Bluetooth headsets through Android communication audio routing.
- No Doubao, ChatGPT app, Kimi, headset vendor app, headset vendor SDK, root, or AccessibilityService dependency.
- Users can configure third-party STT, LLM, TTS, Embedding, and Web Search providers.
- LLM interface is OpenAI-compatible and suitable for DeepSeek-style APIs.
- Local-first Room memory.
- `MOCK_MODE=true` by default.
- No local LLM in MVP.
- Automated tests must not call external APIs.

## 2. Architecture

```text
UI
  Compose screens, state, user workflows

Application
  session orchestration, workflow intent routing, memory preview, artifact generation

Domain
  provider interfaces, conversation flow, memory/RAG policy

Data
  Room entities, DAOs, FTS, embeddings, export

Platform
  Android audio routing, recorder, foreground service, permissions, clipboard/files
```

Core pipeline:

```text
Input -> Session -> Session Summary -> Memory Preview -> Memory Card
      -> Open Questions -> Output Artifact -> Export / Reuse / Continue
```

## 3. Packages / Modules

Current single app module:

```text
app/src/main/java/com/aiearbudmemory/
  app/
  audio/
  conversation/
  data/
  memory/
  providers/
  rag/
  settings/
  ui/
  voice/
  voicecommands/
  websearch/
```

Responsibilities:

- `app`: dependency wiring, app-level IO, clipboard/export helpers.
- `audio`: Android communication audio route, recorder, diagnostics, foreground voice session.
- `conversation`: sessions, turns, workflow router, summaries, memory preview, artifacts.
- `data`: Room database, entities, DAOs, migrations, local export.
- `memory`: memory card creation, merge/update, FTS/embedding indexing.
- `providers`: mock/local/HTTP STT, LLM, TTS, Embedding providers.
- `rag`: domain-scoped retrieval, prompt context, RAG event logging.
- `settings`: DataStore provider settings, SecretStore provider API keys, mock mode, prompt presets.
- `ui`: Compose tabs and ViewModel.
- `voice`: turn assembly, STT confidence/duration handling.
- `voicecommands`: deterministic Chinese command parsing.
- `websearch`: explicit search planning, provider adapters, cross-check summaries.

## 4. Data Schema

Room database includes:

- `domains`: long-term learning spaces.
- `sessions`: complete learning conversations, bound to a domain.
- `turns`: user/assistant messages.
- `memory_cards`: user-confirmed long-term memory.
- `memory_card_fts`: FTS index for memory title/content/type/keywords/topics/project tag.
- `turn_fts`: FTS index for transcript search.
- `embeddings`: optional local/remote vectors for memory retrieval.
- `rag_events`: local audit log of retrieved memory.
- `session_summaries`: continuity summaries for `继续上次`.
- `open_questions`: follow-up questions extracted from summaries.
- `output_artifacts`: generated user-facing deliverables.

Key object rules:

- `Session` is raw process, not long-term memory.
- `SessionSummary` is continuity context, not durable memory.
- `MemoryCard` is a future-RAG asset and requires user confirmation.
- `OutputArtifact` is a readable/editable/exportable deliverable.
- Old data without a domain belongs to `default-domain` / `未归档`.

## 5. Screens

Bottom navigation:

1. Home
   - current domain
   - first-output recommended next action
   - continue last session
   - start new learning
   - start voice learning
   - text learning
   - recent outputs
   - today’s open questions
   - 10-minute first-output guide with active-domain checks
   - first-loop completion report covering domain, conversation, summary, memory confirmation, artifact generation, export, and continue-last

2. Conversation
   - current session turns
   - memory/web context used in the last response
   - summarize session
   - generate study note
   - generate question tree
   - generate decision memo
   - generate action plan
   - memory preview confirmation

3. Domain
   - learning goal
   - current question
   - keywords
   - domain counts for memory/summary/question/artifact
   - domain selection and editing

4. Library
   - Memories
   - Session Summaries
   - Open Questions
   - Output Artifacts
   - artifact detail/edit/copy/export

5. Settings
   - LLM
   - STT
   - TTS
   - Embedding
   - Web Search
   - quick setup presets for recommended beta provider routes
   - prompt presets and custom system prompt
   - privacy/export
   - advanced diagnostics
   - release hardening checklist separating Beta readiness from formal commercial-release blockers
   - real-phone Beta readiness gate that blocks debug, old, or unsigned release builds before external phone testing
   - real-phone Beta test script with one-tap step actions and pass/fail markers for signed-beta install verification, migration/restore validation, provider, home goal selection, domain, voice, conversation, summary, memory, artifact, export, and continue-last
   - local crash report export and clear controls
   - local commercial-validation signal buttons for Pro buy-once willingness and Plus interest

## 6. Permissions

Required or conditional permissions:

- `RECORD_AUDIO`: microphone input.
- `BLUETOOTH_CONNECT`: Android 12+ Bluetooth communication devices.
- `INTERNET`: user-configured providers and optional web search.
- `ACCESS_NETWORK_STATE`: provider availability.
- `FOREGROUND_SERVICE`: active voice session.
- `FOREGROUND_SERVICE_MICROPHONE`: Android 14+ microphone foreground service compliance.
- `POST_NOTIFICATIONS`: Android 13+ foreground/session notification.

Explicitly excluded:

- AccessibilityService.
- root-only access.
- vendor headset SDK permissions.
- broad storage permissions except user-triggered export/import through platform-safe flows.

## 7. Audio Routing Requirements

Product language:

- Say "当前正在用蓝牙耳机说话" or "当前正在用手机麦克风".
- Do not expose "Bluetooth SCO" as the main user-facing concept.

Technical requirements:

- Use Android communication audio APIs.
- Prefer `AudioManager.setCommunicationDevice(...)` where available.
- Use `MODE_IN_COMMUNICATION` during active voice sessions.
- Select Bluetooth communication devices when Android exposes them.
- Fall back to phone microphone when Bluetooth microphone routing is unavailable.
- Show a clear message if a headset only supports playback, not communication microphone input.
- Release selected communication device and audio mode when the session ends.

MVP non-goals:

- No headset button interception.
- No always-on wake word.
- No vendor SDK.

## 8. Provider Interfaces

All providers must have deterministic mock implementations.

Provider categories:

- STT: local SenseVoice route or HTTP speech-to-text provider.
- LLM: OpenAI-compatible chat completions.
- TTS: Android system TTS by default; optional local Piper prototype route; future HTTP/provider route can be added behind the same interface.
- Embedding: local BGE-small-zh route or HTTP embedding provider.
- Web Search: DuckDuckGo default route, Tavily/Brave advanced routes.

Settings fields:

```text
LLM_BASE_URL
LLM_API_KEY
LLM_MODEL
STT_BASE_URL
STT_API_KEY
STT_MODEL
TTS_PROVIDER
EMBEDDING_BASE_URL
EMBEDDING_API_KEY
EMBEDDING_MODEL
EMBEDDING_DIM
WEB_SEARCH_PROVIDER
WEB_SEARCH_BASE_URL
WEB_SEARCH_API_KEY
WEB_SEARCH_MAX_RESULTS
CUSTOM_SYSTEM_PROMPT
```

Prompt presets:

- Direct Structured.
- Research Analysis.
- Socratic Deepening.

Prompt priority:

```text
safety/privacy constraints
> product behavior constraints
> prompt preset
> user custom prompt
> domain/session/memory/web context
> current user message
```

## 9. Conversation Flow

Text or voice flow:

1. Create or select a domain.
2. Start a session.
3. Save every user/assistant turn.
4. Parse deterministic app commands first.
5. Route workflow intents such as `总结本轮` or `生成问题树`.
6. For ordinary questions, retrieve domain-scoped memory and latest summary.
7. Add explicit web search context only when the user asks to search/latest/check online.
8. Send compact prompt to the configured LLM.
9. Save assistant turn.
10. Speak reply when voice session is active.
11. User may summarize, remember, generate outputs, or continue later.

Write operations:

- `记住这个` creates memory preview only.
- User confirmation writes memory.
- Users choose an output template before generating artifacts in the product UI.
- Artifact generation writes a draft artifact.
- Artifact edit requires save.
- Free artifact export appends a short AiEarbudMemory Free footer.
- Pro artifact export writes clean Markdown without the Free footer.
- Current-domain bundle export writes a local Markdown file containing that domain's memories, summaries, open questions, and output artifacts.
- Current-domain Obsidian folder export writes a local Markdown directory with `index.md`, `memories/`, `summaries/`, `questions/`, and `artifacts/`.
- Current-domain Obsidian ZIP share writes a local ZIP package and opens Android's system share sheet through FileProvider.
- Current-domain Obsidian ZIP document save writes the same ZIP package to a user-selected Android document URI.
- Current-domain Obsidian folder tree export writes the same Markdown folder package into a user-selected Android folder/vault through Open Document Tree.
- Artifact Notion export creates a Notion child page under a user-configured parent page using a user-provided Notion integration token.
- Full local JSON backup export writes the complete local data snapshot and must support both Android system share and Android Create Document save, so migration backup evidence can be copied off device without ADB `run-as`.
- Full local JSON backup import must use Android's system file picker, merge records by stable id instead of clearing local data, omit provider secrets and embedding vectors, and rebuild memory/turn FTS indexes so restored data is searchable.
- Current-domain weekly review generation writes a `weekly_review` output artifact based on recent summaries, open questions, related memories, and existing artifacts.

Local output templates:

- `study_note`: learning note
- `question_tree`: question tree
- `weekly_review`: current-domain review
- `industry_map`: industry map
- `decision_memo`: decision memo
- `action_plan`: action plan
- `article_draft`: article/report draft

Template parameters:

- depth: brief, standard, detailed
- purpose: learning, research, output
- include contrarian/risk section: on/off
- include next actions: on/off
- Parameters must be injected into LLM artifact prompts and reflected in local fallback Markdown.

## 10. Memory / RAG Behavior

Memory card fields:

- title
- summary
- keywords
- topics
- entities
- content
- source_turn_ids
- domain_id
- confidence
- updated_at

Memory card types:

- `concept`
- `conclusion`
- `question`
- `method`
- `source`
- `task`
- `preference`
- `note`

RAG rules:

- Retrieve within the current domain by default.
- Include latest session summary for continuity.
- Include top-k relevant memory cards.
- Log retrieval in `rag_events`.

Material import:

- Must be manually triggered by the user through Android's document picker.
- Supports TXT, Markdown, HTML, selectable-text PDF, DOCX, PPTX, and XLSX files in the current local implementation.
- Imported files become current-domain `source` memory cards.
- Imported source cards must be indexed through the same FTS/embedding path as other memory cards.
- A source card can generate a `source_summary` output artifact and active open questions.
- Source summaries should use the configured LLM when it returns grounded Markdown, and fall back to local rules when MOCK_MODE is on, the LLM fails, or the output is not usable.
- Large imports may be capped for local indexing and should be marked as truncated.
- Scanned PDF OCR and legacy binary Office formats remain future work.

Domain bundle export:

- Must include only the active domain by default.
- Must separate memory, session summary, open question, and output artifact sections.
- Must redact common API key, token, bearer, authorization, and `sk-...` patterns.
- Must be manually triggered by the user.
- Must not imply cloud sync or automatic publication.

Obsidian folder export:

- Must include `index.md` with links to generated Markdown notes.
- Must split memories, summaries, questions, and output artifacts into separate folders.
- Must include only the active domain by default.
- Must use the same redaction rules as the single-file domain bundle.
- Plain folder export writes inside the app export directory.
- ZIP share opens Android's system share sheet.
- ZIP document save opens Android's Create Document picker for a user-selected `.zip` destination.
- Folder tree export opens Android's Open Document Tree picker and writes a timestamped Obsidian-style subfolder into the selected destination.
- Notion export must be manually triggered from an artifact detail view and must not sync automatically.
- Notion export uses a separate external export setting and stores the Notion token in SecretStore.
- Do not scan and inject the entire memory database.
- Do not auto-save ordinary conversation into long-term memory.
- Similar same-domain memory should update the original card instead of duplicating.
- Cross-domain merge is off by default.

Web search:

- Default off.
- Explicit trigger only.
- Search results are temporary prompt context.
- Answer should indicate whether sources were cross-checked.
- Search results are not saved unless user says `记住这个`.

## 11. Chinese Voice Commands

Command parser handles app-control and memory commands:

- `开始对话` / `开始聊天`
- `停止对话` / `结束对话`
- `暂停`
- `继续`
- `记住这个`
- `不要记住`
- `忘掉这个`
- `搜索记忆`
- `读一下记忆`
- `打开设置`
- `切换到蓝牙耳机`
- `使用手机麦克风`

Workflow router handles learning commands:

- `总结本轮`
- `继续上次`
- `生成学习笔记`
- `生成问题树`
- `生成行业地图`
- `生成决策备忘录`
- `生成行动计划`
- `生成周复盘`
- `整理成文章草稿`
- `导出成果`

Command-only utterances should not be treated as ordinary LLM chat.

## 12. Privacy Requirements

Baseline:

- Local-first storage.
- `MOCK_MODE=true` by default.
- No external API calls in automated tests.
- API keys must not appear in logs, exports, or errors.
- API keys must be stored in SecretStore, not ordinary DataStore plaintext.
- Long-term memory is user-confirmed.
- Every memory can be edited, deleted, archived, exported.
- Users can clear all local data.

Provider exposure:

- STT may receive audio unless local STT is used.
- LLM may receive current question plus compact summary/memory/web snippets.
- TTS may receive assistant response text. Android system TTS uses the device speech engine; local Piper stays on device but is prototype-only unless separately licensed.
- Embedding may receive memory text unless local embedding is used.
- Web Search receives explicit search queries only.

Data minimization:

- Do not send full history by default.
- Do not send full memory database.
- Do not store raw audio beyond user-visible/session-scoped needs unless explicitly added later.

## 13. Test Requirements

Required coverage:

- `MOCK_MODE=true` does not call external APIs.
- DeepSeek-style OpenAI-compatible LLM settings validate.
- LLM self-test distinguishes Mock mode from real OpenAI-compatible API success/failure and redacts secrets in reports.
- Web Search self-test distinguishes Mock mode from real provider success/failure, reports source/cross-check status, and redacts secrets in reports.
- Release readiness report distinguishes Beta blockers from commercial-release blockers.
- License readiness distinguishes local Pro unlocking from formal commercial authorization: `LocalBetaCode` may unlock beta Pro limits, but only production purchase or signed-license sources can satisfy the production payment/license item.
- Signed license activation verifies an offline `AEM-LICENSE-v1.<payload>.<signature>` token with the configured public key, never stores raw tokens, and records `SignedLicense` only after signature, product, tier, license id, and validity-window checks pass.
- Offline license tooling must generate P-256 keypairs, issue signed Pro tokens, verify tokens with the public key, keep generated private keys/tokens out of git, and provide a safe Beta license handoff script that refuses repository outputs and direct personal identifiers in tester labels.
- Build readiness distinguishes debug, unsigned release, and signed release candidate builds. Debug APKs and unsigned release builds must remain blocked for formal commercial release.
- Store compliance readiness is a structured release gate covering privacy disclosure, data export/delete, key storage, permission declarations, Provider data disclosure, TTS/model licensing, payment terms, listing assets, and support/incident process.
- Real-phone Beta script records step-level pass/fail events and includes them in diagnostics/problem reports.
- Local crash reporter stores recent uncaught exceptions on device, records app version metadata, supports user-initiated export, reports current-version crash counts, blocks Beta readiness when the current build has crashes, and redacts common API key/token patterns.
- Commercial-validation signals are stored as local beta events and exported only through user-initiated reports.
- Conversation workflow router recognizes summary/artifact commands.
- `记住这个` only generates preview before confirmation.
- Memory confirmation writes or updates the correct card.
- Same-domain similar memory updates original.
- Different domains do not cross-call memory by default.
- `继续上次` uses latest summary.
- Artifact generation creates study notes, question trees, decision memos, action plans.
- Artifact edit/copy/export works.
- Free artifact export includes the Free footer, while Pro artifact export does not.
- First-loop completion report correctly identifies the next missing step across domain, conversation, summary, memory, artifact, export, and continue-last.
- Web search stays temporary.
- API keys are redacted.
- Clear-local-data clears sessions, memories, artifacts, and RAG events.
- Bluetooth fallback copy is clear when no communication headset is available.

## 14. Build / Validation Commands

Windows workspace commands:

```powershell
$env:JAVA_HOME='D:\androidstudio\jbr'
$env:Path="$env:JAVA_HOME\bin;$env:Path"
.\gradlew.bat "-Dorg.gradle.jvmargs=-Xmx512m -XX:MaxMetaspaceSize=256m -XX:+UseSerialGC -Xss512k -Xshare:off -Dfile.encoding=GBK" "-Dfile.encoding=GBK" "-Dkotlin.compiler.execution.strategy=in-process" testDebugUnitTest --no-daemon --max-workers=1
.\tools\license\test_license_tool.ps1
.\tools\android\test_raw_db_backup_to_json.ps1
.\gradlew.bat "-Dorg.gradle.jvmargs=-Xmx512m -XX:MaxMetaspaceSize=256m -XX:+UseSerialGC -Xss512k -Xshare:off -Dfile.encoding=GBK" "-Dfile.encoding=GBK" "-Dkotlin.compiler.execution.strategy=in-process" assembleDebug --no-daemon --max-workers=1
```

Signed release candidates must be built only with local environment variables or Gradle properties, never committed secrets:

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

Unsigned pipeline validation must be explicit:

```powershell
.\tools\release\build_release_candidate.ps1 -AllowUnsigned -SkipTests
```

Dirty worktree release builds are refused by default. Internal validation from dirty source must pass `-AllowDirty`, and resulting handoff packages must pass `-AllowDirtySource`.

Beta distribution handoff must also be explicit and must include a manifest and tester script:

```powershell
.\tools\release\package_beta_distribution.ps1 -TesterCohort "first-10-testers"
```

Beta Pro license handoff must use non-sensitive tester labels and repository-external output:

```powershell
.\tools\release\issue_beta_license.ps1 -SecretsDir "D:\secure\aiearbudmemory-release" -Subject "beta-001" -ValidDays 365
```

Beta distributions and withdrawals must be recorded in a repository-external non-sensitive ledger:

```powershell
.\tools\release\update_beta_release_ledger.ps1 `
  -LedgerDir "D:\secure\aiearbudmemory-release\ledger" `
  -TesterLabel "beta-001" `
  -DistributionManifestPath "D:\path\to\distribution_manifest.txt" `
  -LicenseManifestPath "D:\secure\aiearbudmemory-release\issued-licenses\aem-pro-beta-001.manifest.txt"
```

External tester packages must pass the mechanical Beta release audit before distribution:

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

Default tester handoff requires a signed release build, configured license public key, `tests_run=True`, a clean release build source, a clean current worktree, and a current git commit that matches the release-candidate report. Release reports, distribution manifests, the external beta ledger, phone preflight reports, and phone verification reports must carry APK version metadata. `prepare_beta_release.ps1` must update the external beta ledger before final audit when `-LedgerDir` and `-TesterLabel` are supplied; `-LicenseManifestPath` attaches the issued tester license manifest when available. The first signed Beta line must use Android `versionName=0.1.0-beta.1` and `versionCode=2` or newer so phone verification reports cannot be confused with the earlier `0.1.0-phase-a` demo install. Signed builds created with `-SkipTests` require explicit internal-validation acknowledgement:

```powershell
.\tools\release\package_beta_distribution.ps1 -AllowUntested -TesterCohort "internal-signed-smoke"
```

Dirty-source or commit-mismatch handoff packages require explicit internal-validation acknowledgement:

```powershell
.\tools\release\package_beta_distribution.ps1 -AllowDirtySource -TesterCohort "internal-source-smoke"
```

Unsigned handoff packages are allowed only for internal pipeline validation:

```powershell
.\tools\release\package_beta_distribution.ps1 -AllowUnsigned -TesterCohort "internal-pipeline"
```

Store review drafts must be generated as review material, not final legal approval:

```powershell
.\tools\release\generate_store_review_pack.ps1 `
  -SupportEmail "beta-support@example.com" `
  -PrivacyUrl "https://example.com/privacy" `
  -WebsiteUrl "https://example.com/aiearbudmemory"
```

The generated pack must include review drafts for permissions, commercial
terms, data safety, store listing, support/incident process, release evidence,
warnings, and manifest metadata. Final payment/refund policy, legal review,
support ownership, and store-submission approval remain separate blockers.

Debug APK:

```text
app/build/outputs/apk/debug/app-debug.apk
```

Install:

```powershell
.\tools\android\install_debug_apk.ps1
```

Debug phone preflight:

```powershell
.\tools\android\install_debug_apk.ps1 -CheckOnly
```

The debug installer must not silently replace a same-package app signed by a
different key. If ADB reports `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, it must
explain the signature mismatch, leave phone data untouched, and require an
explicit migration flag. `-AllowKeepDataUninstall` may use Android's keep-data
uninstall path for local test migrations; `-AllowDataLossUninstall` may delete
old app-local data and must be reserved for disposable test data.

Install a signed Beta candidate:

```powershell
.\tools\android\install_signed_beta_apk.ps1 `
  -DistributionManifestPath "D:\path\to\distribution_manifest.txt" `
  -CheckOnly
```

The signed Beta installer must verify release signing, configured license public
key, tests_run, `SIGNED_BETA_CANDIDATE`, APK SHA256, and expected APK version
metadata before installing. It
must support `-CheckOnly` without installing or uninstalling and must write a
phone preflight report to
`app\build\outputs\beta_phone_preflight\<timestamp>\install_preflight_report.txt`
by default. It must not uninstall a mismatched debug build unless
`-AllowKeepDataUninstall` or `-AllowDataLossUninstall` is explicitly passed.
`-AllowKeepDataUninstall` uses Android's keep-data uninstall path;
`-AllowDataLossUninstall` deletes old app-local data. Any uninstall-based
migration while an old package is present must require a non-empty
`-BackupEvidencePath` file unless `-SkipBackupEvidenceCheck` is explicitly
passed. The installer must record backup evidence path, bytes, and SHA256; if
the evidence file is JSON, it must validate the expected AiEarbudMemory local
backup arrays before accepting it.

Backup evidence collection:

```powershell
.\tools\android\collect_backup_evidence.ps1
```

The collection helper must use ADB `run-as` only for read-only access to the old
debuggable app's `files/exports/aiearbudmemory-export-*.json` files. It must
not install, uninstall, delete, or mutate phone data. If `run-as` is unavailable
or no JSON export exists, it must write a report and instruct the tester to
export/copy the JSON manually. When `run-as` is available but no JSON export
exists, it may collect a raw Room database `.tar` backup from the old app's
`databases` directory as migration evidence; the report must clearly mark that
this is not a user-facing JSON import. A desktop conversion helper must be able
to read that raw `.tar` backup, open the Room SQLite database in a temporary
directory, and produce a JSON fallback containing the same backup arrays as the
in-app export while omitting provider configs and embedding vectors.

Post-install verification:

```powershell
.\tools\android\verify_signed_beta_install.ps1 `
  -DistributionManifestPath "D:\path\to\distribution_manifest.txt"
```

The verification helper must read the installed package path, compare the
installed `base.apk` SHA256 with the distribution manifest when Android allows
it, compare installed versionName/versionCode with the distribution manifest,
record package version/signing metadata, optionally launch `MainActivity`, and
write a phone verification report. It must not install, uninstall, clear app
data, or mutate user data. The signed Beta installer must run this verification
automatically after a successful real install unless the operator explicitly
passes `-SkipPostInstallVerify`; `-CheckOnly` must remain non-mutating and must
not run post-install verification.
