package com.aiearbudmemory.providers

import kotlin.math.min

class MockSttProvider : SttProvider {
    override suspend fun transcribe(request: SttRequest): SttResult =
        SttResult(text = "这是模拟语音输入", confidence = 1.0f, durationMs = 320)
}

class MockLlmProvider : LlmProvider {
    override suspend fun complete(request: ChatRequest): ChatResult {
        val userText = request.messages.lastOrNull { it.role == "user" }?.content.orEmpty()
        val systemText = request.messages.firstOrNull { it.role == "system" }?.content.orEmpty()
        val hasMemory = systemText.contains("Relevant user memory:")
        val reply = when {
            userText.isBlank() -> "我在，继续说。"
            hasMemory -> "我记得相关信息，简短回应：${userText.safeSnippet(18)}"
            userText.contains("你好") -> "你好，我在。"
            else -> "好的，简短回应：${userText.safeSnippet(20)}"
        }
        return ChatResult(
            text = reply,
            providerRequestId = "mock-llm",
            usage = TokenUsage(
                promptTokens = request.messages.sumOf { it.content.length / 2 },
                completionTokens = reply.length / 2,
                totalTokens = request.messages.sumOf { it.content.length / 2 } + reply.length / 2
            )
        )
    }

    private fun String.safeSnippet(maxChars: Int): String =
        trim().take(min(maxChars, length)).ifBlank { "收到" }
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
                ((code % 17) / 17.0f)
            }
        }
        return EmbeddingResult(vectors = vectors, dimensions = 8)
    }
}

