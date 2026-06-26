# AiEarbudMemory

把你的蓝牙耳机变成 AI 笔记工具。

Turn your Bluetooth headset into an AI note-taking tool.

## What it does

Speak into your headset → AI processes it → structured notes come out.

- **Voice → Memory**: Say "记住这个" during a conversation and it becomes a searchable memory card
- **Voice → Artifact**: Generate study notes, question trees, action plans from voice sessions
- **Local-first**: All data stays on your device. You bring your own AI provider (DeepSeek, OpenAI, etc.)
- **Privacy-minded**: No cloud dependency. Your API key is encrypted in Android Keystore.

## Quick start

1. Install the APK
2. Go to Settings → configure your LLM provider (or use Mock mode to try)
3. Tap Conversation → start talking
4. Say "记住这个" to save important content

## Build

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## License

AGPL-3.0
