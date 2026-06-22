# AiEarbudMemory Commercial Product Roadmap

## 1. Product Thesis

AiEarbudMemory should not compete as a hardware AI-earbud company in the first phase. It should be an Android app that lets users use ordinary Bluetooth earbuds or the phone microphone as an AI learning input, then converts conversations into long-term local learning assets.

Core value:

- Start a learning conversation quickly.
- Continue a domain from last time.
- Let the user decide what becomes long-term memory.
- Generate useful artifacts: notes, question trees, decision memos, action plans.
- Export data without lock-in.
- Let users bring their own AI providers.

## 2. Commercial Model

### Free

- Bluetooth/phone microphone input.
- Trial mode and local model route.
- One domain.
- Limited long-term memory cards.
- Limited output artifacts.
- Manual Markdown export.

Purpose: reduce trial friction and prove the first learning loop.

### Pro One-Time Purchase

- Unlimited local domains, memories, sessions, and artifacts.
- BYO LLM/STT/TTS/Embedding API.
- Local STT/Embedding/TTS route.
- Markdown and JSON export.
- Local privacy/export tools.

Purpose: monetize users who want a durable local personal tool without subscription pressure.

### Plus Subscription Later

- Cloud sync.
- Encrypted backup.
- Web search aggregation.
- Remote template/prompt packs. Current status: local built-in output template selector implemented for study note, question tree, weekly review, industry map, decision memo, action plan, and article draft. Local template parameters for depth, purpose, risk/counterargument, and next actions are implemented; remote packs remain future Plus work.
- Weekly/monthly review automation. Current status: manual current-domain weekly review generation is implemented locally; scheduling, monthly review, and Plus automation remain future work.
- Multi-device sync.

Purpose: charge only for continuing services, not for local core features.

## 3. Product Flow

```text
Input
-> Session
-> Session Summary
-> Memory Preview
-> Confirmed Memory Card
-> Open Questions
-> Output Artifact
-> Export / Reuse / Continue
```

Rules:

- Sessions are complete logs.
- Session summaries support continuity.
- Memory cards are durable RAG assets.
- Open questions drive the next learning session.
- Output artifacts are user-facing deliverables.
- Web search snippets stay temporary unless saved by the user.

## 4. Phase Plan

### Phase 0: Commercial Positioning And UX Cleanup, 1 week

Goal: make the product explainable to a new user.

Deliverables:

- Update README, SPEC, ARCHITECTURE, PRIVACY_NOTES, ROADMAP.
- Home screen focused on current domain, continue, start learning, recent outputs, open questions. Status: workspace overview and first-output next-step hint implemented.
- First-loop home guide for domain setup, first conversation, summary, and first artifact. Status: upgraded into a "10-minute first output" beta script with a tested active-domain state machine, progress, acceptance checks, a stage-aware primary action, Library/Artifact placement, and direct open/export actions after artifact generation.
- First-loop completion report. Status: implemented on Home and exported in diagnostics/problem reports; it checks home goal selection, domain, conversation, summary, memory confirmation, artifact, export, and continue-last.
- Library overview for domain-scoped memories, summaries, questions, and artifacts. Status: implemented.
- Conversation screen as learning-session workspace with domain context, turn counts, evidence, memory preview action, and artifact actions. Status: implemented.
- Domain dashboard with learning goal, main question, progress hint, next action, asset map, question tree, open questions, key memories, and recent artifacts. Status: implemented.
- Memory detail/product view with type, usage hint, confidence, keyword/topic/entity/source metadata, continue-from-memory prompt, pin/edit actions, and deletion confirmation. Status: implemented.
- Artifact detail/product view with type/status/source metadata, edit/copy/export, export status, continue-from-artifact prompt, and delete confirmation. Status: implemented.
- Move diagnostics into advanced settings. Status: implemented for setup checklist, voice diagnostics, audio device selector, and diagnostics export.
- Remove engineering-first copy from the main path. Status: Home now shows a lightweight voice card only during active voice sessions or processing.
- Quick setup presets for the recommended beta route. Status: implemented for DeepSeek/OpenAI-compatible LLM, local STT, local Embedding, Android system TTS, research prompt, and DuckDuckGo search without a search API key.
- Document Free/Pro/Plus boundaries.

Exit criteria:

- New users can understand what to do without knowing RAG, FTS, SCO, or Embedding.
- Home has clear primary actions.
- Bluetooth is described as an input route, not as a hard dependency.

### Phase 1: Conversation-Driven MVP, 2-3 weeks

Goal: users can complete the core workflow through natural commands.

Deliverables:

- ConversationIntentRouter.
- Commands:
  - `记住这个`
  - `总结本轮`
  - `继续上次`
  - `生成学习笔记`
  - `生成问题树`
  - `生成决策备忘录`
  - `生成行动计划`
  - `导出成果`. Status: active-domain latest artifact export implemented for text and voice workflow routes.
- Enhanced memory preview.
- Output artifact detail page.
- Edit/copy/export Markdown.
- Home-level latest artifact export after the first output exists. Status: implemented.
- Prompt presets.

Exit criteria:

- After 10 learning turns, a user can summarize, save memory, generate an artifact, and export it.
- Long-term memory is written only after confirmation.
- Generated artifacts can be found in Library and domain context.

### Phase 2: Domain Learning Loop, 3-4 weeks

Goal: make repeated learning in one field feel continuous.

Deliverables:

- Stronger domain detail page.
- Current main question.
- Open question continuation with in-progress, resolved, reopen, and archive states. Status: implemented.
- Domain question tree.
- Domain-level search across memories, summaries, open questions, and output artifacts. Status: implemented.
- Continue-last using latest summary, active open questions, and top-k related memory, with visible evidence in the conversation screen. Status: implemented.
- Domain-scoped retrieval QA with unit coverage and diagnostics for retrieval scope, hit titles/domains, and cross-domain warnings. Status: implemented.

Exit criteria:

- Users can resume the same domain after days.
- Different domains do not leak memory into each other by default.
- Domain page shows what has been accumulated and what to do next.

### Phase 3: Commercial Beta, 4-6 weeks

Goal: test whether users will pay for Pro.

Deliverables:

- Free/Pro limits with Settings entitlement panel, usage counts, limit warnings, Pro unlocks, explicit no-model-credit/no-cloud-sync language, and local commercial-validation buttons for Pro/Plus interest. Status: implemented.
- Local license state. Status: beta scaffold implemented and now tracks activation source (`LocalBetaCode`, production purchase, signed license, or unknown) separately from the local Pro tier.
- Pro activation code or store purchase path. Status: local beta activation implemented; Beta codes unlock local limits but are explicitly blocked from formal commercial-release readiness. Offline signed license validation is implemented behind a configured `AEM_LICENSE_PUBLIC_KEY_BASE64` public key and records `SignedLicense`; `tools/license/LicenseTool.java` can generate keypairs, issue signed Pro tokens, and verify tokens, while `tools/release/issue_beta_license.ps1` provides a safer per-tester Beta/Pro license handoff that rejects repository outputs and direct personal identifiers. Production app-store payment is not implemented.
- Export limits/watermark policy for Free. Status: hard local limits plus backup/export path implemented; Free artifact Markdown exports include a short product footer, while Pro exports are clean.
- Privacy disclosure page with local storage, outbound provider conditions, memory confirmation, temporary web search context, export, diagnostics, and local clearing controls. Status: implemented; release legal review still needed.
- Provider API key hardening. Status: implemented with a local SecretStore, Android Keystore-backed production storage, in-memory test storage, and migration from legacy plaintext DataStore keys.
- Provider configuration success validation. Status: LLM and Web Search self-tests implemented in Settings; each saves the draft route, tests the same provider path used by conversations, records beta events, and includes the result in diagnostics/problem reports.
- Local error/problem report export. Status: redacted manual diagnostics plus beta problem report implemented; reports include release readiness, first-loop completion, provider, audio, RAG, versioned crash summary, and Beta event state. Local uncaught-exception capture, current-version crash counting, manual crash export, and Beta readiness blocking for current-version crashes are implemented; production crash-free analytics are not implemented.
- Beta readiness checklist/status panel. Status: implemented in Settings; it separates tester-ready flows from commercial-release blockers, blocks real-phone Beta readiness when the app is still a debug/old/unsigned build, shows provider self-test status, gives the next provider/setup action, links directly to the beta problem-report export, includes a structured release hardening checklist for Beta vs commercial release, and includes a real-phone Beta script with signed-beta install verification, migration/restore validation, and one-tap step actions/pass-fail markers.
- Release build/signing and Beta handoff gate. Status: Gradle can read release signing values from `AEM_RELEASE_*` environment variables or Gradle properties; the app exposes build channel/signing readiness, commercial readiness blocks debug or unsigned release builds, the signed Beta line has moved past the old `0.1.0-phase-a` demo identifier to Android `versionName=0.1.0-beta.1` / `versionCode=2`, release reports/distribution manifests/external ledger/phone preflight/phone verification all carry APK version metadata, `tools/release/bootstrap_release_secrets.ps1` creates release keystore and offline-license keys outside the repository, `tools/release/check_release_environment.ps1` performs a non-secret preflight for signing variables, license public key, current release report, distribution manifest, and store review files, `tools/release/prepare_beta_release.ps1` now orchestrates the signed Beta path across build, tester handoff, store-review pack, preflight, optional external ledger update, audit, and run-report generation and can load a repository-external `release.env.ps1` through `-ReleaseSecretsDir` or `-ReleaseEnvFile`, `tools/android/install_signed_beta_apk.ps1` verifies signed report, tests flag, license public-key flag, handoff classification, APK SHA, and expected APK version metadata before installing on a phone, supports non-destructive `-CheckOnly` with a saved phone preflight report, refuses silent debug-to-release signature replacement, and offers explicit keep-data or data-loss uninstall paths gated by machine-checkable backup evidence or an explicit skip flag, `tools/android/collect_backup_evidence.ps1` can read-only collect the latest old-app JSON export through ADB `run-as` when available, fall back to a raw Room database `.tar` when JSON is missing, and produce a backup evidence report, `tools/android/verify_signed_beta_install.ps1` verifies installed package metadata, APK hash and version when accessible, and launch status after phone install, `tools/release/build_release_candidate.ps1` provides a single release-candidate build entrypoint with signed-build checks, license public-key checks, clean-source reporting, optional unit/license tests, and an explicit unsigned pipeline-validation mode, `tools/release/package_beta_distribution.ps1` generates a tester handoff manifest plus real-phone validation script with APK SHA256, unsigned-build safeguards, a default `tests_run=True` gate, and clean git/commit-match gates for external tester packages, `tools/release/update_beta_release_ledger.ps1` records non-sensitive distribution/withdrawal events outside the repository, and `tools/release/audit_beta_release.ps1` performs the final mechanical audit across release report, handoff manifest, store review pack, APK hash, APK version, source state, and optional ledger records.
- Store compliance/legal checklist. Status: implemented as a structured release gate covering privacy disclosure, data export/delete, key storage, permission declarations, provider data disclosure, TTS/model licensing, payment terms, listing assets, and support/incident process. `tools/release/generate_store_review_pack.ps1` now generates draft permission disclosure, commercial terms, data safety, store listing, support/incident, release evidence, and review warning files. Product-covered items can pass, draft listing/support/commercial-terms items can move to review-needed, while final legal/payment/refund/store review items remain commercial blockers.
- Local beta metrics and funnel events. Status: implemented with a Room `beta_events` table, Settings metrics panel, diagnostics/problem-report summaries, real-phone script pass/fail markers, commercial-validation signals, and local JSON export; no external analytics service is used.
- Commercial-use TTS replacement. Status: Android system TTS is now the default commercial beta route; Piper Xiao Ya remains available only as an explicitly labeled prototype route and must still be replaced/licensed if shipped.

Exit criteria:

- Free users can experience one complete loop.
- Pro unlocks local limits.
- No account is required for Pro local use.
- No bundled unlimited model-cost promise.
- Settings clearly marks the build as beta-testable but not commercial-release-ready while production payment/licensing, store/legal review, signed release packaging, and remaining store-hardening work remain; Piper prototype TTS is no longer in the default route, and API keys are no longer stored as ordinary DataStore plaintext.
- Beta reports show where the local loop stalls: goal selection, first output, summary, memory confirmation, artifact export, continue-last, or voice capture.
- Home and problem reports show whether the Free trial loop has fully completed before asking for Pro conversion feedback.

### Phase 4: Plus Subscription Preparation, 6-10 weeks

Goal: add recurring-value services only after retention is proven.

Deliverables:

- Account system.
- Encrypted cloud backup.
- Multi-device sync.
- Remote template library. Status: local built-in template selector and local generation-parameter panel implemented; account-backed remote template updates remain future work.
- Web search aggregation.
- Weekly/monthly review. Status: local manual weekly review artifact implemented; automatic weekly/monthly Plus workflow remains future work.
- Subscription payment.

Exit criteria:

- Pro local features still work without subscription.
- Canceling Plus does not lock local data.
- Cloud features are clearly optional.

### Phase 5: Automation And External Workflows, 10+ weeks

Goal: turn learning assets into repeatable output systems.

Deliverables:

- Automatic weekly reports. Status: manual current-domain weekly review implemented as a local output artifact; automatic scheduling remains future work.
- Industry research templates. Status: first local industry-map template is available; richer research-report templates remain future work.
- Batch material import. Status: TXT, Markdown, HTML, selectable-text PDF, DOCX, PPTX, and XLSX multi-document import is implemented through Android's document picker; imported files become current-domain `source` memory cards with source-format metadata plus FTS/embedding indexing, and source cards can generate an LLM-enhanced `source_summary` artifact plus open questions with local-rule fallback. Scanned PDF OCR, legacy binary Office formats, and web archive parsing remain future work.
- Export to Obsidian/Markdown folder/Notion. Status: current-domain single-file Markdown bundle, Obsidian-style local Markdown folder package, shareable Obsidian ZIP package through Android's system share sheet, saveable ZIP export through Android's Create Document picker, direct user-selected Android folder/vault writing through Open Document Tree, full local JSON backup share/save/import with merge-style restore and FTS rebuild, and manual artifact export to Notion child pages with BYO Notion token are implemented. Rich Notion database mapping and automatic sync remain future work.
- User-defined workflows.
- Optional team space.

Exit criteria:

- Users can produce stable outputs from long-term learning.
- Artifacts can move into external knowledge systems.

## 5. Architecture Conflict Checks

### AI earbud vs no hardware lock-in

Risk: users think they must buy a special headset.

Decision: product language is "make ordinary Bluetooth earbuds an AI entry point." The app is the core product.

### BYO API vs ease of use

Risk: provider setup is too hard.

Decision:

- Keep trial mode on by default; internally this keeps `MOCK_MODE=true` for deterministic tests and fresh installs.
- Keep local STT/TTS/Embedding route.
- Provide DeepSeek/OpenAI-compatible presets.
- Hide advanced settings by default.

### Local-first vs subscription

Risk: subscription has weak justification if the product is local.

Decision:

- Sell local workflow through Pro.
- Sell ongoing services through Plus.
- Do not lock local data behind subscription.

### Memory power vs privacy anxiety

Risk: users fear the app records everything forever.

Decision:

- No automatic long-term memory.
- Preview before saving.
- Show which memory was used.
- Edit/delete/export/clear local data.

### Voice convenience vs Android privacy limits

Risk: always-on audio creates permission, battery, and trust problems.

Decision:

- MVP uses user-started voice sessions only.
- Foreground notification for microphone use.
- Phone microphone fallback.

## 6. Metrics

Product validation:

- First complete learning loop rate.
- Time to first artifact.
- 7-day return to same domain.
- Average domains per active user.
- Average memories per domain.
- Average artifacts per domain.
- Continue-last usage.
- Memory preview confirmation rate.
- Artifact export rate.

Commercial:

- Free to Pro conversion.
- Pro 7-day retention.
- Weekly artifacts per Pro user.
- Plus interest click-through.
- Refund rate.
- API configuration success rate.
- Voice session success rate.

Quality:

- STT success rate.
- LLM request success rate.
- TTS playback success rate.
- Bluetooth route success rate.
- Cross-domain RAG false recall rate.
- Duplicate memory creation rate.
- Crash rate.

## 7. Immediate Execution Order

Priority 1:

- Rewrite product copy and Home screen.
- Conversation workflow router.
- Artifact detail/edit/copy/export.
- Enhanced memory preview.
- Free/Pro boundary docs.

Priority 2:

- Domain detail upgrade.
- Continue from open questions.
- Prompt presets.
- Web Search UX.
- Bluetooth fallback copy.

Priority 3:

- Pro activation code.
- Subscription scaffolding.
- Cloud sync design.
- Template marketplace.
- External export integrations.

## 8. Default Decisions

- Android first.
- No hardware sales in phase one.
- No self-hosted model proxy in phase one.
- No always-on recording in phase one.
- No team collaboration in phase one.
- BYO API by default.
- Pro one-time purchase before subscription.
- Subscription only for continuing services.
- Product subject: personal learning memory workspace using ordinary earbuds as an AI input.
