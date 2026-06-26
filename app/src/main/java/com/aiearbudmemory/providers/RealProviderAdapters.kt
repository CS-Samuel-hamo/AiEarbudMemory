package com.aiearbudmemory.providers

import com.aiearbudmemory.audio.AndroidTtsPlayer
import android.os.SystemClock
import android.util.Log
import com.aiearbudmemory.diagnostics.AiEarbudLog
import com.aiearbudmemory.settings.HttpProviderConfig
import com.aiearbudmemory.settings.ProviderConfigException
import com.aiearbudmemory.settings.ProviderSettings
import com.aiearbudmemory.settings.SettingsRepository
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class ConfiguredSttProvider(
    private val settingsRepository: SettingsRepository,
    private val mockProvider: SttProvider = MockSttProvider(),
    private val localProvider: SttProvider? = null
) : SttProvider {
    override suspend fun transcribe(request: SttRequest): SttResult {
        val settings = settingsRepository.snapshot()
        if (settings.usesLocalStt()) {
            val provider = localProvider
                ?: throw ProviderConfigException("Local STT provider is not available.")
            Log.d(AiEarbudLog.STT, "configured_stt route=local bytes=${request.audio.bytes.size}")
            return provider.transcribe(request)
        }
        if (settings.mockMode) {
            Log.d(AiEarbudLog.STT, "configured_stt route=mock")
            return mockProvider.transcribe(request)
        }
        Log.d(AiEarbudLog.STT, "configured_stt route=http bytes=${request.audio.bytes.size}")
        return OpenAiCompatibleSttProvider(settings.requireSttConfig()).transcribe(request)
    }
}

class ConfiguredLlmProvider(
    private val settingsRepository: SettingsRepository,
    private val mockProvider: LlmProvider = MockLlmProvider()
) : LlmProvider {
    override suspend fun complete(request: ChatRequest): ChatResult {
        val settings = settingsRepository.snapshot()
        if (settings.mockMode) {
            Log.d(AiEarbudLog.LLM, "configured_llm route=mock messages=${request.messages.size}")
            return mockProvider.complete(request.copy(model = "mock-short-zh"))
        }
        val config = settings.requireLlmConfig()
        Log.d(AiEarbudLog.LLM, "configured_llm route=http model=${config.model} messages=${request.messages.size}")
        return OpenAiCompatibleLlmProvider(config).complete(
            request.copy(
                model = config.model,
                maxTokens = request.maxTokens ?: 256
            )
        )
    }
}

class ConfiguredEmbeddingProvider(
    private val settingsRepository: SettingsRepository,
    private val mockProvider: EmbeddingProvider = MockEmbeddingProvider(),
    private val localProvider: EmbeddingProvider? = null
) : EmbeddingProvider {
    override suspend fun embed(request: EmbeddingRequest): EmbeddingResult {
        val settings = settingsRepository.snapshot()
        if (settings.usesLocalEmbedding()) {
            val provider = localProvider
                ?: throw ProviderConfigException("Local embedding provider is not available.")
            Log.d(AiEarbudLog.RAG, "configured_embedding route=local inputs=${request.input.size}")
            return provider.embed(request.copy(model = ProviderSettings.LOCAL_EMBEDDING_MODEL))
        }
        if (settings.mockMode) {
            Log.d(AiEarbudLog.RAG, "configured_embedding route=mock inputs=${request.input.size}")
            return mockProvider.embed(request)
        }
        val config = settings.requireEmbeddingConfig()
        Log.d(AiEarbudLog.RAG, "configured_embedding route=http model=${config.model} inputs=${request.input.size}")
        return OpenAiCompatibleEmbeddingProvider(config.copy(embeddingDim = settings.embeddingDim)).embed(
            request.copy(model = config.model)
        )
    }
}

class OpenAiCompatibleSttProvider(
    private val config: HttpProviderConfig
) : SttProvider {
    override suspend fun transcribe(request: SttRequest): SttResult =
        withContext(Dispatchers.IO) {
            val startedAt = SystemClock.elapsedRealtime()
            if (request.audio.bytes.isEmpty()) {
                Log.w(AiEarbudLog.STT, "http_stt_skipped reason=empty_audio")
                throw ProviderConfigException("没有录到音频，未发送 STT 请求。")
            }
            val boundary = "AiEarbudMemory-${UUID.randomUUID()}"
            val body = multipartBody(boundary) {
                formField("model", config.model)
                request.languageHint?.takeIf { it.isNotBlank() }?.let { formField("language", it) }
                fileField(
                    name = "file",
                    filename = "audio.wav",
                    contentType = "audio/wav",
                    bytes = request.audio.asWavBytes()
                )
            }
            val response = config.postBytes(
                url = config.resolveOpenAiEndpoint("audio/transcriptions"),
                body = body,
                contentType = "multipart/form-data; boundary=$boundary"
            )
            val json = JSONObject(response)
            val text = json.optString("text").trim()
            if (text.isBlank()) {
                Log.w(AiEarbudLog.STT, "http_stt_failed reason=empty_text elapsedMs=${SystemClock.elapsedRealtime() - startedAt}")
                throw ProviderConfigException("STT provider response did not include text.")
            }
            Log.i(
                AiEarbudLog.STT,
                "http_stt_success audioBytes=${request.audio.bytes.size} textChars=${text.length} elapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
            )
            SttResult(
                text = text,
                confidence = json.optDoubleOrNull("confidence")?.toFloat(),
                durationMs = json.optDoubleOrNull("duration")?.let { (it * 1000).toLong() }
            )
        }
}

class OpenAiCompatibleLlmProvider(
    private val config: HttpProviderConfig
) : LlmProvider {
    override suspend fun complete(request: ChatRequest): ChatResult =
        withContext(Dispatchers.IO) {
            val startedAt = SystemClock.elapsedRealtime()
            val body = JSONObject()
                .put("model", config.model)
                .put("messages", JSONArray(request.messages.map { it.toJson() }))
                .put("temperature", request.temperature)
            request.maxTokens?.let { body.put("max_tokens", it) }

            val response = config.postJson(config.resolveOpenAiEndpoint("chat/completions"), body)
            val json = JSONObject(response)
            val choice = json.getJSONArray("choices").getJSONObject(0)
            val text = choice.optJSONObject("message")?.optString("content")
                ?: choice.optString("text")
            val trimmed = text.trim()
            if (trimmed.isBlank()) {
                Log.w(AiEarbudLog.LLM, "http_llm_failed reason=empty_text elapsedMs=${SystemClock.elapsedRealtime() - startedAt}")
                throw ProviderConfigException("LLM provider response did not include assistant text.")
            }
            Log.i(
                AiEarbudLog.LLM,
                "http_llm_success model=${config.model} promptChars=${request.messages.sumOf { it.content.length }} responseChars=${trimmed.length} elapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
            )
            ChatResult(
                text = trimmed,
                providerRequestId = json.optString("id").ifBlank { null },
                usage = json.optJSONObject("usage")?.let { usage ->
                    TokenUsage(
                        promptTokens = usage.optInt("prompt_tokens"),
                        completionTokens = usage.optInt("completion_tokens"),
                        totalTokens = usage.optInt("total_tokens")
                    )
                }
            )
        }
}

class OpenAiCompatibleEmbeddingProvider(
    private val config: HttpProviderConfig
) : EmbeddingProvider {
    override suspend fun embed(request: EmbeddingRequest): EmbeddingResult =
        withContext(Dispatchers.IO) {
            val startedAt = SystemClock.elapsedRealtime()
            val input = JSONArray(request.input)
            val body = JSONObject()
                .put("model", config.model)
                .put("input", input)
            val response = config.postJson(config.resolveOpenAiEndpoint("embeddings"), body)
            val json = JSONObject(response)
            val vectors = json.getJSONArray("data").toObjectList()
                .map { item -> item.getJSONArray("embedding").toFloatArray() }
            EmbeddingResult(
                vectors = vectors,
                dimensions = config.embeddingDim ?: vectors.firstOrNull()?.size ?: 0
            ).also {
                Log.i(
                    AiEarbudLog.RAG,
                    "http_embedding_success inputs=${request.input.size} dimensions=${it.dimensions} elapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
                )
            }
        }
}

class AndroidTextToSpeechProvider(
    private val player: AndroidTtsPlayer
) : InterruptibleTtsProvider {
    override suspend fun synthesize(request: TtsRequest): TtsResult =
        withContext(Dispatchers.Main.immediate) {
            val ok = player.speakAndWait(request.text)
            if (!ok) {
                val detail = player.state.value.lastError ?: "Android TextToSpeech was interrupted."
                throw ProviderConfigException(detail)
            }
            TtsResult(
                audio = AudioSource(mimeType = "audio/android-tts-playback"),
                durationMs = null
            )
        }

    override fun stopSpeaking() {
        player.stop()
    }
}

class ConfiguredTtsProvider(
    private val settingsRepository: SettingsRepository,
    private val androidSystemProvider: InterruptibleTtsProvider,
    private val localPiperProvider: InterruptibleTtsProvider
) : InterruptibleTtsProvider {
    @Volatile
    private var lastProvider: InterruptibleTtsProvider = androidSystemProvider

    override suspend fun synthesize(request: TtsRequest): TtsResult {
        val settings = settingsRepository.snapshot()
        if (settings.usesPrototypePiperTts()) {
            Log.d(AiEarbudLog.TTS, "configured_tts route=local_piper_prototype")
            lastProvider = localPiperProvider
            return localPiperProvider.synthesize(request)
        }

        Log.d(AiEarbudLog.TTS, "configured_tts route=android_system")
        lastProvider = androidSystemProvider
        return runCatching {
            androidSystemProvider.synthesize(request)
        }.getOrElse { androidError ->
            Log.w(
                AiEarbudLog.TTS,
                "configured_tts_android_failed_fallback_local_piper error=${androidError.safeProviderMessage()}"
            )
            lastProvider = localPiperProvider
            localPiperProvider.synthesize(request)
        }
    }

    override fun stopSpeaking() {
        lastProvider.stopSpeaking()
        if (lastProvider !== androidSystemProvider) androidSystemProvider.stopSpeaking()
        if (lastProvider !== localPiperProvider) localPiperProvider.stopSpeaking()
    }
}

private fun ChatMessage.toJson(): JSONObject =
    JSONObject()
        .put("role", role)
        .put("content", content)

private fun HttpProviderConfig.resolveOpenAiEndpoint(path: String): URL {
    val base = baseUrl.trim().trimEnd('/')
    val cleanPath = path.trimStart('/')
    return if (base.endsWith(cleanPath)) {
        URL(base)
    } else {
        URL("$base/$cleanPath")
    }
}

private fun HttpProviderConfig.postJson(url: URL, body: JSONObject): String =
    postBytes(
        url = url,
        body = body.toString().toByteArray(Charsets.UTF_8),
        contentType = "application/json"
    )

private fun Throwable.safeProviderMessage(): String =
    message
        ?.replace(Regex("(?i)(api[_-]?key|authorization|token|secret)=?[^\\s,;]+"), "$1=<redacted>")
        ?.replace(Regex("sk-[A-Za-z0-9_-]{8,}"), "sk-<redacted>")
        ?.take(180)
        ?: this::class.java.simpleName

private fun HttpProviderConfig.postBytes(url: URL, body: ByteArray, contentType: String): String {
    var lastIoException: IOException? = null
    repeat(2) { attempt ->
        try {
            return postBytesOnce(url, body, contentType, attempt + 1)
        } catch (error: IOException) {
            lastIoException = error
            Log.w(providerLogTag(), "provider_io_retry kind=$kind attempt=${attempt + 1} error=${error.safeMessage()}")
            if (attempt == 1) throw error
        }
    }
    throw lastIoException ?: ProviderConfigException("$kind provider request failed.")
}

private fun HttpProviderConfig.postBytesOnce(url: URL, body: ByteArray, contentType: String, attempt: Int): String {
    val connection = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 30_000
        readTimeout = if (kind.equals("LLM", ignoreCase = true)) 120_000 else 60_000
        doOutput = true
        useCaches = false
        setRequestProperty("Authorization", "Bearer $apiKey")
        setRequestProperty("Content-Type", contentType)
        setRequestProperty("Accept", "application/json")
        setRequestProperty("User-Agent", "AiEarbudMemory/0.1")
    }
    return try {
        Log.d(providerLogTag(), "provider_request kind=$kind attempt=$attempt bytes=${body.size}")
        connection.outputStream.use { it.write(body) }
        val responseCode = connection.responseCode
        val responseBody = if (responseCode in 200..299) {
            connection.inputStream.bufferedReader().use { it.readText() }
        } else {
            connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }
        if (responseCode !in 200..299) {
            throw ProviderConfigException("${kind} provider returned HTTP $responseCode: ${responseBody.safeProviderError()}")
        }
        responseBody
    } finally {
        connection.disconnect()
    }
}

private class MultipartBuilder(private val boundary: String) {
    private val output = ByteArrayOutputStream()
    private val writer = DataOutputStream(output)

    fun formField(name: String, value: String) {
        writer.writeUtf8("--$boundary\r\n")
        writer.writeUtf8("Content-Disposition: form-data; name=\"$name\"\r\n\r\n")
        writer.writeUtf8(value)
        writer.writeUtf8("\r\n")
    }

    fun fileField(name: String, filename: String, contentType: String, bytes: ByteArray) {
        writer.writeUtf8("--$boundary\r\n")
        writer.writeUtf8("Content-Disposition: form-data; name=\"$name\"; filename=\"$filename\"\r\n")
        writer.writeUtf8("Content-Type: $contentType\r\n\r\n")
        writer.write(bytes)
        writer.writeUtf8("\r\n")
    }

    fun build(): ByteArray {
        writer.writeUtf8("--$boundary--\r\n")
        writer.flush()
        return output.toByteArray()
    }
}

private fun multipartBody(boundary: String, block: MultipartBuilder.() -> Unit): ByteArray =
    MultipartBuilder(boundary).apply(block).build()

private fun DataOutputStream.writeUtf8(value: String) {
    write(value.toByteArray(Charsets.UTF_8))
}

private fun AudioSource.asWavBytes(): ByteArray {
    if (mimeType.contains("wav", ignoreCase = true)) return bytes
    val dataSize = bytes.size
    val totalSize = 36 + dataSize
    val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
    buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
    buffer.putInt(totalSize)
    buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
    buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
    buffer.putInt(16)
    buffer.putShort(1)
    buffer.putShort(1)
    buffer.putInt(16_000)
    buffer.putInt(16_000 * 2)
    buffer.putShort(2)
    buffer.putShort(16)
    buffer.put("data".toByteArray(Charsets.US_ASCII))
    buffer.putInt(dataSize)
    buffer.put(bytes)
    return buffer.array()
}

private fun JSONObject.optDoubleOrNull(name: String): Double? =
    if (has(name) && !isNull(name)) optDouble(name) else null

private fun JSONArray.toObjectList(): List<JSONObject> =
    (0 until length()).map { getJSONObject(it) }

private fun JSONArray.toFloatArray(): FloatArray =
    FloatArray(length()) { index -> getDouble(index).toFloat() }

private fun String.safeProviderError(): String =
    take(500)
        .replace(Regex("(?i)(api[_-]?key|authorization|token)[^,}\\n]*"), "$1=<redacted>")

private fun HttpProviderConfig.providerLogTag(): String =
    when {
        kind.equals("STT", ignoreCase = true) -> AiEarbudLog.STT
        kind.equals("LLM", ignoreCase = true) -> AiEarbudLog.LLM
        kind.equals("Embedding", ignoreCase = true) -> AiEarbudLog.RAG
        else -> AiEarbudLog.LLM
    }

private fun Throwable.safeMessage(): String =
    (message ?: this::class.java.simpleName)
        .take(220)
        .replace(Regex("sk-[A-Za-z0-9_-]+"), "sk-<redacted>")

fun ProviderSettings.effectiveLlmModel(): String =
    if (mockMode) "mock-short-zh" else llmModel.ifBlank { "configured-llm" }
