# AiEarbudMemory Architecture

## Overview

AiEarbudMemory is an app-first Android architecture for long-term domain learning. Bluetooth earbuds are an input route; the durable product value is the local learning asset system.

The architecture separates five concepts that should not be collapsed:

- `Session`: complete raw conversation log.
- `SessionSummary`: compact continuity context.
- `MemoryCard`: user-confirmed long-term RAG asset.
- `OpenQuestion`: follow-up learning entry.
- `OutputArtifact`: readable/editable/exportable result.

```text
Input
  -> Session
  -> SessionSummary
  -> MemoryPreview -> MemoryCard
  -> OpenQuestion
  -> OutputArtifact
```

## Runtime Layers

```text
Compose UI
  MainViewModel
    ConversationRepository
      ConversationIntentRouter
      VoiceCommandParser
      RagRetriever
      MemoryRepository
      Provider adapters
      Room DAOs
    VoiceSessionController
    SettingsRepository
    LocalDataExporter
```

## Component Responsibilities

### UI Layer

The UI must present product concepts, not internal implementation details.

Home:

- current domain
- continue last session
- start new learning
- start voice/text learning
- recent artifacts
- today’s open questions

Conversation:

- current turns
- used memory/web snippets
- summarize/generate-artifact actions
- memory preview confirmation

Library:

- memories
- summaries
- open questions
- artifacts
- local output-template selector
- local artifact generation options for depth, purpose, risk/counterargument, and next actions
- artifact detail/edit/copy/export
- material document import for TXT, Markdown, HTML, selectable-text PDF, DOCX, PPTX, and XLSX into current-domain `source` memory cards
- material study planning from `source` memory into `source_summary` artifacts and open questions, using configured LLM when available and local-rule fallback otherwise
- current-domain Markdown bundle export for external knowledge-system handoff
- current-domain Obsidian-style Markdown folder export
- current-domain Obsidian ZIP share through Android FileProvider and the system share sheet
- current-domain Obsidian ZIP save through Android Create Document and ContentResolver
- current-domain Obsidian folder tree save through Android Open Document Tree and DocumentsContract
- manual Notion artifact export through a separate external export setting and Notion page-create API
- current-domain weekly review artifact generation

Settings:

- provider configuration
- prompt presets
- web search
- privacy/export
- advanced diagnostics

### Conversation Repository

Owns:

- session creation
- turn persistence
- deterministic app command handling
- learning workflow intent handling
- LLM prompt assembly
- session summary generation
- output artifact generation
- memory preview generation
- memory confirmation

The repository must never auto-write long-term memory from normal chat. Memory write requires a preview and confirmation.

### ConversationIntentRouter

Routes learning workflow utterances before ordinary LLM chat:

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

Design constraints:

- deterministic first
- local and testable
- does not consume `记住/保存` commands, which remain in `VoiceCommandParser`
- future optional LLM intent classification can be added behind this layer

### VoiceCommandParser

Handles app-control and memory commands:

- start/stop/pause/resume listening
- remember/reject memory
- recall/search/read memory
- open settings
- select Bluetooth/phone route

Command-only utterances should not be sent as ordinary chat.

### MemoryRepository

Owns:

- memory creation
- memory update/merge
- FTS indexing
- optional embedding indexing
- pinned/archive/delete
- hybrid search

Same-domain similar memory should update the original card when possible. Cross-domain merge is disabled by default.

### RagRetriever

Retrieves compact context:

1. current domain filter
2. FTS search
3. optional embedding search
4. ranking merge
5. top-k snippets
6. `rag_events` logging

It should never inject the entire memory database.

### Provider Layer

Providers:

- `SttProvider`
- `LlmProvider`
- `InterruptibleTtsProvider`
- `EmbeddingProvider`
- `WebSearchProvider`

Every provider category needs deterministic mock behavior. With `MOCK_MODE=true`, tests and fresh installs must avoid external API calls.

LLM is OpenAI-compatible:

- configurable base URL
- configurable API key
- configurable model
- chat completions shape suitable for DeepSeek-style APIs

Local routes:

- STT: SenseVoice int8
- Embedding: BGE-small-zh-v1.5
- TTS: Android system TTS by default; Piper remains an explicitly labeled prototype route

Commercial note:

- Prototype-only Piper TTS assets must be replaced or licensed before release if that route is shipped. The default commercial beta route uses Android system TTS to avoid bundling the prototype voice.

### SettingsRepository

Stores runtime settings in DataStore:

- mock mode
- provider URLs/keys/models
- web search provider
- prompt preset
- custom system prompt

Prompt assembly priority:

```text
Safety/privacy constraints
> product behavior constraints
> prompt preset
> custom user prompt
> domain/session/memory/web context
> user message
```

### Audio Layer

Owns:

- foreground voice session
- permission diagnostics
- recorder state
- Android communication audio mode
- communication device selection
- Bluetooth route preference
- phone microphone fallback
- TTS interruption

User-facing copy should avoid raw terms such as `Bluetooth SCO`. The UI should say:

- "当前正在用蓝牙耳机说话"
- "当前正在用手机麦克风"
- "当前耳机只能播放，已切换到手机麦克风"

## Data Boundaries

Local Room database:

- safe to export, excluding secrets
- contains user content and memory
- should be clearable by user

DataStore:

- provider settings

SecretStore:

- provider API keys
- production Android path uses Keystore-backed encryption plus local encrypted payload storage
- tests use an in-memory SecretStore
- legacy plaintext DataStore keys migrate to SecretStore markers

External providers:

- receive only the minimum data needed for the selected operation
- never receive API keys in logs
- web search receives explicit search query only

## Business Architecture Boundaries

Free:

- local trial and limited assets

Pro:

- unlock local scale
- no recurring model-cost promise
- local Beta activation unlocks Pro limits but is not a production commerce proof

Plus:

- cloud sync/backup/templates/search aggregation/reviews
- optional add-on
- must not lock local data

The code architecture should keep Pro local features independent from Plus cloud services.
The license state should keep `tier` separate from `activationSource`: `tier=Pro` controls local feature limits, while production readiness is satisfied only by commercial sources such as app-store purchase validation or signed licenses. Offline signed licenses use an app-configured public key only; private signing keys must stay outside the app and repository.
The build channel should also be explicit: `AppBuildInfo` separates debug, unsigned release, and signed release-candidate builds. Release signing credentials must come from local environment variables or Gradle properties, not source control.
Release signing and offline-license key material should be bootstrapped outside the repository with `tools/release/bootstrap_release_secrets.ps1`; generated keystores, private keys, license tokens, and local environment files are local operational assets, not source artifacts.
Beta release preparation may load the repository-external `release.env.ps1` through `tools/release/prepare_beta_release.ps1 -ReleaseSecretsDir` or `-ReleaseEnvFile`; the preparation path must refuse release environment files inside the repository.
Beta Pro license handoff should use `tools/release/issue_beta_license.ps1`, which signs a per-tester token with the repository-external private key, verifies it with the matching public key, writes a token manifest and activation handout outside the repository, and rejects direct personal identifiers in license subjects.
Release packaging should use `tools/release/build_release_candidate.ps1` so signed-build requirements, license public-key requirements, tests, clean-source checks, APK selection, and release-candidate reporting stay in one auditable path. Unsigned release APKs are allowed only through the script's explicit `-AllowUnsigned` validation mode and remain blocked for commercial readiness.
Beta handoff should then use `tools/release/package_beta_distribution.ps1`, which records APK SHA256, size, current git commit, release build git commit, release report path, signing state, license public-key state, test state, source cleanliness, and the tester validation script. Unsigned handoff packages require an explicit validation flag and are labelled as pipeline-validation only; signed builds that skipped tests, came from dirty source, or no longer match the current commit require explicit internal-validation flags and are not labelled as tester-ready beta candidates.
Beta distribution operations should be recorded outside the repository with `tools/release/update_beta_release_ledger.ps1`; the ledger stores non-sensitive tester labels, cohort, APK SHA256, release/handoff commits, test state, license id, token hash, and withdrawal/note events without raw tokens, private keys, provider secrets, or direct personal identifiers.
Before external tester distribution, `tools/release/audit_beta_release.ps1` should verify release report, distribution manifest, APK hash/size, signed/tested/clean-source status, store review pack files, and optional ledger entries. Audit warnings still require human review; audit failures block distribution.
Crash reporting is local-first for Beta: reports stay on device, summaries are versioned, and current-version crashes block Beta readiness; formal commercial release still needs a production crash-free metric source if telemetry is introduced.
Store compliance is a separate release gate: product-covered privacy/export/key-storage items can pass, but permission declarations, provider data disclosure, TTS/model licensing, payment terms, listing assets, and support/incident process stay blocked until human legal/store review is complete.
Store review material should be generated with `tools/release/generate_store_review_pack.ps1`; the pack contains permission disclosure, commercial terms, data safety, store listing, support/incident, release evidence, and warning drafts for human review, but does not replace final legal, payment, refund, or store-submission approval.

## Failure Boundaries

- STT failure: preserve session, allow text fallback.
- LLM failure: preserve user turn, allow retry.
- TTS failure: show text, continue session.
- Embedding failure: use FTS.
- Web search failure: answer with clear search error; do not fabricate live facts.
- Bluetooth route failure: fall back to phone microphone and show user-friendly reason.
- Artifact generation failure: no partial artifact unless explicitly marked draft/error.
- Memory extraction failure: use fallback preview, still require confirmation.

## Validation Strategy

Must validate:

- default tests do not use network
- workflow router behavior
- memory preview before write
- same-domain memory merge
- cross-domain RAG isolation
- artifact generation/edit/export
- prompt preset persistence
- API key redaction
- local data deletion
- Bluetooth fallback messaging
