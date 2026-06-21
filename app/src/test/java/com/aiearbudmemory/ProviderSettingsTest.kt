package com.aiearbudmemory

import com.aiearbudmemory.settings.ProviderConfigException
import com.aiearbudmemory.settings.ProviderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderSettingsTest {
    @Test
    fun defaultMockModeAllowsEmptyProviderConfig() {
        val settings = ProviderSettings()

        assertTrue(settings.mockMode)
        assertTrue(settings.validationErrors().isEmpty())
        assertEquals(ProviderSettings.PROMPT_PRESET_DIRECT, settings.normalizedPromptPreset())
        assertEquals(ProviderSettings.TTS_PROVIDER_ANDROID_SYSTEM, settings.normalizedTtsProvider())
    }

    @Test
    fun promptPresetNormalizesAndBuildsInstruction() {
        val settings = ProviderSettings(promptPreset = ProviderSettings.PROMPT_PRESET_RESEARCH)

        assertEquals("研究分析", settings.promptPresetLabel())
        assertTrue(settings.promptPresetInstruction().contains("research analysis"))
        assertEquals(
            ProviderSettings.PROMPT_PRESET_DIRECT,
            ProviderSettings(promptPreset = "unknown").normalizedPromptPreset()
        )
    }

    @Test
    fun realModeRequiresProviderConfig() {
        val settings = ProviderSettings(mockMode = false, embeddingDim = 0)

        val errors = settings.validationErrors()

        assertTrue(settings.usesLocalStt())
        assertFalse(errors.any { it.field == "STT_BASE_URL" })
        assertFalse(errors.any { it.field == "STT_API_KEY" })
        assertTrue(errors.any { it.field == "LLM_API_KEY" })
        assertTrue(errors.any { it.field == "EMBEDDING_DIM" })
        assertFalse(errors.any { it.field == "EMBEDDING_API_KEY" })
        assertFalse(errors.any { it.field == "WEB_SEARCH_API_KEY" })
        assertThrows(ProviderConfigException::class.java) {
            settings.requireLlmConfig()
        }
    }

    @Test
    fun duckDuckGoWebSearchDoesNotRequireSearchKeyOutsideMockMode() {
        val settings = ProviderSettings(
            mockMode = false,
            llmBaseUrl = "https://llm.example/v1",
            llmApiKey = "secret-llm-key",
            llmModel = "deepseek-chat",
            webSearchEnabled = true,
            webSearchApiKey = ""
        )

        val errors = settings.validationErrors()

        assertFalse(errors.any { it.field == "WEB_SEARCH_API_KEY" })
        assertEquals(ProviderSettings.WEB_SEARCH_PROVIDER_DUCKDUCKGO, settings.requireWebSearchConfig().provider)
    }

    @Test
    fun ttsProviderValidatesAndLabelsPrototypeRoute() {
        val prototype = ProviderSettings(ttsProvider = ProviderSettings.TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE)

        assertEquals(ProviderSettings.TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE, prototype.normalizedTtsProvider())
        assertTrue(prototype.usesPrototypePiperTts())
        assertTrue(prototype.ttsProviderLabel().contains("Piper"))
        assertTrue(prototype.ttsReleaseWarning().orEmpty().contains("原型"))

        val invalid = ProviderSettings(mockMode = false, ttsProvider = "unknown-tts")

        assertTrue(invalid.validationErrors().any { it.field == "TTS_PROVIDER" })
    }

    @Test
    fun deepSeekLearningDefaultsUseLocalRoutesAndPreserveLlmKey() {
        val settings = ProviderSettings(
            mockMode = true,
            llmApiKey = "existing-llm-key",
            sttBaseUrl = "https://stt.example/v1",
            sttApiKey = "stt-secret",
            sttModel = "whisper-1",
            embeddingBaseUrl = "https://embedding.example/v1",
            embeddingApiKey = "embedding-secret",
            embeddingModel = "text-embedding-3-small",
            embeddingDim = 1536,
            ttsProvider = ProviderSettings.TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE,
            webSearchEnabled = false,
            promptPreset = ProviderSettings.PROMPT_PRESET_DIRECT
        ).withDeepSeekLearningDefaults()

        assertFalse(settings.mockMode)
        assertEquals(ProviderSettings.DEEPSEEK_OPENAI_BASE_URL, settings.llmBaseUrl)
        assertEquals(ProviderSettings.DEEPSEEK_RECOMMENDED_MODEL, settings.llmModel)
        assertEquals("existing-llm-key", settings.llmApiKey)
        assertTrue(settings.usesLocalStt())
        assertEquals("", settings.sttApiKey)
        assertTrue(settings.usesLocalEmbedding())
        assertEquals("", settings.embeddingApiKey)
        assertEquals(ProviderSettings.LOCAL_EMBEDDING_DIM, settings.embeddingDim)
        assertEquals(ProviderSettings.TTS_PROVIDER_ANDROID_SYSTEM, settings.normalizedTtsProvider())
        assertTrue(settings.usesFreeDuckDuckGoSearch())
        assertTrue(settings.usesDeepSeekLearningDefaults())
        assertEquals(ProviderSettings.PROMPT_PRESET_RESEARCH, settings.normalizedPromptPreset())
    }

    @Test
    fun freeDuckDuckGoSearchDoesNotRequireAProviderKey() {
        val settings = ProviderSettings(
            mockMode = false,
            llmBaseUrl = ProviderSettings.DEEPSEEK_OPENAI_BASE_URL,
            llmApiKey = "secret-llm-key",
            llmModel = ProviderSettings.DEEPSEEK_RECOMMENDED_MODEL
        ).withFreeDuckDuckGoSearch()

        assertTrue(settings.usesFreeDuckDuckGoSearch())
        assertFalse(settings.validationErrors().any { it.field == "WEB_SEARCH_API_KEY" })
        assertEquals(ProviderSettings.WEB_SEARCH_PROVIDER_DUCKDUCKGO, settings.requireWebSearchConfig().provider)
    }

    @Test
    fun tavilyWebSearchRequiresSearchKeyOutsideMockMode() {
        val settings = ProviderSettings(
            mockMode = false,
            llmBaseUrl = "https://llm.example/v1",
            llmApiKey = "secret-llm-key",
            llmModel = "deepseek-chat",
            webSearchEnabled = true,
            webSearchProvider = ProviderSettings.WEB_SEARCH_PROVIDER_TAVILY,
            webSearchBaseUrl = ProviderSettings.TAVILY_SEARCH_BASE_URL,
            webSearchApiKey = ""
        )

        val errors = settings.validationErrors()

        assertTrue(errors.any { it.field == "WEB_SEARCH_API_KEY" })
        assertThrows(ProviderConfigException::class.java) {
            settings.requireWebSearchConfig()
        }
    }

    @Test
    fun validRealModeConfigHasNoErrorsAndRedactsKeys() {
        val settings = ProviderSettings(
            mockMode = false,
            sttBaseUrl = "https://api.example.com/v1",
            sttApiKey = "secret-stt-key",
            sttModel = "whisper-1",
            llmBaseUrl = "https://api.deepseek.example/v1",
            llmApiKey = "secret-llm-key",
            llmModel = "deepseek-chat",
            embeddingBaseUrl = "https://api.example.com/v1",
            embeddingApiKey = "secret-embedding-key",
            embeddingModel = "text-embedding-3-small",
            embeddingDim = 1536,
            webSearchEnabled = true,
            webSearchProvider = ProviderSettings.WEB_SEARCH_PROVIDER_TAVILY,
            webSearchBaseUrl = ProviderSettings.TAVILY_SEARCH_BASE_URL,
            webSearchApiKey = "secret-search-key"
        )

        assertTrue(settings.validationErrors().isEmpty())
        assertEquals("deepseek-chat", settings.requireLlmConfig().model)
        assertEquals("tavily", settings.requireWebSearchConfig().provider)
        assertFalse(settings.toString().contains("secret-llm-key"))
        assertFalse(settings.toString().contains("secret-search-key"))
        assertTrue(settings.toString().contains("<redacted>"))
    }
}
