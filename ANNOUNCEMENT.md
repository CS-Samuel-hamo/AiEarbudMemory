# AiEarbudMemory — 把你的蓝牙耳机变成键盘

---

## 英文版 / English

**Your Bluetooth headset is now a keyboard for AI.**

AiEarbudMemory is an open-source Android app that transforms the way you capture knowledge. Instead of typing notes, you talk. Instead of pasting into a dozen tools, your conversations are automatically structured into searchable memory, study notes, and exportable documents.

### Why this exists

Every AI note-taking product today forces you into their ecosystem — their cloud, their models, their subscription. We think there's a better way:

- **You bring your AI.** Use DeepSeek, OpenAI, or any OpenAI-compatible provider — we don't lock you in.
- **Your data stays local.** Every memory, every note, every artifact lives on your device. We don't see it, we don't store it, we don't sell it.
- **Your headset works.** No special hardware needed. Common Bluetooth headsets with communication audio routing just work.
- **One price, forever.** Because it's open source. AGPL-3.0.

### What it does

| You say... | It does... |
|-----------|-----------|
| "帮我解释一下Transformer的原理" | LLM answers, full conversation saved |
| "记住这个" | Extracts key info → creates a memory card |
| "总结本轮" | Generates session summary + open questions |
| "生成学习笔记" | Creates a structured Markdown study note |

### Who it's for

- **Developers** who already have API keys and want ownership of their knowledge base
- **Students** who take courses online and want to build a searchable knowledge repository
- **Privacy-conscious users** who refuse to upload their thinking to cloud AI services
- **Tinkerers** who want to experiment with voice-to-knowledge workflows on Android

### Tech highlights

- **100% local STT**: SenseVoice int8 model bundled (229MB)
- **100% local embedding**: BGE-small-zh for semantic search
- **Local-first Room database**: FTS4 full-text search + embedding index
- **BYO provider architecture**: Swap any component (STT, LLM, TTS, Embedding, Web Search)
- **Compose UI**: Material3, dark mode, chat bubbles, voice state indicators

### Get started

```
git clone https://github.com/CS-Samuel-hamo/AiEarbudMemory
cd AiEarbudMemory
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Configure your LLM provider in Settings → start talking.

---

## 中文版 / Chinese

**你的蓝牙耳机，就是你的 AI 输入法。**

AiEarbudMemory 是一个开源的 Android 应用，把蓝牙耳机变成知识捕获工具。不用打字，开口就行。不用在十几个工具之间复制粘贴，对话自动变成可检索的记忆、学习笔记和可导出的文档。

### 为什么做这个

现在的 AI 笔记产品都在逼你进入它们的生态——它们的云、它们的模型、它们的订阅。我们认为还有另一种可能：

- **你自己带 AI。** 用 DeepSeek、OpenAI，或者任何兼容 OpenAI 接口的服务商，我们不锁你的选择。
- **数据留本地。** 每条记忆、每条笔记都在你的设备上。我们看不见、不存储、不贩卖。
- **耳机直接用。** 不需要特殊硬件。普通蓝牙耳机 + 通信音频路由就够了。
- **永久免费。** 因为这是开源软件。AGPL-3.0。

### 能做什么

| 你对它说... | 它做... |
|-----------|--------|
| "帮我解释一下Transformer的原理" | LLM 回答，完整保存对话 |
| "记住这个" | 提取关键信息 → 创建记忆卡片 |
| "总结本轮" | 生成会话摘要 + 开放问题 |
| "生成学习笔记" | 输出结构化 Markdown 学习笔记 |

### 适合谁

- **开发者**：已经有 API Key，想要掌控自己的知识库
- **学生**：上网课、读书，想构建一个可检索的知识库
- **注重隐私的人**：不想把自己的思考上传到云服务
- **爱折腾的人**：想在 Android 上玩语音→知识工作流

### 技术栈

- **本地 STT**：内置 SenseVoice int8 模型（229MB）
- **本地向量化**：BGE-small-zh 语义搜索
- **本地优先存储**：Room + FTS4 全文检索 + 向量索引
- **模块化架构**：STT、LLM、TTS、Embedding、搜索均可替换
- **Compose UI**：Material3、深色模式、聊天气泡、语音状态指示器

### 快速开始

```
git clone https://github.com/CS-Samuel-hamo/AiEarbudMemory
cd AiEarbudMemory
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

在设置页配置 LLM 提供商 → 开始对话。
