package com.aiearbudmemory

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.aiearbudmemory.settings.ExternalExportSettings
import com.aiearbudmemory.settings.ProviderSettings
import com.aiearbudmemory.settings.SettingsRepository
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsRepositoryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun defaultSnapshotUsesMockMode() = runTest {
        val repository = SettingsRepository(newStore("default.preferences_pb", backgroundScope))

        val snapshot = repository.snapshot()

        assertEquals(true, snapshot.mockMode)
        assertEquals(ProviderSettings.LOCAL_STT_BASE_URL, snapshot.sttBaseUrl)
        assertEquals(ProviderSettings.LOCAL_STT_MODEL, snapshot.sttModel)
        assertEquals(ProviderSettings.LOCAL_EMBEDDING_BASE_URL, snapshot.embeddingBaseUrl)
        assertEquals(ProviderSettings.LOCAL_EMBEDDING_MODEL, snapshot.embeddingModel)
        assertEquals(ProviderSettings.LOCAL_EMBEDDING_DIM, snapshot.embeddingDim)
        assertEquals(ProviderSettings.TTS_PROVIDER_ANDROID_SYSTEM, snapshot.normalizedTtsProvider())
        assertEquals(false, snapshot.webSearchEnabled)
        assertEquals(ProviderSettings.WEB_SEARCH_PROVIDER_DUCKDUCKGO, snapshot.webSearchProvider)
        assertEquals(ProviderSettings.DUCKDUCKGO_SEARCH_BASE_URL, snapshot.webSearchBaseUrl)
        assertEquals(ProviderSettings.DEFAULT_WEB_SEARCH_MAX_RESULTS, snapshot.webSearchMaxResults)
        assertEquals(ProviderSettings.PROMPT_PRESET_DIRECT, snapshot.normalizedPromptPreset())
        assertEquals("", snapshot.customSystemPrompt)
    }

    @Test
    fun savesProviderSettings() = runTest {
        val store = newStore("saved.preferences_pb", backgroundScope)
        val repository = SettingsRepository(store)
        val settings = ProviderSettings(
            mockMode = false,
            sttBaseUrl = "https://stt.example/v1",
            sttApiKey = "stt-secret",
            sttModel = "whisper-1",
            llmBaseUrl = "https://llm.example/v1",
            llmApiKey = "llm-secret",
            llmModel = "deepseek-chat",
            embeddingBaseUrl = "https://embedding.example/v1",
            embeddingApiKey = "embedding-secret",
            embeddingModel = "text-embedding-3-small",
            embeddingDim = 1024,
            ttsProvider = ProviderSettings.TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE,
            webSearchEnabled = true,
            webSearchProvider = ProviderSettings.WEB_SEARCH_PROVIDER_BRAVE,
            webSearchBaseUrl = "https://search.example",
            webSearchApiKey = "search-secret",
            webSearchMaxResults = 7,
            promptPreset = ProviderSettings.PROMPT_PRESET_RESEARCH,
            customSystemPrompt = "你是一个更稳重的耳机助手。"
        )

        repository.saveProviderSettings(settings)
        val saved = repository.snapshot()

        assertEquals(false, saved.mockMode)
        assertEquals("https://stt.example/v1", saved.sttBaseUrl)
        assertEquals("stt-secret", saved.sttApiKey)
        assertEquals("deepseek-chat", saved.llmModel)
        assertEquals("text-embedding-3-small", saved.embeddingModel)
        assertEquals(1024, saved.embeddingDim)
        assertEquals(ProviderSettings.TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE, saved.normalizedTtsProvider())
        assertEquals(true, saved.webSearchEnabled)
        assertEquals(ProviderSettings.WEB_SEARCH_PROVIDER_BRAVE, saved.webSearchProvider)
        assertEquals("https://search.example", saved.webSearchBaseUrl)
        assertEquals("search-secret", saved.webSearchApiKey)
        assertEquals(7, saved.webSearchMaxResults)
        assertEquals(ProviderSettings.PROMPT_PRESET_RESEARCH, saved.normalizedPromptPreset())
        assertEquals("你是一个更稳重的耳机助手。", saved.customSystemPrompt)

        val rawPreferences = store.data.first()
        assertEquals("__secret__:stored", rawPreferences[stringPreferencesKey("llm_api_key")])
        assertEquals("__secret__:stored", rawPreferences[stringPreferencesKey("stt_api_key")])
        assertEquals("__secret__:stored", rawPreferences[stringPreferencesKey("embedding_api_key")])
        assertEquals("__secret__:stored", rawPreferences[stringPreferencesKey("web_search_api_key")])
        assertFalse(rawPreferences.toString().contains("llm-secret"))
        assertFalse(rawPreferences.toString().contains("search-secret"))
    }

    @Test
    fun migratesLegacyPlaintextApiKeysToSecretStoreMarkers() = runTest {
        val store = newStore("legacy.preferences_pb", backgroundScope)
        store.edit { preferences ->
            preferences[stringPreferencesKey("llm_api_key")] = "legacy-llm-secret"
            preferences[stringPreferencesKey("stt_api_key")] = "legacy-stt-secret"
            preferences[stringPreferencesKey("embedding_api_key")] = "legacy-embedding-secret"
            preferences[stringPreferencesKey("web_search_api_key")] = "legacy-search-secret"
        }
        val repository = SettingsRepository(store)

        val snapshot = repository.snapshot()

        assertEquals("legacy-llm-secret", snapshot.llmApiKey)
        assertEquals("legacy-stt-secret", snapshot.sttApiKey)
        assertEquals("legacy-embedding-secret", snapshot.embeddingApiKey)
        assertEquals("legacy-search-secret", snapshot.webSearchApiKey)
        val rawPreferences = store.data.first()
        assertEquals("__secret__:stored", rawPreferences[stringPreferencesKey("llm_api_key")])
        assertEquals("__secret__:stored", rawPreferences[stringPreferencesKey("stt_api_key")])
        assertEquals("__secret__:stored", rawPreferences[stringPreferencesKey("embedding_api_key")])
        assertEquals("__secret__:stored", rawPreferences[stringPreferencesKey("web_search_api_key")])
        assertFalse(rawPreferences.toString().contains("legacy-llm-secret"))
    }

    @Test
    fun savesExternalExportSettingsWithSecretMarker() = runTest {
        val store = newStore("external.preferences_pb", backgroundScope)
        val repository = SettingsRepository(store)
        val settings = ExternalExportSettings(
            notionEnabled = true,
            notionApiToken = "secret_notion_token",
            notionParentPageId = "123456781234123412341234567890ab"
        )

        repository.saveExternalExportSettings(settings)
        val saved = repository.externalExportSnapshot()

        assertEquals(true, saved.notionEnabled)
        assertEquals("secret_notion_token", saved.notionApiToken)
        assertEquals("123456781234123412341234567890ab", saved.notionParentPageId)
        val rawPreferences = store.data.first()
        assertEquals("__secret__:stored", rawPreferences[stringPreferencesKey("notion_api_token")])
        assertFalse(rawPreferences.toString().contains("secret_notion_token"))
    }

    private fun newStore(fileName: String, scope: CoroutineScope) =
        PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(temporaryFolder.root, fileName) }
        )
}
