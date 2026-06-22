# AiEarbudMemory Privacy Notes

## Privacy Position

AiEarbudMemory is local-first. The core product value is that users can build a personal learning memory workspace without automatically sending all history to a cloud service.

Default rules:

- `MOCK_MODE=true` by default.
- Sessions are stored locally.
- Long-term memory is not auto-created.
- `记住这个` creates a preview first.
- User confirmation is required before writing a Memory Card.
- Web search snippets are temporary unless explicitly saved.
- Export must exclude provider secrets.

## Data Stored Locally

Room database:

- domains
- sessions
- turns
- memory cards
- FTS indexes
- embeddings
- RAG events
- session summaries
- open questions
- output artifacts
- beta events for local product testing metrics

Settings storage:

- mock mode
- provider base URLs
- provider model names
- prompt preset
- custom system prompt
- web search settings

Secret storage:

- provider API keys
- Android production builds use a Keystore-backed local SecretStore.
- Unit tests use an in-memory SecretStore so tests do not depend on AndroidKeyStore.
- Legacy plaintext DataStore API keys are migrated into SecretStore markers when settings are read.

Commercial hardening requirement:

- Provider secrets must stay in Android Keystore-backed encrypted storage or an equivalent platform-safe wrapper.
- Secrets must be redacted from logs, errors, exports, and diagnostics.
- Diagnostics export must be user-initiated and must redact common API key, bearer token, authorization, and `sk-...` patterns.

Beta testing metrics:

- `beta_events` are stored locally to help diagnose where the test loop stalls.
- Events record workflow names, timestamps, domain/session references, and short metadata such as artifact type or voice capture status.
- Events must not store raw audio, provider secrets, full prompts, full transcripts, or full assistant replies.
- Commercial-validation signals such as Pro buy-once interest or Plus cloud-sync interest are stored only as local `beta_events`.
- There is no external analytics service in the current beta path.

## Data That May Leave The Device

Only when the relevant feature is configured and used:

- STT provider may receive audio.
- LLM provider may receive current question plus compact session/memory/web context.
- TTS provider may receive assistant reply text.
- Embedding provider may receive selected memory text.
- Web search provider may receive explicit search query and extracted keywords.

Local routes reduce exposure:

- local SenseVoice STT keeps speech transcription on device.
- local BGE embedding keeps memory vectors on device.
- Android system TTS uses the user's installed/default device speech engine and avoids bundling the prototype voice in the default route.
- local Piper TTS keeps speech synthesis on device, but the bundled Xiao Ya voice is prototype-only and must be replaced or separately licensed before commercial release if selected for distribution.

## Data That Must Not Leave By Default

- full local conversation history
- full memory database
- archived memories
- deleted records
- API keys
- authorization headers
- raw database exports
- unrelated local files

## Memory Privacy Rules

Memory is powerful but sensitive, so product behavior must be conservative.

Required behavior:

- no automatic long-term memory from ordinary conversation
- preview before memory write
- show target domain
- show new-vs-update decision
- show merge reason
- show keywords/topics/entities
- show source turns
- allow edit before save
- allow delete/archive/export later

Current-domain Markdown bundle export:

- is manually triggered by the user
- includes only the active domain's memories, summaries, open questions, and output artifacts
- redacts common API key, token, bearer, authorization, and `sk-...` secret patterns
- is written to local app exports storage
- is not cloud sync, automatic publishing, or external sharing

Obsidian-style Markdown folder export:

- is manually triggered by the user
- writes `index.md` plus split Markdown files for memories, summaries, questions, and artifacts
- uses the same active-domain scope and redaction rules as the single-file bundle
- can write inside local app exports storage or into a user-selected Android folder/vault through Open Document Tree
- does not scan the selected folder or import existing vault content

Obsidian ZIP share:

- is manually triggered by the user
- packages the same active-domain Markdown files into a local ZIP
- opens Android's system share sheet through FileProvider
- sends the ZIP only to the target selected by the user

Obsidian ZIP document save:

- is manually triggered by the user
- writes the same active-domain ZIP to an Android document URI selected by the user
- does not grant the app broad filesystem access or scan external folders

Notion artifact export:

- is manually triggered by the user from an output artifact
- sends the selected artifact content, artifact metadata, and the configured parent page ID to Notion
- uses the user's own Notion integration token, stored through SecretStore
- does not sync the full local database or automatically publish future artifacts

Material document import:

- is manually triggered by the user through Android's document picker
- reads only the selected document URI, not broad external storage
- locally extracts readable text from TXT, Markdown, HTML, selectable-text PDF, DOCX, PPTX, and XLSX files before storage
- stores imported text as a current-domain `source` memory card for future retrieval
- can generate a `source_summary` artifact and open questions from the imported text
- may send imported text to the configured Embedding provider for indexing when MOCK_MODE is off and a non-local embedding route is enabled
- may send imported text to the configured LLM provider when the user generates an LLM-enhanced source summary with MOCK_MODE off; local fallback generation does not call the LLM

Local JSON backup import:

- is manually triggered by the user through Android's system file picker
- reads only the selected JSON document URI, not broad external storage
- restores local records by stable id without clearing unrelated local data
- rebuilds memory and turn FTS indexes so restored data is searchable
- does not import provider API keys, Notion tokens, license private keys, or embedding vectors

RAG usage:

- retrieve top-k relevant memory only
- prefer current domain
- do not inject the whole memory database
- log selected memory IDs locally in `rag_events`
- show used memory snippets in the UI

Weekly review generation:

- uses the active domain's recent summaries, open questions, related memories, and existing artifacts
- creates a local `weekly_review` output artifact
- may send the review context to the configured LLM when MOCK_MODE is off
- sends local artifact options such as depth, purpose, risk/counterargument, and next-action preferences as prompt instructions when generating artifacts
- falls back to a local structured Markdown template when LLM output is unavailable or too weak
- does not publish, sync, or schedule reviews automatically in the local beta build

## Web Search Privacy Rules

Web search is explicit and temporary.

Rules:

- ordinary conversation does not auto-search
- phrases such as `查一下`, `搜索一下`, `最新` may trigger search
- search results are prompt context only
- results are not saved to long-term memory unless user says `记住这个`
- answers should indicate when sources were not sufficiently cross-checked
- search provider errors must redact keys/tokens

## Provider Transparency

Settings and privacy screens must tell the user:

- which STT route is active
- which LLM endpoint/model is active
- which TTS route is active
- which embedding route is active
- whether web search is enabled
- whether mock mode is enabled
- which prompt preset/custom prompt is active

User-facing explanation should avoid internal-only terms where possible.

Current in-app disclosure panel:

- shows local asset counts for sessions, memory, summaries, and artifacts
- explains when STT, LLM, TTS, Embedding, and Web Search data may leave the device
- states that long-term memory requires explicit user confirmation
- states that web search snippets are temporary unless explicitly saved
- provides manual local data export, diagnostics export, and beta problem report export
- provides local data clearing with a confirmation step
- states that Free/Pro does not lock existing local data

## Local Crash Reports

- Crash reports are captured locally through an app-level uncaught-exception handler.
- Crash reports stay on device under app private storage unless the user manually exports them.
- Crash summaries include version metadata and current-version crash counts so testers can decide whether a specific build should continue Beta testing.
- Crash exports redact common API key, bearer token, `sk-...`, and `tvly-...` patterns.
- Crash reports are for beta debugging, not external analytics.
- Formal commercial release still requires a separate crash-free metric and incident review process if external telemetry is introduced.

## Export And Deletion

Users must be able to:

- export local non-secret data
- export a redacted beta problem report with triage hints, recent turns, audio/provider/RAG state, and reproduction prompts
- export artifacts as Markdown
- export memories/session assets as JSON or Markdown where supported
- delete a memory card
- archive a memory card
- clear local data
- inspect what was generated from which source session/memory

Export must not include:

- API keys
- bearer tokens
- authorization headers
- raw crash logs containing secrets

## Commercial Model Privacy Boundaries

Free/Pro:

- local-first core experience
- no account required for local use
- no subscription required to access local data
- signed license tokens should contain only license metadata such as license id, subject label, tier, product, issue/effective/expiry times; avoid direct personal contact or payment data
- signed license private keys must never be stored in the app, diagnostics, exports, or repository
- the offline license tool should use non-sensitive subject labels such as internal customer ids rather than phone numbers, email addresses, or payment references
- beta release ledgers should stay outside the repository and record only non-sensitive tester labels, cohorts, APK hashes, license ids, token hashes, and distribution/withdrawal events; they must not store raw license tokens, private keys, API keys, emails, phone numbers, payment references, or full support conversations
- beta release audit should verify only non-sensitive release metadata, APK hashes, store review file presence, and ledger metadata; it must not inspect raw license token contents or provider secrets

Store compliance:

- The app may show a structured store/legal checklist for release readiness.
- Checklist "ready" items mean product support exists, not that legal counsel or app-store review has approved the claim.
- Permission declarations, provider data disclosure, TTS/model licensing, payment terms, listing assets, and support/incident process require human review before commercial launch.
- The store review pack generator creates draft permission, commercial-terms, data-safety, listing, support/incident, and release-evidence files for human review; it is not final legal approval, final payment/refund policy, or a completed app-store submission.

Plus later:

- cloud sync and backup must be opt-in
- synced data should be encrypted in transit and at rest
- canceling subscription must not lock local data
- cloud deletion/export must be documented before launch

## Test Privacy Requirements

Automated tests must cover:

- default mock mode avoids external APIs
- API key redaction
- export excludes secrets
- delete-all-data clears local content
- memory preview before write
- web search not saved as memory
- domain-scoped RAG does not leak unrelated memories

Manual QA must cover:

- provider status clarity
- microphone foreground notification
- Bluetooth fallback wording
- privacy/export screen comprehension
