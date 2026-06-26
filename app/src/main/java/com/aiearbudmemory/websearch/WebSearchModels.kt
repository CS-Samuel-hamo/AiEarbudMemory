package com.aiearbudmemory.websearch

import java.net.URI
import java.util.Locale

interface WebSearchProvider {
    suspend fun search(request: WebSearchRequest): WebSearchResult
}

data class WebSearchRequest(
    val query: String,
    val keywords: List<String>,
    val maxResults: Int = 5
)

data class WebSearchResult(
    val query: String,
    val hits: List<WebSearchHit>,
    val answer: String? = null
)

data class WebSearchHit(
    val title: String,
    val url: String,
    val snippet: String,
    val score: Double? = null
) {
    val domain: String
        get() = runCatching {
            URI(url).host.orEmpty().removePrefix("www.")
        }.getOrDefault("")
}

data class WebSearchPlan(
    val originalText: String,
    val query: String,
    val keywords: List<String>
)

data class WebSearchSummary(
    val query: String,
    val keywords: List<String>,
    val sourceCount: Int,
    val independentDomains: Int,
    val crossVerified: Boolean
) {
    val statusText: String
        get() = if (crossVerified) {
            "已交叉验证 $independentDomains 个独立来源"
        } else {
            "来源有限，需谨慎"
        }
}

data class WebSearchContext(
    val plan: WebSearchPlan,
    val hits: List<WebSearchHit>,
    val answer: String?,
    val independentDomains: Int,
    val crossVerified: Boolean
) {
    val summary: WebSearchSummary
        get() = WebSearchSummary(
            query = plan.query,
            keywords = plan.keywords,
            sourceCount = hits.size,
            independentDomains = independentDomains,
            crossVerified = crossVerified
        )

    fun toPromptContext(): String =
        buildString {
            appendLine("Live web search context for this turn only. Do not store it as long-term memory.")
            appendLine("User search query: ${plan.query}")
            if (plan.keywords.isNotEmpty()) {
                appendLine("Keywords: ${plan.keywords.joinToString(", ")}")
            }
            appendLine(
                "Cross-check: ${if (crossVerified) "verified across $independentDomains independent domains" else "limited; fewer than 2 independent domains"}."
            )
            answer?.takeIf { it.isNotBlank() }?.let {
                appendLine("Provider answer draft: ${it.take(MAX_ANSWER_CHARS)}")
            }
            appendLine("Sources:")
            hits.forEachIndexed { index, hit ->
                appendLine("[${index + 1}] ${hit.title.take(MAX_TITLE_CHARS)}")
                appendLine("Domain: ${hit.domain.ifBlank { "unknown" }}")
                appendLine("URL: ${hit.url}")
                appendLine("Snippet: ${hit.snippet.take(MAX_SNIPPET_CHARS)}")
            }
            appendLine("Answer in Chinese. For web-dependent facts, cite source numbers like [1] and say when evidence is limited.")
        }

    fun toSnippets(): List<String> =
        hits.mapIndexed { index, hit ->
            buildString {
                append("[${index + 1}] ${hit.domain.ifBlank { "unknown" }}：${hit.title.take(60)}")
                if (hit.url.isNotBlank()) append("\n${hit.url}")
                if (hit.snippet.isNotBlank()) append("\n${hit.snippet.take(140)}")
            }
        }

    private companion object {
        const val MAX_ANSWER_CHARS = 300
        const val MAX_TITLE_CHARS = 120
        const val MAX_SNIPPET_CHARS = 320
    }
}

object WebSearchVerifier {
    fun verify(plan: WebSearchPlan, result: WebSearchResult): WebSearchContext {
        val rankedHits = result.hits
            .filter { it.url.isNotBlank() && (it.title.isNotBlank() || it.snippet.isNotBlank()) }
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<WebSearchHit> { it.matchedKeywordCount(plan.keywords) }
                    .thenByDescending { it.score ?: 0.0 }
                    .thenBy { it.domain }
            )
            .take(5)
        val independentDomains = rankedHits
            .map { it.domain.lowercase(Locale.US) }
            .filter { it.isNotBlank() }
            .distinct()
            .size
        return WebSearchContext(
            plan = plan,
            hits = rankedHits,
            answer = result.answer,
            independentDomains = independentDomains,
            crossVerified = independentDomains >= 2 && rankedHits.size >= 2
        )
    }
}

private fun WebSearchHit.matchedKeywordCount(keywords: List<String>): Int {
    val haystack = "$title $snippet".lowercase(Locale.ROOT)
    return keywords.count { keyword ->
        keyword.isNotBlank() && haystack.contains(keyword.lowercase(Locale.ROOT))
    }
}
