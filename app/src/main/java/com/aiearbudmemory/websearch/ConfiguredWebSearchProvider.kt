package com.aiearbudmemory.websearch

import android.os.SystemClock
import android.util.Log
import com.aiearbudmemory.diagnostics.AiEarbudLog
import com.aiearbudmemory.settings.ProviderConfigException
import com.aiearbudmemory.settings.ProviderSettings
import com.aiearbudmemory.settings.SearchProviderConfig
import com.aiearbudmemory.settings.SettingsRepository
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class ConfiguredWebSearchProvider(
    private val settingsRepository: SettingsRepository,
    private val mockProvider: WebSearchProvider = MockWebSearchProvider()
) : WebSearchProvider {
    override suspend fun search(request: WebSearchRequest): WebSearchResult {
        val settings = settingsRepository.snapshot()
        if (!settings.webSearchEnabled) {
            throw ProviderConfigException("联网搜索未开启，请在设置页打开 Web Search。")
        }
        if (settings.mockMode) {
            Log.d(AiEarbudLog.SEARCH, "configured_search route=mock queryChars=${request.query.length}")
            return mockProvider.search(request)
        }
        val config = settings.requireWebSearchConfig()
        Log.d(AiEarbudLog.SEARCH, "configured_search route=http provider=${config.provider} maxResults=${config.maxResults}")
        return when (config.provider) {
            ProviderSettings.WEB_SEARCH_PROVIDER_TAVILY -> TavilyWebSearchProvider(config).search(request.copy(maxResults = config.maxResults))
            ProviderSettings.WEB_SEARCH_PROVIDER_BRAVE -> BraveWebSearchProvider(config).search(request.copy(maxResults = config.maxResults))
            ProviderSettings.WEB_SEARCH_PROVIDER_DUCKDUCKGO -> DuckDuckGoInstantAnswerProvider(config).search(request.copy(maxResults = config.maxResults))
            else -> throw ProviderConfigException("Unsupported web search provider: ${config.provider}")
        }
    }
}

class MockWebSearchProvider : WebSearchProvider {
    override suspend fun search(request: WebSearchRequest): WebSearchResult =
        WebSearchResult(
            query = request.query,
            answer = "模拟联网搜索结果：${request.query}",
            hits = listOf(
                WebSearchHit(
                    title = "模拟来源 A：${request.query}",
                    url = "https://example.com/aiearbudmemory/search-a",
                    snippet = "模拟搜索来源 A 提到 ${request.keywords.joinToString(" ")}，用于离线测试联网搜索流程。",
                    score = 0.91
                ),
                WebSearchHit(
                    title = "模拟来源 B：${request.query}",
                    url = "https://docs.example.org/aiearbudmemory/search-b",
                    snippet = "模拟搜索来源 B 独立确认 ${request.query} 的相关信息。",
                    score = 0.86
                )
            )
        )
}

class TavilyWebSearchProvider(
    private val config: SearchProviderConfig
) : WebSearchProvider {
    override suspend fun search(request: WebSearchRequest): WebSearchResult =
        withContext(Dispatchers.IO) {
            val startedAt = SystemClock.elapsedRealtime()
            val body = JSONObject()
                .put("api_key", config.apiKey)
                .put("query", request.query)
                .put("search_depth", "basic")
                .put("include_answer", false)
                .put("include_raw_content", false)
                .put("max_results", request.maxResults.coerceIn(1, 10))

            val response = postJson(config.resolveSearchEndpoint(), body)
            val json = JSONObject(response)
            val hits = json.optJSONArray("results")
                ?.toObjectList()
                ?.map { item ->
                    WebSearchHit(
                        title = item.optString("title").trim(),
                        url = item.optString("url").trim(),
                        snippet = item.optString("content").trim(),
                        score = item.optDoubleOrNull("score")
                    )
                }
                .orEmpty()
            if (hits.isEmpty()) {
                Log.w(AiEarbudLog.SEARCH, "http_search_empty queryChars=${request.query.length}")
            } else {
                Log.i(
                    AiEarbudLog.SEARCH,
                    "http_search_success queryChars=${request.query.length} hits=${hits.size} elapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
                )
            }
            WebSearchResult(
                query = json.optString("query").ifBlank { request.query },
                hits = hits,
                answer = json.optString("answer").takeIf { it.isNotBlank() }
            )
        }

    private fun postJson(url: URL, body: JSONObject): String {
        var lastIoException: IOException? = null
        repeat(2) { attempt ->
            try {
                return postJsonOnce(url, body, attempt + 1)
            } catch (error: IOException) {
                lastIoException = error
                Log.w(AiEarbudLog.SEARCH, "search_io_retry attempt=${attempt + 1} error=${error.safeMessage()}")
                if (attempt == 1) throw error
            }
        }
        throw lastIoException ?: ProviderConfigException("Web search request failed.")
    }

    private fun postJsonOnce(url: URL, body: JSONObject, attempt: Int): String {
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 30_000
            readTimeout = 45_000
            doOutput = true
            useCaches = false
            setRequestProperty("Authorization", "Bearer ${config.apiKey}")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "AiEarbudMemory/0.1")
        }
        return try {
            Log.d(AiEarbudLog.SEARCH, "search_request attempt=$attempt bytes=${body.toString().length}")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val responseCode = connection.responseCode
            val responseBody = if (responseCode in 200..299) {
                connection.inputStream.bufferedReader().use { it.readText() }
            } else {
                connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            }
            if (responseCode !in 200..299) {
                throw ProviderConfigException("Web search returned HTTP $responseCode: ${responseBody.safeProviderError()}")
            }
            responseBody
        } finally {
            connection.disconnect()
        }
    }

    private fun SearchProviderConfig.resolveSearchEndpoint(): URL {
        val base = baseUrl.trim().trimEnd('/')
        return if (base.endsWith("/search")) URL(base) else URL("$base/search")
    }
}

class DuckDuckGoInstantAnswerProvider(
    private val config: SearchProviderConfig
) : WebSearchProvider {
    override suspend fun search(request: WebSearchRequest): WebSearchResult =
        withContext(Dispatchers.IO) {
            val startedAt = SystemClock.elapsedRealtime()
            val url = config.resolveInstantAnswerEndpoint(request.query)
            val json = JSONObject(getText(url))
            val hits = buildList {
                val abstractText = json.optString("AbstractText").trim()
                val abstractUrl = json.optString("AbstractURL").trim()
                val heading = json.optString("Heading").trim().ifBlank { request.query }
                if (abstractText.isNotBlank() || abstractUrl.isNotBlank()) {
                    add(
                        WebSearchHit(
                            title = heading,
                            url = abstractUrl.ifBlank { "https://duckduckgo.com/?q=${request.query.urlEncode()}" },
                            snippet = abstractText.ifBlank { json.optString("Abstract").trim() },
                            score = 0.7
                        )
                    )
                }
                addAll(json.optJSONArray("Results").toDuckDuckGoHits())
                addAll(json.optJSONArray("RelatedTopics").toDuckDuckGoHits())
            }
                .filter { it.title.isNotBlank() || it.snippet.isNotBlank() }
                .distinctBy { it.url.ifBlank { "${it.title}:${it.snippet}" } }
                .take(request.maxResults.coerceIn(1, 10))

            Log.i(
                AiEarbudLog.SEARCH,
                "duckduckgo_search_success queryChars=${request.query.length} hits=${hits.size} elapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
            )
            WebSearchResult(
                query = request.query,
                hits = hits,
                answer = json.optString("AbstractText").trim().takeIf { it.isNotBlank() }
            )
        }

    private fun SearchProviderConfig.resolveInstantAnswerEndpoint(query: String): URL {
        val base = baseUrl.trim().trimEnd('/').ifBlank { ProviderSettings.DUCKDUCKGO_SEARCH_BASE_URL }
        return URL("$base/?q=${query.urlEncode()}&format=json&no_html=1&skip_disambig=1")
    }
}

class BraveWebSearchProvider(
    private val config: SearchProviderConfig
) : WebSearchProvider {
    override suspend fun search(request: WebSearchRequest): WebSearchResult =
        withContext(Dispatchers.IO) {
            val startedAt = SystemClock.elapsedRealtime()
            val url = config.resolveBraveSearchEndpoint(request)
            val response = getText(
                url = url,
                headers = mapOf(
                    "X-Subscription-Token" to config.apiKey,
                    "Accept" to "application/json"
                )
            )
            val json = JSONObject(response)
            val hits = json.optJSONObject("web")
                ?.optJSONArray("results")
                ?.toObjectList()
                ?.map { item ->
                    WebSearchHit(
                        title = item.optString("title").trim(),
                        url = item.optString("url").trim(),
                        snippet = item.optString("description").trim(),
                        score = null
                    )
                }
                .orEmpty()
                .take(request.maxResults.coerceIn(1, 10))
            Log.i(
                AiEarbudLog.SEARCH,
                "brave_search_success queryChars=${request.query.length} hits=${hits.size} elapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
            )
            WebSearchResult(query = request.query, hits = hits)
        }

    private fun SearchProviderConfig.resolveBraveSearchEndpoint(request: WebSearchRequest): URL {
        val base = baseUrl.trim().trimEnd('/').ifBlank { ProviderSettings.BRAVE_SEARCH_BASE_URL }
        val count = request.maxResults.coerceIn(1, 10)
        return URL("$base/res/v1/web/search?q=${request.query.urlEncode()}&count=$count")
    }
}

private fun JSONArray.toObjectList(): List<JSONObject> =
    (0 until length()).map { getJSONObject(it) }

private fun JSONArray?.toDuckDuckGoHits(): List<WebSearchHit> {
    if (this == null) return emptyList()
    val hits = mutableListOf<WebSearchHit>()
    for (index in 0 until length()) {
        val item = optJSONObject(index) ?: continue
        val nested = item.optJSONArray("Topics")
        if (nested != null) {
            hits += nested.toDuckDuckGoHits()
            continue
        }
        val text = item.optString("Text").trim()
        val firstUrl = item.optString("FirstURL").trim()
        if (text.isBlank() && firstUrl.isBlank()) continue
        hits += WebSearchHit(
            title = text.substringBefore(" - ").take(120).ifBlank { firstUrl },
            url = firstUrl.ifBlank { "https://duckduckgo.com" },
            snippet = text,
            score = 0.5
        )
    }
    return hits
}

private fun getText(url: URL, headers: Map<String, String> = emptyMap()): String {
    val connection = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 30_000
        readTimeout = 45_000
        useCaches = false
        setRequestProperty("User-Agent", "AiEarbudMemory/0.1")
        headers.forEach { (key, value) -> setRequestProperty(key, value) }
    }
    return try {
        val responseCode = connection.responseCode
        val responseBody = if (responseCode in 200..299) {
            connection.inputStream.bufferedReader().use { it.readText() }
        } else {
            connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        }
        if (responseCode !in 200..299) {
            throw ProviderConfigException("Web search returned HTTP $responseCode: ${responseBody.safeProviderError()}")
        }
        responseBody
    } finally {
        connection.disconnect()
    }
}

private fun JSONObject.optDoubleOrNull(name: String): Double? =
    if (has(name) && !isNull(name)) optDouble(name) else null

private fun String.safeProviderError(): String =
    take(500)
        .replace(Regex("(?i)(api[_-]?key|authorization|token)[^,}\\n]*"), "$1=<redacted>")
        .replace(Regex("tvly-[A-Za-z0-9_-]+"), "tvly-<redacted>")

private fun Throwable.safeMessage(): String =
    (message ?: this::class.java.simpleName)
        .take(220)
        .replace(Regex("tvly-[A-Za-z0-9_-]+"), "tvly-<redacted>")

private fun String.urlEncode(): String =
    URLEncoder.encode(this, Charsets.UTF_8.name())
