package com.aiearbudmemory.settings

import java.net.URI

data class ProviderSettings(
    val mockMode: Boolean = true,
    val sttBaseUrl: String = LOCAL_STT_BASE_URL,
    val sttApiKey: String = "",
    val sttModel: String = LOCAL_STT_MODEL,
    val llmBaseUrl: String = "",
    val llmApiKey: String = "",
    val llmModel: String = "",
    val embeddingBaseUrl: String = LOCAL_EMBEDDING_BASE_URL,
    val embeddingApiKey: String = "",
    val embeddingModel: String = LOCAL_EMBEDDING_MODEL,
    val embeddingDim: Int = LOCAL_EMBEDDING_DIM,
    val ttsProvider: String = TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE,
    val webSearchEnabled: Boolean = false,
    val webSearchProvider: String = WEB_SEARCH_PROVIDER_DUCKDUCKGO,
    val webSearchBaseUrl: String = DUCKDUCKGO_SEARCH_BASE_URL,
    val webSearchApiKey: String = "",
    val webSearchMaxResults: Int = DEFAULT_WEB_SEARCH_MAX_RESULTS,
    val promptPreset: String = PROMPT_PRESET_DIRECT,
    val customSystemPrompt: String = ""
) {
    fun validationErrors(): List<ProviderConfigError> {
        if (mockMode) return emptyList()
        return buildList {
            if (usesLocalStt()) {
                if (sttModel.trim().ifBlank { LOCAL_STT_MODEL } != LOCAL_STT_MODEL) {
                    add(
                        ProviderConfigError(
                            "STT_MODEL",
                            "Local STT model must be $LOCAL_STT_MODEL."
                        )
                    )
                }
            } else {
                addAll(validateEndpoint("STT", "STT_BASE_URL", sttBaseUrl, "STT_API_KEY", sttApiKey, "STT_MODEL", sttModel))
            }
            addAll(validateEndpoint("LLM", "LLM_BASE_URL", llmBaseUrl, "LLM_API_KEY", llmApiKey, "LLM_MODEL", llmModel))
            if (usesLocalEmbedding()) {
                if (embeddingModel.trim().ifBlank { LOCAL_EMBEDDING_MODEL } != LOCAL_EMBEDDING_MODEL) {
                    add(
                        ProviderConfigError(
                            "EMBEDDING_MODEL",
                            "Local embedding model must be $LOCAL_EMBEDDING_MODEL."
                        )
                    )
                }
            } else {
                addAll(
                    validateEndpoint(
                        "Embedding",
                        "EMBEDDING_BASE_URL",
                        embeddingBaseUrl,
                        "EMBEDDING_API_KEY",
                        embeddingApiKey,
                        "EMBEDDING_MODEL",
                        embeddingModel
                    )
                )
            }
            if (embeddingDim <= 0) {
                add(ProviderConfigError("EMBEDDING_DIM", "Embedding dimension must be greater than 0."))
            }
            if (ttsProvider.trim().lowercase().ifBlank { TTS_PROVIDER_ANDROID_SYSTEM } !in SUPPORTED_TTS_PROVIDERS) {
                add(ProviderConfigError("TTS_PROVIDER", "TTS provider must be android_system or local_piper_prototype."))
            }
            if (webSearchEnabled) {
                addAll(validateWebSearchEndpoint(webSearchProvider, webSearchBaseUrl, webSearchApiKey))
                if (webSearchMaxResults !in 1..10) {
                    add(ProviderConfigError("WEB_SEARCH_MAX_RESULTS", "Web search max results must be between 1 and 10."))
                }
            }
        }
    }

    fun requireSttConfig(): HttpProviderConfig {
        if (usesLocalStt()) {
            throw ProviderConfigException("Local STT does not use HTTP provider config.")
        }
        return requireEndpoint("STT", "STT_BASE_URL", sttBaseUrl, "STT_API_KEY", sttApiKey, "STT_MODEL", sttModel)
    }

    fun requireLlmConfig(): HttpProviderConfig =
        requireEndpoint("LLM", "LLM_BASE_URL", llmBaseUrl, "LLM_API_KEY", llmApiKey, "LLM_MODEL", llmModel)

    fun requireEmbeddingConfig(): HttpProviderConfig {
        if (usesLocalEmbedding()) {
            throw ProviderConfigException("Local embedding does not use HTTP provider config.")
        }
        if (embeddingDim <= 0) {
            throw ProviderConfigException("EMBEDDING_DIM must be greater than 0.")
        }
        return requireEndpoint(
            "Embedding",
            "EMBEDDING_BASE_URL",
            embeddingBaseUrl,
            "EMBEDDING_API_KEY",
            embeddingApiKey,
            "EMBEDDING_MODEL",
            embeddingModel
        )
    }

    fun requireWebSearchConfig(): SearchProviderConfig {
        if (!webSearchEnabled) {
            throw ProviderConfigException("Web search is disabled.")
        }
        val errors = buildList {
            addAll(validateWebSearchEndpoint(webSearchProvider, webSearchBaseUrl, webSearchApiKey))
            if (webSearchMaxResults !in 1..10) {
                add(ProviderConfigError("WEB_SEARCH_MAX_RESULTS", "Web search max results must be between 1 and 10."))
            }
        }
        if (errors.isNotEmpty()) {
            throw ProviderConfigException(errors.joinToString(separator = " ") { "${it.field}: ${it.message}" })
        }
        return SearchProviderConfig(
            provider = webSearchProvider.trim().lowercase().ifBlank { WEB_SEARCH_PROVIDER_DUCKDUCKGO },
            baseUrl = webSearchBaseUrl.trim().ifBlank { defaultWebSearchBaseUrl(webSearchProvider) },
            apiKey = webSearchApiKey.trim(),
            maxResults = webSearchMaxResults
        )
    }

    override fun toString(): String =
        "ProviderSettings(mockMode=$mockMode, " +
            "sttBaseUrl='$sttBaseUrl', sttApiKey=<redacted>, sttModel='$sttModel', " +
            "llmBaseUrl='$llmBaseUrl', llmApiKey=<redacted>, llmModel='$llmModel', " +
            "embeddingBaseUrl='$embeddingBaseUrl', embeddingApiKey=<redacted>, " +
            "embeddingModel='$embeddingModel', embeddingDim=$embeddingDim, " +
            "ttsProvider='${normalizedTtsProvider()}', " +
            "webSearchEnabled=$webSearchEnabled, webSearchProvider='$webSearchProvider', " +
            "webSearchBaseUrl='$webSearchBaseUrl', webSearchApiKey=<redacted>, " +
            "webSearchMaxResults=$webSearchMaxResults, promptPreset='${normalizedPromptPreset()}', " +
            "customSystemPromptChars=${customSystemPrompt.length})"

    fun usesLocalEmbedding(): Boolean =
        embeddingBaseUrl.trim().equals(LOCAL_EMBEDDING_BASE_URL, ignoreCase = true)

    fun usesLocalStt(): Boolean =
        sttBaseUrl.trim().let { it.isBlank() || it.equals(LOCAL_STT_BASE_URL, ignoreCase = true) }

    fun normalizedTtsProvider(): String =
        when (ttsProvider.trim().lowercase()) {
            TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE -> TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE
            else -> TTS_PROVIDER_ANDROID_SYSTEM
        }

    fun usesPrototypePiperTts(): Boolean =
        normalizedTtsProvider() == TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE

    fun ttsProviderLabel(): String =
        when (normalizedTtsProvider()) {
            TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE -> "本地 Piper 原型语音"
            else -> "Android 系统 TTS"
        }

    fun ttsReleaseWarning(): String? =
        if (usesPrototypePiperTts()) {
            "当前 Piper Xiao Ya 语音仅用于原型验证；商业发布前必须替换为可商用模型或已授权 TTS 提供方。"
        } else {
            null
        }

    fun normalizedPromptPreset(): String =
        when (promptPreset.trim().lowercase()) {
            PROMPT_PRESET_RESEARCH -> PROMPT_PRESET_RESEARCH
            PROMPT_PRESET_SOCRATIC -> PROMPT_PRESET_SOCRATIC
            else -> PROMPT_PRESET_DIRECT
        }

    fun promptPresetLabel(): String =
        when (normalizedPromptPreset()) {
            PROMPT_PRESET_RESEARCH -> "研究分析"
            PROMPT_PRESET_SOCRATIC -> "苏格拉底追问"
            else -> "直接结构化"
        }

    fun promptPresetInstruction(): String =
        when (normalizedPromptPreset()) {
            PROMPT_PRESET_RESEARCH -> """
                Response mode: research analysis.
                Be direct, structured, and executable. For complex questions, organize the answer around goal,
                constraints, key tension, available resources, options, near-term effects, long-term effects,
                strongest counterargument, minimum viable test, and review method. Do not default to agreeing
                with the user; point out confirmation bias, unclear goals, underestimated risks, or infeasible execution.
            """.trimIndent()

            PROMPT_PRESET_SOCRATIC -> """
                Response mode: Socratic deepening.
                Help the user drill to first principles. Ask one to three high-leverage questions when the goal,
                assumptions, definitions, or constraints are unclear. Give concise provisional answers, then guide
                the next inquiry. Avoid over-answering when a sharper question would improve the thinking.
            """.trimIndent()

            else -> """
                Response mode: direct structured.
                Answer plainly, with useful structure and concrete next steps. Be concise. If the user is over-unifying
                concepts, ignoring risk, or asking for something infeasible, say so directly and explain the practical alternative.
            """.trimIndent()
        }

    fun withLocalSpeechAndMemoryDefaults(): ProviderSettings =
        copy(
            sttBaseUrl = LOCAL_STT_BASE_URL,
            sttApiKey = "",
            sttModel = LOCAL_STT_MODEL,
            embeddingBaseUrl = LOCAL_EMBEDDING_BASE_URL,
            embeddingApiKey = "",
            embeddingModel = LOCAL_EMBEDDING_MODEL,
            embeddingDim = LOCAL_EMBEDDING_DIM,
            ttsProvider = TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE
        )

    fun withFreeDuckDuckGoSearch(): ProviderSettings =
        copy(
            webSearchEnabled = true,
            webSearchProvider = WEB_SEARCH_PROVIDER_DUCKDUCKGO,
            webSearchBaseUrl = DUCKDUCKGO_SEARCH_BASE_URL,
            webSearchApiKey = "",
            webSearchMaxResults = DEFAULT_WEB_SEARCH_MAX_RESULTS
        )

    fun withDeepSeekLearningDefaults(): ProviderSettings =
        withLocalSpeechAndMemoryDefaults()
            .withFreeDuckDuckGoSearch()
            .copy(
                mockMode = false,
                llmBaseUrl = DEEPSEEK_OPENAI_BASE_URL,
                llmModel = DEEPSEEK_RECOMMENDED_MODEL,
                promptPreset = PROMPT_PRESET_RESEARCH
            )

    fun usesFreeDuckDuckGoSearch(): Boolean =
        webSearchEnabled &&
            webSearchProvider.trim().equals(WEB_SEARCH_PROVIDER_DUCKDUCKGO, ignoreCase = true) &&
            webSearchBaseUrl.trim().equals(DUCKDUCKGO_SEARCH_BASE_URL, ignoreCase = true) &&
            webSearchApiKey.isBlank()

    fun usesDeepSeekLearningDefaults(): Boolean =
        !mockMode &&
            llmBaseUrl.trim().equals(DEEPSEEK_OPENAI_BASE_URL, ignoreCase = true) &&
            llmModel.trim().equals(DEEPSEEK_RECOMMENDED_MODEL, ignoreCase = true) &&
            usesLocalStt() &&
            usesLocalEmbedding() &&
            normalizedTtsProvider() == TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE &&
            usesFreeDuckDuckGoSearch() &&
            normalizedPromptPreset() == PROMPT_PRESET_RESEARCH

    companion object {
        const val LOCAL_STT_BASE_URL = "local://sensevoice-int8"
        const val LOCAL_STT_MODEL = "sherpa-onnx-sensevoice-int8"
        const val LOCAL_EMBEDDING_BASE_URL = "local://bge-small-zh-v1.5"
        const val LOCAL_EMBEDDING_MODEL = "bge-small-zh-v1.5"
        const val LOCAL_EMBEDDING_DIM = 512
        const val TTS_PROVIDER_ANDROID_SYSTEM = "android_system"
        const val TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE = "local_piper_prototype"
        const val WEB_SEARCH_PROVIDER_DUCKDUCKGO = "duckduckgo"
        const val WEB_SEARCH_PROVIDER_TAVILY = "tavily"
        const val WEB_SEARCH_PROVIDER_BRAVE = "brave"
        const val DUCKDUCKGO_SEARCH_BASE_URL = "https://api.duckduckgo.com"
        const val TAVILY_SEARCH_BASE_URL = "https://api.tavily.com"
        const val BRAVE_SEARCH_BASE_URL = "https://api.search.brave.com"
        const val DEFAULT_WEB_SEARCH_MAX_RESULTS = 5
        const val DEEPSEEK_OPENAI_BASE_URL = "https://api.deepseek.com"
        const val DEEPSEEK_RECOMMENDED_MODEL = "deepseek-v4-flash"
        const val PROMPT_PRESET_DIRECT = "direct"
        const val PROMPT_PRESET_RESEARCH = "research"
        const val PROMPT_PRESET_SOCRATIC = "socratic"
    }
}

data class HttpProviderConfig(
    val kind: String,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val embeddingDim: Int? = null
) {
    override fun toString(): String =
        "HttpProviderConfig(kind='$kind', baseUrl='$baseUrl', apiKey=<redacted>, model='$model', embeddingDim=$embeddingDim)"
}

data class ProviderConfigError(
    val field: String,
    val message: String
)

data class SearchProviderConfig(
    val provider: String,
    val baseUrl: String,
    val apiKey: String,
    val maxResults: Int
) {
    override fun toString(): String =
        "SearchProviderConfig(provider='$provider', baseUrl='$baseUrl', apiKey=<redacted>, maxResults=$maxResults)"
}

class ProviderConfigException(message: String, cause: Throwable? = null) : Exception(message, cause)

private fun requireEndpoint(
    kind: String,
    baseUrlField: String,
    baseUrl: String,
    apiKeyField: String,
    apiKey: String,
    modelField: String,
    model: String
): HttpProviderConfig {
    val errors = validateEndpoint(kind, baseUrlField, baseUrl, apiKeyField, apiKey, modelField, model)
    if (errors.isNotEmpty()) {
        throw ProviderConfigException(errors.joinToString(separator = " ") { "${it.field}: ${it.message}" })
    }
    return HttpProviderConfig(
        kind = kind,
        baseUrl = baseUrl.trim(),
        apiKey = apiKey.trim(),
        model = model.trim()
    )
}

private fun validateEndpoint(
    kind: String,
    baseUrlField: String,
    baseUrl: String,
    apiKeyField: String,
    apiKey: String,
    modelField: String,
    model: String
): List<ProviderConfigError> =
    buildList {
        val trimmedBaseUrl = baseUrl.trim()
        if (trimmedBaseUrl.isBlank()) {
            add(ProviderConfigError(baseUrlField, "$kind base URL is required."))
        } else if (!trimmedBaseUrl.isHttpUrl()) {
            add(ProviderConfigError(baseUrlField, "$kind base URL must start with http:// or https://."))
        }
        if (apiKey.trim().isBlank()) {
            add(ProviderConfigError(apiKeyField, "$kind API key is required."))
        }
        if (model.trim().isBlank()) {
            add(ProviderConfigError(modelField, "$kind model is required."))
        }
    }

private fun validateWebSearchEndpoint(
    provider: String,
    baseUrl: String,
    apiKey: String
): List<ProviderConfigError> =
    buildList {
        val normalizedProvider = provider.trim().lowercase().ifBlank { ProviderSettings.WEB_SEARCH_PROVIDER_DUCKDUCKGO }
        if (normalizedProvider !in SUPPORTED_WEB_SEARCH_PROVIDERS) {
            add(ProviderConfigError("WEB_SEARCH_PROVIDER", "Web search provider must be duckduckgo, tavily, or brave."))
        }
        val trimmedBaseUrl = baseUrl.trim().ifBlank { defaultWebSearchBaseUrl(normalizedProvider) }
        if (trimmedBaseUrl.isBlank()) {
            add(ProviderConfigError("WEB_SEARCH_BASE_URL", "Web search base URL is required."))
        } else if (!trimmedBaseUrl.isHttpUrl()) {
            add(ProviderConfigError("WEB_SEARCH_BASE_URL", "Web search base URL must start with http:// or https://."))
        }
        if (normalizedProvider != ProviderSettings.WEB_SEARCH_PROVIDER_DUCKDUCKGO && apiKey.trim().isBlank()) {
            add(ProviderConfigError("WEB_SEARCH_API_KEY", "Web search API key is required for $normalizedProvider."))
        }
    }

private val SUPPORTED_WEB_SEARCH_PROVIDERS = setOf(
    ProviderSettings.WEB_SEARCH_PROVIDER_DUCKDUCKGO,
    ProviderSettings.WEB_SEARCH_PROVIDER_TAVILY,
    ProviderSettings.WEB_SEARCH_PROVIDER_BRAVE
)

private val SUPPORTED_TTS_PROVIDERS = setOf(
    ProviderSettings.TTS_PROVIDER_ANDROID_SYSTEM,
    ProviderSettings.TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE
)

fun defaultWebSearchBaseUrl(provider: String): String =
    when (provider.trim().lowercase()) {
        ProviderSettings.WEB_SEARCH_PROVIDER_TAVILY -> ProviderSettings.TAVILY_SEARCH_BASE_URL
        ProviderSettings.WEB_SEARCH_PROVIDER_BRAVE -> ProviderSettings.BRAVE_SEARCH_BASE_URL
        else -> ProviderSettings.DUCKDUCKGO_SEARCH_BASE_URL
    }

private fun String.isHttpUrl(): Boolean =
    runCatching {
        val uri = URI(this)
        uri.scheme == "http" || uri.scheme == "https"
    }.getOrDefault(false)
