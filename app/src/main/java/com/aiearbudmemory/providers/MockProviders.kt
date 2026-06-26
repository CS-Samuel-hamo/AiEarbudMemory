package com.aiearbudmemory.providers

import kotlin.math.min
import kotlin.random.Random

class MockSttProvider : SttProvider {
    // Varied phrases to avoid obviously-fixed repetition
    private val phrases = listOf(
        "你好，我今天想学点新东西",
        "请帮我解释一下这个概念的原理",
        "我想深入了解一下这个领域",
        "能给我举个例子吗",
        "这个和那个有什么区别",
        "我明白了，那下一步是什么",
        "记住这个重要的观点",
        "请总结一下我们今天讨论的内容",
        "这个问题我还没搞懂",
        "继续说下去",
        "从另一个角度来看呢",
        "这个结论的依据是什么"
    )

    override suspend fun transcribe(request: SttRequest): SttResult {
        val phrase = phrases.random()
        return SttResult(
            text = phrase,
            confidence = 0.85f + Random.nextFloat() * 0.15f,
            durationMs = (800L + Random.nextLong(1200))
        )
    }
}

class MockLlmProvider : LlmProvider {
    override suspend fun complete(request: ChatRequest): ChatResult {
        val userText = request.messages.lastOrNull { it.role == "user" }?.content.orEmpty().trim()
        val systemText = request.messages.firstOrNull { it.role == "system" }?.content.orEmpty()
        val hasMemory = systemText.contains("Relevant user memory:")
        val turnCount = request.messages.count { it.role == "user" }

        val reply = buildReply(userText, hasMemory, turnCount)
        val promptTokens = request.messages.sumOf { it.content.length / 2 }
        return ChatResult(
            text = reply,
            providerRequestId = "mock-llm",
            usage = TokenUsage(
                promptTokens = promptTokens,
                completionTokens = reply.length / 2,
                totalTokens = promptTokens + reply.length / 2
            )
        )
    }

    private fun buildReply(userText: String, hasMemory: Boolean, turnCount: Int): String = when {
        userText.isBlank() -> randomOf(
            "我在听，继续说吧。",
            "好的，请说你的问题。",
            "你可以开始提问了。"
        )
        hasMemory -> randomOf(
            "根据之前保存的信息，你的理解基本正确。需要我进一步展开哪个部分？",
            "记忆中这个方向你之前已经了解了一些基础。今天想深入哪个具体问题？",
            "结合之前的讨论，我的建议是先从实践入手，再回头验证理论。"
        )
        userText.contains("你好") || userText.contains("开始") -> randomOf(
            "你好！今天想学习哪个领域？我可以帮你搭建框架。",
            "欢迎开始！可以先告诉我你想深入什么话题，我来帮你梳理结构。"
        )
        userText.contains("区别") || userText.contains("比较") || userText.contains("对比") -> randomOf(
            "这两个概念的核心区别在于应用场景和边界条件。你需要结合自己的实际情况来选择。",
            "从本质上说，它们的差异主要体现在三个方面：目标、方法和约束条件。"
        )
        userText.contains("举例") || userText.contains("例子") -> randomOf(
            "举个例子：在实际应用中，这个原理表现为…我们可以从两个典型案例来看。",
            "好的，假设你现在面临这样一个场景…这时候这个原则就起作用了。"
        )
        userText.contains("总结") || userText.contains("归纳") -> {
            if (turnCount >= 4) {
                "我们本轮的讨论主要集中在几个关键点上。建议你说「总结本轮」来生成一个完整摘要。"
            } else {
                "目前讨论还在展开中。建议再深入几轮，然后用「总结本轮」来整理要点。"
            }
        }
        userText.contains("记住") || userText.contains("保存") -> {
            "好的，这段内容值得保存。我已经准备好提取关键信息，请确认后写入长期记忆。"
        }
        userText.contains("为什么") || userText.contains("原理") -> randomOf(
            "这是个好问题。要理解这个，我们需要先看它的底层逻辑…",
            "这个问题触及了核心。它的基本原理可以拆解为三个层面。",
            "你可以从因果链的角度来思考：输入→处理→输出，每一步都有其假设条件。"
        )
        userText.contains("下一步") || userText.contains("然后") -> randomOf(
            "下一步可以从两个方面着手：一是继续深挖当前问题，二是尝试生成学习笔记来巩固。",
            "建议先确认当前理解是否准确，然后我可以帮你生成一个行动清单。"
        )
        turnCount >= 6 && turnCount % 3 == 0 -> randomOf(
            "我们讨论了不少内容。要不要说「总结本轮」来整理一下要点？",
            "聊了这么多，有些要点值得保存。可以说「记住这个」来保存关键信息。",
            "我觉得你已经积累了不少见解，可以尝试生成一篇学习笔记了。"
        )
        else -> randomOf(
            "好，继续。你觉得这个方向还有什么想深入的吗？",
            "明白了。那么从这个角度延伸出去，你认为最关键的因素是什么？",
            "收到。我建议从这两个维度继续往下分析。",
            "好的。需要注意的一点是，这个结论成立的前提条件是…"
        )
    }

    private fun randomOf(vararg options: String): String =
        options[Random.nextInt(options.size)]
}

class MockTtsProvider : InterruptibleTtsProvider {
    override suspend fun synthesize(request: TtsRequest): TtsResult =
        TtsResult(audio = AudioSource(mimeType = "audio/mock-tts"), durationMs = request.text.length * 70L)

    override fun stopSpeaking() = Unit
}

class MockEmbeddingProvider : EmbeddingProvider {
    override suspend fun embed(request: EmbeddingRequest): EmbeddingResult {
        val vectors = request.input.map { input ->
            FloatArray(8) { index ->
                val code = input.getOrNull(index % input.length.coerceAtLeast(1))?.code ?: 0
                (code % 17) / 17.0f
            }
        }
        return EmbeddingResult(vectors = vectors, dimensions = 8)
    }
}
