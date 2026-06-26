package com.aiearbudmemory.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import com.aiearbudmemory.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

class SettingsRepository {
    private val dataStore: DataStore<Preferences>
    private val secretStore: SecretStore
    @Volatile
    private var legacySecretsMigrated = false

    constructor(context: Context) {
        dataStore = context.settingsDataStore
        secretStore = AndroidKeystoreSecretStore(context)
    }

    internal constructor(
        dataStore: DataStore<Preferences>,
        secretStore: SecretStore = InMemorySecretStore()
    ) {
        this.dataStore = dataStore
        this.secretStore = secretStore
    }

    private val mockModeKey = booleanPreferencesKey("mock_mode")
    private val sttBaseUrlKey = stringPreferencesKey("stt_base_url")
    private val sttApiKeyKey = stringPreferencesKey("stt_api_key")
    private val sttModelKey = stringPreferencesKey("stt_model")
    private val llmBaseUrlKey = stringPreferencesKey("llm_base_url")
    private val llmApiKeyKey = stringPreferencesKey("llm_api_key")
    private val llmModelKey = stringPreferencesKey("llm_model")
    private val embeddingBaseUrlKey = stringPreferencesKey("embedding_base_url")
    private val embeddingApiKeyKey = stringPreferencesKey("embedding_api_key")
    private val embeddingModelKey = stringPreferencesKey("embedding_model")
    private val embeddingDimKey = intPreferencesKey("embedding_dim")
    private val ttsProviderKey = stringPreferencesKey("tts_provider")
    private val webSearchEnabledKey = booleanPreferencesKey("web_search_enabled")
    private val webSearchProviderKey = stringPreferencesKey("web_search_provider")
    private val webSearchBaseUrlKey = stringPreferencesKey("web_search_base_url")
    private val webSearchApiKeyKey = stringPreferencesKey("web_search_api_key")
    private val webSearchMaxResultsKey = intPreferencesKey("web_search_max_results")
    private val promptPresetKey = stringPreferencesKey("prompt_preset")
    private val customSystemPromptKey = stringPreferencesKey("custom_system_prompt")
    private val notionEnabledKey = booleanPreferencesKey("notion_enabled")
    private val notionApiBaseUrlKey = stringPreferencesKey("notion_api_base_url")
    private val notionApiTokenKey = stringPreferencesKey("notion_api_token")
    private val notionParentPageIdKey = stringPreferencesKey("notion_parent_page_id")
    private val notionVersionKey = stringPreferencesKey("notion_version")

    val providerSettings: Flow<ProviderSettings>
        get() = dataStore.data
            .onStart { migrateLegacyApiKeysIfNeeded() }
            .map { preferences ->
                preferences.toProviderSettings()
            }

    val mockMode: Flow<Boolean>
        get() = providerSettings.map { it.mockMode }

    val externalExportSettings: Flow<ExternalExportSettings>
        get() = dataStore.data
            .onStart { migrateLegacyApiKeysIfNeeded() }
            .map { preferences -> preferences.toExternalExportSettings() }

    suspend fun setMockMode(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[mockModeKey] = enabled
        }
    }

    suspend fun saveProviderSettings(settings: ProviderSettings) {
        saveProviderSecrets(settings)
        dataStore.edit { preferences ->
            preferences[mockModeKey] = settings.mockMode
            preferences[sttBaseUrlKey] = settings.sttBaseUrl
            preferences.markSecret(sttApiKeyKey, settings.sttApiKey)
            preferences[sttModelKey] = settings.sttModel
            preferences[llmBaseUrlKey] = settings.llmBaseUrl
            preferences.markSecret(llmApiKeyKey, settings.llmApiKey)
            preferences[llmModelKey] = settings.llmModel
            preferences[embeddingBaseUrlKey] = settings.embeddingBaseUrl
            preferences.markSecret(embeddingApiKeyKey, settings.embeddingApiKey)
            preferences[embeddingModelKey] = settings.embeddingModel
            preferences[embeddingDimKey] = settings.embeddingDim
            preferences[ttsProviderKey] = settings.normalizedTtsProvider()
            preferences[webSearchEnabledKey] = settings.webSearchEnabled
            preferences[webSearchProviderKey] = settings.webSearchProvider
            preferences[webSearchBaseUrlKey] = settings.webSearchBaseUrl
            preferences.markSecret(webSearchApiKeyKey, settings.webSearchApiKey)
            preferences[webSearchMaxResultsKey] = settings.webSearchMaxResults
            preferences[promptPresetKey] = settings.normalizedPromptPreset()
            preferences[customSystemPromptKey] = settings.customSystemPrompt
        }
    }

    suspend fun updateProviderSettings(transform: (ProviderSettings) -> ProviderSettings) {
        saveProviderSettings(transform(snapshot()))
    }

    suspend fun snapshot(): ProviderSettings =
        providerSettings.first()

    suspend fun saveExternalExportSettings(settings: ExternalExportSettings) {
        secretStore.putOrDelete(NOTION_API_TOKEN_ALIAS, settings.notionApiToken)
        dataStore.edit { preferences ->
            preferences[notionEnabledKey] = settings.notionEnabled
            preferences[notionApiBaseUrlKey] = settings.notionApiBaseUrl
            preferences.markSecret(notionApiTokenKey, settings.notionApiToken)
            preferences[notionParentPageIdKey] = settings.notionParentPageId
            preferences[notionVersionKey] = settings.notionVersion
        }
    }

    suspend fun externalExportSnapshot(): ExternalExportSettings =
        externalExportSettings.first()

    private fun Preferences.toProviderSettings(): ProviderSettings {
        val savedProvider = this[webSearchProviderKey]
        val provider = savedProvider ?: ProviderSettings.WEB_SEARCH_PROVIDER_DUCKDUCKGO
        val savedSearchBaseUrl = this[webSearchBaseUrlKey]
        val webSearchSecret = readSecret(webSearchApiKeyKey, WEB_SEARCH_API_KEY_ALIAS)
        val searchBaseUrl = when {
            savedProvider == null &&
                savedSearchBaseUrl == ProviderSettings.TAVILY_SEARCH_BASE_URL &&
                webSearchSecret.isBlank() ->
                ProviderSettings.DUCKDUCKGO_SEARCH_BASE_URL

            savedSearchBaseUrl.isNullOrBlank() ->
                defaultWebSearchBaseUrl(provider)

            else -> savedSearchBaseUrl
        }
        return ProviderSettings(
            mockMode = this[mockModeKey] ?: BuildConfig.MOCK_MODE_DEFAULT,
            sttBaseUrl = this[sttBaseUrlKey]?.ifBlank { ProviderSettings.LOCAL_STT_BASE_URL }
                ?: ProviderSettings.LOCAL_STT_BASE_URL,
            sttApiKey = readSecret(sttApiKeyKey, STT_API_KEY_ALIAS),
            sttModel = this[sttModelKey]?.ifBlank { ProviderSettings.LOCAL_STT_MODEL }
                ?: ProviderSettings.LOCAL_STT_MODEL,
            llmBaseUrl = this[llmBaseUrlKey].orEmpty(),
            llmApiKey = readSecret(llmApiKeyKey, LLM_API_KEY_ALIAS),
            llmModel = this[llmModelKey].orEmpty(),
            embeddingBaseUrl = this[embeddingBaseUrlKey]?.ifBlank { ProviderSettings.LOCAL_EMBEDDING_BASE_URL }
                ?: ProviderSettings.LOCAL_EMBEDDING_BASE_URL,
            embeddingApiKey = readSecret(embeddingApiKeyKey, EMBEDDING_API_KEY_ALIAS),
            embeddingModel = this[embeddingModelKey]?.ifBlank { ProviderSettings.LOCAL_EMBEDDING_MODEL }
                ?: ProviderSettings.LOCAL_EMBEDDING_MODEL,
            embeddingDim = this[embeddingDimKey]?.takeIf { it > 0 } ?: ProviderSettings.LOCAL_EMBEDDING_DIM,
            ttsProvider = this[ttsProviderKey]?.ifBlank { ProviderSettings.TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE }
                ?: ProviderSettings.TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE,
            webSearchEnabled = this[webSearchEnabledKey] ?: false,
            webSearchProvider = provider,
            webSearchBaseUrl = searchBaseUrl,
            webSearchApiKey = webSearchSecret,
            webSearchMaxResults = this[webSearchMaxResultsKey] ?: ProviderSettings.DEFAULT_WEB_SEARCH_MAX_RESULTS,
            promptPreset = this[promptPresetKey]?.ifBlank { ProviderSettings.PROMPT_PRESET_DIRECT }
                ?: ProviderSettings.PROMPT_PRESET_DIRECT,
            customSystemPrompt = this[customSystemPromptKey].orEmpty()
        )
    }

    private fun Preferences.toExternalExportSettings(): ExternalExportSettings =
        ExternalExportSettings(
            notionEnabled = this[notionEnabledKey] ?: false,
            notionApiBaseUrl = this[notionApiBaseUrlKey]?.ifBlank { ExternalExportSettings.NOTION_API_BASE_URL }
                ?: ExternalExportSettings.NOTION_API_BASE_URL,
            notionApiToken = readSecret(notionApiTokenKey, NOTION_API_TOKEN_ALIAS),
            notionParentPageId = this[notionParentPageIdKey].orEmpty(),
            notionVersion = this[notionVersionKey]?.ifBlank { ExternalExportSettings.NOTION_API_VERSION }
                ?: ExternalExportSettings.NOTION_API_VERSION
        )

    private suspend fun migrateLegacyApiKeysIfNeeded() {
        if (legacySecretsMigrated) return
        legacySecretsMigrated = true
        dataStore.edit { preferences ->
            preferences.migrateLegacySecret(sttApiKeyKey, STT_API_KEY_ALIAS)
            preferences.migrateLegacySecret(llmApiKeyKey, LLM_API_KEY_ALIAS)
            preferences.migrateLegacySecret(embeddingApiKeyKey, EMBEDDING_API_KEY_ALIAS)
            preferences.migrateLegacySecret(webSearchApiKeyKey, WEB_SEARCH_API_KEY_ALIAS)
            preferences.migrateLegacySecret(notionApiTokenKey, NOTION_API_TOKEN_ALIAS)
        }
    }

    private fun saveProviderSecrets(settings: ProviderSettings) {
        secretStore.putOrDelete(STT_API_KEY_ALIAS, settings.sttApiKey)
        secretStore.putOrDelete(LLM_API_KEY_ALIAS, settings.llmApiKey)
        secretStore.putOrDelete(EMBEDDING_API_KEY_ALIAS, settings.embeddingApiKey)
        secretStore.putOrDelete(WEB_SEARCH_API_KEY_ALIAS, settings.webSearchApiKey)
    }

    private fun Preferences.readSecret(key: Preferences.Key<String>, alias: String): String {
        val saved = this[key].orEmpty()
        return when {
            saved == SECRET_MARKER || saved.isBlank() -> secretStore.getSecret(alias)
            else -> saved
        }
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.markSecret(
        key: Preferences.Key<String>,
        value: String
    ) {
        if (value.isBlank()) {
            remove(key)
        } else {
            this[key] = SECRET_MARKER
        }
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.migrateLegacySecret(
        key: Preferences.Key<String>,
        alias: String
    ) {
        val saved = this[key].orEmpty()
        if (saved.isNotBlank() && saved != SECRET_MARKER) {
            secretStore.putSecret(alias, saved)
            this[key] = SECRET_MARKER
        }
    }

    private fun SecretStore.putOrDelete(alias: String, value: String) {
        if (value.isBlank()) {
            deleteSecret(alias)
        } else {
            putSecret(alias, value)
        }
    }

    private companion object {
        private const val SECRET_MARKER = "__secret__:stored"
        private const val STT_API_KEY_ALIAS = "provider.stt.api_key"
        private const val LLM_API_KEY_ALIAS = "provider.llm.api_key"
        private const val EMBEDDING_API_KEY_ALIAS = "provider.embedding.api_key"
        private const val WEB_SEARCH_API_KEY_ALIAS = "provider.web_search.api_key"
        private const val NOTION_API_TOKEN_ALIAS = "external.notion.api_token"
    }
}

