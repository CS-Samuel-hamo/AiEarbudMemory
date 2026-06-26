package com.aiearbudmemory.conversation

import com.aiearbudmemory.data.TurnEntity
import com.aiearbudmemory.data.TurnFtsEntity
import com.aiearbudmemory.memory.stableRowId
import com.aiearbudmemory.providers.ChatMessage
import com.aiearbudmemory.rag.SearchText
import com.aiearbudmemory.voicecommands.VoiceCommandParser
import org.json.JSONArray
import org.json.JSONObject

// ── Constants ────────────────────────────────────────────────

internal const val RECENT_CHAT_CONTEXT_TURN_LIMIT = 8
internal const val RECENT_CHAT_CONTEXT_CHARS_PER_TURN = 500
internal const val MIN_RAG_QUERY_SIGNAL_CHARS = 4
internal const val MIN_HISTORY_SIGNAL_CHARS = 2
internal const val MEMORY_TITLE_LIMIT = 48
internal const val MEMORY_SUMMARY_LIMIT = 240
internal const val MEMORY_LIST_LIMIT = 24
internal const val MATERIAL_STUDY_SOURCE_CHAR_LIMIT = 12_000
internal const val DAY_MILLIS = 24L * 60L * 60L * 1000L

internal val LOW_INFORMATION_UTTERANCES = setOf(
    "嗯", "哦", "啊", "额", "呃",
    "好", "好的", "行", "可以",
    "问一下", "跟我说话"
)

// ── Turn filtering ───────────────────────────────────────────

/** Filter turns to those eligible for memory extraction. */
internal fun List<TurnEntity>.memoryEligibleTurns(): List<TurnEntity> =
    buildList {
        var skipNextAssistantCommandReply = false
        for (turn in this@memoryEligibleTurns) {
            if (turn.content.isBlank()) continue
            if (turn.role == "user") {
                if (VoiceCommandParser.parse(turn.content) != null || ConversationIntentRouter.route(turn.content) != null) {
                    skipNextAssistantCommandReply = true
                } else {
                    skipNextAssistantCommandReply = false
                    add(turn)
                }
            } else if (skipNextAssistantCommandReply) {
                skipNextAssistantCommandReply = false
            } else {
                add(turn)
            }
        }
    }

/** Get the most recent memory-eligible turns after the last command. */
internal fun List<TurnEntity>.recentMemoryTurns(): List<TurnEntity> {
    val lastCommandIndex = indexOfLast { turn ->
        turn.role == "user" && VoiceCommandParser.parse(turn.content) != null
    }
    val recent = if (lastCommandIndex >= 0) drop(lastCommandIndex + 1) else this
    return recent.memoryEligibleTurns().ifEmpty { memoryEligibleTurns() }
}

/** Concatenate turns into a memory-oriented text block. */
internal fun List<TurnEntity>.toMemoryContent(): String =
    joinToString(separator = "\n") { "${it.memoryRoleLabel()}：${it.content.trim()}" }
        .ifBlank { "用户要求保存当前上下文。" }

/** Convert recent turns to compact ChatMessage list for LLM context. */
internal fun List<TurnEntity>.toRecentChatMessages(): List<ChatMessage> =
    asReversed()
        .asSequence()
        .filter { it.role == "user" || it.role == "assistant" }
        .filter { it.content.hasConversationSignal() }
        .take(RECENT_CHAT_CONTEXT_TURN_LIMIT)
        .toList()
        .asReversed()
        .map {
            ChatMessage(
                role = if (it.role == "assistant") "assistant" else "user",
                content = it.content.trim().take(RECENT_CHAT_CONTEXT_CHARS_PER_TURN)
            )
        }

// ── Signal detection ─────────────────────────────────────────

internal fun String.hasRetrievalSignal(): Boolean =
    normalizedSignal().length >= MIN_RAG_QUERY_SIGNAL_CHARS

internal fun String.hasConversationSignal(): Boolean {
    val signal = normalizedSignal()
    if (signal.length < MIN_HISTORY_SIGNAL_CHARS) return false
    return signal !in LOW_INFORMATION_UTTERANCES
}

internal fun String.normalizedSignal(): String =
    lowercase()
        .replace(Regex("[\\s\\p{Punct}，。！？、；：,.!?;:~…“”‘’（）()【】\\[\\]《》<>-]+"), "")

// ── Label / role helpers ─────────────────────────────────────

internal fun TurnEntity.memoryRoleLabel(): String =
    if (role == "assistant") "助手" else "用户"

internal fun String.afterRoleLabel(): String =
    trim()
        .removePrefix("用户：")
        .removePrefix("助手：")
        .trim()

// ── Memory text extraction ────────────────────────────────────

internal fun String.memorySummary(): String =
    lineSequence()
        .map { it.afterRoleLabel().trim() }
        .filter { it.isNotBlank() }
        .joinToString(separator = "；")
        .take(MEMORY_SUMMARY_LIMIT)

internal fun String.memoryTerms(limit: Int): String =
    Regex("[\\u4e00-\\u9fff]+|[A-Za-z][A-Za-z0-9_+-]*|\\d+")
        .findAll(this)
        .flatMap { match ->
            val value = match.value.trim()
            if (value.any { it in '一'..'鿿' }) {
                value.cjkMemoryTerms()
            } else {
                sequenceOf(value)
            }
        }
        .filter { it.length >= 2 }
        .distinct()
        .take(limit)
        .joinToString(separator = ", ")

internal fun String.cjkMemoryTerms(): Sequence<String> = sequence {
    if (length <= 12) yield(this@cjkMemoryTerms)
    for (size in minOf(6, length) downTo 2) {
        for (start in 0..length - size) {
            yield(substring(start, start + size))
        }
    }
}

internal fun String.memoryEntities(): String =
    Regex("[A-Za-z][A-Za-z0-9_+-]*|[\\u4e00-\\u9fff]{2,}(?:AI|API|SDK|TTS|STT|RAG|LLM)?")
        .findAll(this)
        .map { it.value.trim() }
        .filter { it.length >= 2 }
        .distinct()
        .take(MEMORY_LIST_LIMIT)
        .joinToString(separator = ", ")

// ── Markdown helpers ─────────────────────────────────────────

internal fun String.toBulletItems(): List<String> =
    lines()
        .flatMap { it.split('；', ';') }
        .map { it.trim().trimStart('-', '•', '*').trim() }
        .filter { it.length >= 2 }

internal fun List<String>.toMarkdownBullets(emptyFallback: String): String =
    if (isEmpty()) emptyFallback
    else joinToString(separator = "\n") { "- $it" }

// ── JSON / text extraction ────────────────────────────────────

internal fun JSONObject.optListText(name: String): String {
    val value = opt(name) ?: return ""
    val items = when (value) {
        is JSONArray -> (0 until value.length()).mapNotNull { index ->
            value.optString(index).trim().takeIf { it.isNotBlank() }
        }
        is String -> value.split(',', '，', ';', '；', '\n', '|').map { it.trim() }
        else -> emptyList()
    }
    return items
        .filter { it.length >= 2 }
        .distinct()
        .take(MEMORY_LIST_LIMIT)
        .joinToString(separator = ", ")
}

internal fun String.extractJsonObjectText(): String? {
    val start = indexOf('{')
    val end = lastIndexOf('}')
    if (start < 0 || end <= start) return null
    return substring(start, end + 1)
}

internal fun String.extractMemoryIds(): List<String> =
    Regex("\"([^\"]+)\"")
        .findAll(this)
        .map { it.groupValues[1] }
        .toList()

// ── Security ─────────────────────────────────────────────────

internal fun Throwable.safeProviderMessage(): String =
    (message ?: this::class.java.simpleName)
        .take(220)
        .replace(Regex("(?i)(bearer\\s+)[^\\s,}\\n]+"), "$1<redacted>")
        .replace(Regex("(?i)(api[_-]?key|authorization|token)\\s*[:=]\\s*[^,}\\n\\s]+"), "$1=<redacted>")
        .replace(Regex("sk-[A-Za-z0-9_-]+"), "sk-<redacted>")
        .replace(Regex("tvly-[A-Za-z0-9_-]+"), "tvly-<redacted>")

// ── TurnEntity → FTS ─────────────────────────────────────────

fun TurnEntity.toFts(): TurnFtsEntity =
    TurnFtsEntity(
        rowId = stableRowId(id),
        turnId = id,
        content = SearchText.document(content),
        role = SearchText.document(role)
    )
