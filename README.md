# AiEarbudMemory

[![GitHub release](https://img.shields.io/github/v/release/CS-Samuel-hamo/AiEarbudMemory?include_prereleases)](https://github.com/CS-Samuel-hamo/AiEarbudMemory/releases)
[![License: AGPL-3.0](https://img.shields.io/badge/License-AGPL--3.0-blue.svg)](LICENSE)
[![GitHub repo](https://img.shields.io/badge/GitHub-AiEarbudMemory-181717?logo=github)](https://github.com/CS-Samuel-hamo/AiEarbudMemory)

把你的蓝牙耳机变成 AI 笔记工具。

Turn your Bluetooth headset into an AI note-taking tool.

> Repository: https://github.com/CS-Samuel-hamo/AiEarbudMemory

## What it does

Speak into your headset → AI processes it → structured notes come out.

- **Voice → Memory**: Say "记住这个" during a conversation and it becomes a searchable memory card
- **Voice → Artifact**: Generate study notes, question trees, action plans from voice sessions
- **Local-first**: All data stays on your device. You bring your own AI provider (DeepSeek, OpenAI, etc.)
- **Privacy-minded**: No cloud dependency. Your API key is encrypted in Android Keystore.

## Quick start

1. Download the latest APK from [Releases](https://github.com/CS-Samuel-hamo/AiEarbudMemory/releases) or build locally
2. Go to Settings → configure your LLM provider (or use Mock mode to try)
3. Tap Conversation → start talking
4. Say "记住这个" to save important content

## Model assets

Large model files are not stored in git. Download them separately before building:

- `app/src/main/assets/models/` — SenseVoice STT, BGE embedding, Piper TTS
- `app/libs/sherpa-onnx-*.aar` — Sherpa ONNX runtime

See `app/src/main/assets/models/README.md` if present, or open an issue on GitHub.

## Build

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## License

AGPL-3.0
