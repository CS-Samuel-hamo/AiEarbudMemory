# AiEarbudMemory 0.1.0-beta.1 — 开源版

> Your Bluetooth headset → AI → Structured notes. All local, all yours.

## What's new

This is the first open-source release under AGPL-3.0. The project has been fully restructured from a commercial product into a community project.

### ✨ Features

- **Voice → Memory**: Speak into your Bluetooth headset, save key content as searchable memory cards
- **Voice → Artifact**: Generate study notes, question trees, decision memos, action plans from voice sessions
- **Local-first**: All data on-device. Room database with FTS search and embedding index
- **BYO AI Provider**: Bring your own DeepSeek, OpenAI, or any OpenAI-compatible API key
- **Dark mode**: Follows system theme automatically
- **Bluetooth headset support**: MediaSession integration for headset button control
- **Audio feedback**: Tone prompts on recording start/stop
- **Chinese voice commands**: "记住这个", "总结本轮", "生成学习笔记" and 20+ commands
- **Export**: Markdown, Obsidian, Notion, JSON backup/restore
- **RAG retrieval**: Domain-scoped memory search with FTS + embeddings

### 🏗️ Architecture improvements

- `ConversationRepository` reduced from 2058 → ~500 lines, extracted into 8 single-responsibility components
- Voice state machine now has clear visual indicators (recording → processing → replying)
- Chat bubble UI with timestamps and role-specific styling

### 🔧 What's removed (open source transition)

- All commercial licensing code (Free/Pro/Plus tiers)
- License activation, signed license verification, export watermarks
- Store compliance checklist, commercial validation reports
- Beta release audit scripts (kept only build and install helpers)

## Build

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Requirements

- Android 8.0+ (API 26)
- ARM64 device (arm64-v8a)
- Bluetooth headset recommended, phone microphone works too
- An OpenAI-compatible API key for real usage (Mock mode for testing)

## Download

APK: app/build/outputs/apk/debug/app-debug.apk
