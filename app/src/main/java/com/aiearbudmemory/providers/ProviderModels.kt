package com.aiearbudmemory.providers

interface SttProvider {
    suspend fun transcribe(request: SttRequest): SttResult
}

interface LlmProvider {
    suspend fun complete(request: ChatRequest): ChatResult
}

interface TtsProvider {
    suspend fun synthesize(request: TtsRequest): TtsResult
}

interface InterruptibleTtsProvider : TtsProvider {
    fun stopSpeaking()
}

interface EmbeddingProvider {
    suspend fun embed(request: EmbeddingRequest): EmbeddingResult
}

data class AudioSource(
    val bytes: ByteArray = ByteArray(0),
    val mimeType: String = "audio/mock"
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioSource) return false
        return bytes.contentEquals(other.bytes) && mimeType == other.mimeType
    }

    override fun hashCode(): Int =
        31 * bytes.contentHashCode() + mimeType.hashCode()
}

data class SttRequest(
    val audio: AudioSource,
    val languageHint: String? = "zh-CN",
    val sessionId: String
)

data class SttResult(
    val text: String,
    val confidence: Float?,
    val durationMs: Long?
)

data class ChatRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val temperature: Double = 0.3,
    val maxTokens: Int? = null
)

data class ChatMessage(
    val role: String,
    val content: String
)

data class ChatResult(
    val text: String,
    val providerRequestId: String?,
    val usage: TokenUsage?
)

data class TokenUsage(
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int
)

data class TtsRequest(
    val text: String,
    val language: String = "zh-CN",
    val voice: String? = null,
    val format: AudioFormat = AudioFormat.PCM_16K
)

enum class AudioFormat {
    PCM_16K
}

data class TtsResult(
    val audio: AudioSource,
    val durationMs: Long?
)

data class EmbeddingRequest(
    val input: List<String>,
    val model: String
)

data class EmbeddingResult(
    val vectors: List<FloatArray>,
    val dimensions: Int
)

