package com.aiearbudmemory.conversation

import android.util.Log
import com.aiearbudmemory.data.BuiltInDomains
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.TurnEntity
import com.aiearbudmemory.diagnostics.AiEarbudLog
import com.aiearbudmemory.providers.ChatMessage
import com.aiearbudmemory.providers.ChatRequest
import com.aiearbudmemory.providers.LlmProvider
import org.json.JSONArray
import org.json.JSONObject

/**
 * Extracts structured memory card drafts from conversation turns.
 *
 * Uses the configured LLM when available; falls back to rule-based extraction.
 */
class MemoryDraftExtractor(
    private val llmProvider: LlmProvider,
    private val llmModelProvider: suspend () -> String = { "mock-short-zh" }
) {

    /** Data class for an in-progress memory draft before user confirmation. */
    data class MemoryDraft(
        val title: String,
        val summary: String,
        val content: String,
        val type: String,
        val keywords: String,
        val topics: String,
        val entities: String,
        val domainId: String,
        val projectTag: String?,
        val sourceTurnIds: List<String>,
        val confidence: Float
    ) {
        val searchText: String
            get() = listOf(title, summary, content, keywords, topics, entities, domainId, projectTag.orEmpty())
                .joinToString(separator = "\n")
    }

    /** Try LLM-based extraction; fall back to rule-based draft. */
    suspend fun extractDraft(
        memoryTurns: List<TurnEntity>,
        type: String,
        domainId: String,
        projectTag: String?
    ): MemoryDraft {
        val content = memoryTurns.toMemoryContent()
        val fallback = content.toFallbackMemoryDraft(type, domainId, projectTag, memoryTurns.map { it.id })
        if (content.isBlank()) return fallback
        val model = runCatching { llmModelProvider() }.getOrElse { "mock-short-zh" }
        val extractedText = runCatching {
            llmProvider.complete(
                ChatRequest(
                    model = model,
                    messages = listOf(
                        ChatMessage(
                            role = "system",
                            content = """
                                You extract durable memory cards for AiEarbudMemory.
                                Output only one JSON object. Do not add markdown.
                                The memory must be factual, concise, and based only on the provided dialogue.
                            """.trimIndent()
                        ),
                        ChatMessage(
                            role = "user",
                            content = """
                                Dialogue to save:
                                $content

                                Requested type: $type
                                Domain id: $domainId
                                Project tag: ${projectTag.orEmpty()}

                                Return JSON with these keys:
                                title: short Chinese title
                                summary: one short Chinese summary sentence
                                content: main durable content, not a raw transcript unless necessary
                                keywords: array of concrete Chinese/English keywords
                                topics: array of broader topics
                                entities: array of projects, products, people, APIs, models, or devices
                                confidence: number from 0.0 to 1.0
                            """.trimIndent()
                        )
                    ),
                    temperature = 0.0,
                    maxTokens = 520
                )
            ).text
        }.getOrElse { error ->
            Log.w(AiEarbudLog.MEMORY, "memory_extract_failed error=${error.safeProviderMessage()}")
            return fallback
        }
        val parsed = extractedText.toMemoryDraftOrNull(fallback)
        if (parsed == null) {
            Log.w(AiEarbudLog.MEMORY, "memory_extract_parse_failed responseChars=${extractedText.length}")
        } else {
            Log.i(
                AiEarbudLog.MEMORY,
                "memory_extract_ok titleChars=${parsed.title.length} keywords=${parsed.keywords.split(',').filter { it.isNotBlank() }.size}"
            )
        }
        return parsed ?: fallback
    }

    /** Compute the domain name for preview display. */
    suspend fun resolveDomainName(domainId: String): String {
        return "" // resolved externally; kept for API consistency
    }

    companion object {
        private const val MEMORY_TITLE_LIMIT = 48
        private const val MEMORY_LIST_LIMIT = 24
    }
}

/** Convert a draft to a user-facing preview. */
internal fun MemoryDraftExtractor.MemoryDraft.toPreview(
    sessionId: String,
    sourceTurnId: String,
    targetMemoryId: String?,
    userPinned: Boolean,
    domainName: String,
    targetMemoryTitle: String?,
    mergeReason: String
): MemorySavePreview =
    MemorySavePreview(
        targetMemoryId = targetMemoryId,
        sourceSessionId = sessionId,
        sourceTurnId = sourceTurnId,
        domainId = domainId,
        title = title,
        summary = summary,
        content = content,
        type = type,
        keywords = keywords,
        topics = topics,
        entities = entities,
        projectTag = projectTag,
        sourceTurnIds = sourceTurnIds,
        confidence = confidence,
        userPinned = userPinned,
        willMerge = targetMemoryId != null,
        domainName = domainName,
        targetMemoryTitle = targetMemoryTitle,
        mergeReason = mergeReason
    )

/** Convert a preview to a short display snippet. */
internal fun MemorySavePreview.toSnippet(): String =
    buildString {
        append(if (willMerge) "待更新：" else "待保存：")
        append(title)
        if (summary.isNotBlank()) append("｜$summary")
        if (keywords.isNotBlank()) append("｜关键词：$keywords")
    }

// ── Private helpers ──────────────────────────────────────────

private fun String.toMemoryTitle(projectTag: String? = null): String {
    val prefix = projectTag?.trim()?.takeIf { it.isNotBlank() }?.let { "项目 $it：" } ?: "对话记忆："
    val head = lineSequence().firstOrNull { it.isNotBlank() }?.afterRoleLabel()?.take(18) ?: "未命名"
    return "$prefix$head"
}

private fun String.toFallbackMemoryDraft(
    type: String,
    domainId: String,
    projectTag: String?,
    sourceTurnIds: List<String>
): MemoryDraftExtractor.MemoryDraft {
    val cleanContent = trim().ifBlank { "用户要求保存当前上下文。" }
    val recentFirstContent = cleanContent
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .toList()
        .asReversed()
        .joinToString(separator = "\n")
    return MemoryDraftExtractor.MemoryDraft(
        title = cleanContent.toMemoryTitle(projectTag),
        summary = cleanContent.memorySummary(),
        content = cleanContent,
        type = type,
        keywords = recentFirstContent.memoryTerms(limit = 32),
        topics = recentFirstContent.memoryTerms(limit = 12),
        entities = recentFirstContent.memoryEntities(),
        domainId = domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID },
        projectTag = projectTag?.trim()?.ifBlank { null },
        sourceTurnIds = sourceTurnIds,
        confidence = 1.0f
    )
}

private fun String.toMemoryDraftOrNull(fallback: MemoryDraftExtractor.MemoryDraft): MemoryDraftExtractor.MemoryDraft? {
    val jsonText = extractJsonObjectText() ?: return null
    val json = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
    val title = json.optString("title").trim().ifBlank { fallback.title }
    val content = json.optString("content").trim().ifBlank { fallback.content }
    return MemoryDraftExtractor.MemoryDraft(
        title = title.take(MEMORY_TITLE_LIMIT),
        summary = json.optString("summary").trim().ifBlank { content.memorySummary() },
        content = content,
        type = json.optString("type").trim().ifBlank { fallback.type },
        keywords = json.optListText("keywords").ifBlank { fallback.keywords },
        topics = json.optListText("topics").ifBlank { fallback.topics },
        entities = json.optListText("entities").ifBlank { fallback.entities },
        domainId = fallback.domainId,
        projectTag = fallback.projectTag,
        sourceTurnIds = fallback.sourceTurnIds,
        confidence = json.optDouble("confidence", fallback.confidence.toDouble()).toFloat().coerceIn(0.0f, 1.0f)
    )
}
