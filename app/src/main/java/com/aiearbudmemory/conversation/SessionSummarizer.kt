package com.aiearbudmemory.conversation

import com.aiearbudmemory.data.DomainEntity
import com.aiearbudmemory.data.OpenQuestionEntity
import com.aiearbudmemory.data.SessionSummaryEntity
import org.json.JSONObject

// ── Session summary fallback generation ───────────────────────

internal fun String.toFallbackSessionSummary(
    sessionId: String,
    domainId: String,
    sourceTurnIds: List<String>,
    now: Long
): SessionSummaryEntity {
    val clean = trim().ifBlank { "本轮还没有足够内容形成学习摘要。" }
    val lines = clean.lineSequence()
        .map { it.afterRoleLabel().trim() }
        .filter { it.isNotBlank() }
        .toList()
    val title = lines.firstOrNull()?.take(32) ?: "学习摘要"
    val takeaways = lines.takeLast(5).joinToString(separator = "\n") { "- ${it.take(120)}" }
    val questions = lines
        .filter { it.contains("？") || it.contains("?") || it.contains("怎么") || it.contains("为什么") }
        .takeLast(5)
        .ifEmpty { listOf("下一步继续追问这个领域的底层变量。") }
        .joinToString(separator = "\n") { "- ${it.take(120)}" }
    return SessionSummaryEntity(
        id = "summary:$sessionId",
        sessionId = sessionId,
        domainId = domainId,
        title = title,
        summary = clean.memorySummary().ifBlank { clean.take(240) },
        keyTakeaways = takeaways.ifBlank { "- 本轮主要围绕当前领域继续学习。" },
        openQuestions = questions,
        nextQuestions = questions,
        nextActions = "- 选择一个开放问题继续深挖\n- 必要时生成学习笔记或问题树",
        sourceTurnIds = sourceTurnIds.joinToString(","),
        createdAt = now,
        updatedAt = now
    )
}

internal fun String.toSessionSummaryOrNull(fallback: SessionSummaryEntity): SessionSummaryEntity? {
    val jsonText = extractJsonObjectText() ?: return null
    val json = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
    val title = json.optString("title").trim().ifBlank { fallback.title }
    val summary = json.optString("summary").trim().ifBlank { fallback.summary }
    return fallback.copy(
        title = title.take(48),
        summary = summary.take(600),
        keyTakeaways = json.optBulletListText("key_takeaways").ifBlank { fallback.keyTakeaways },
        openQuestions = json.optBulletListText("open_questions").ifBlank { fallback.openQuestions },
        nextQuestions = json.optBulletListText("next_questions").ifBlank { fallback.nextQuestions },
        nextActions = json.optBulletListText("next_actions").ifBlank { fallback.nextActions }
    )
}

internal fun SessionSummaryEntity.toOpenQuestions(now: Long): List<OpenQuestionEntity> =
    openQuestions
        .split('\n')
        .map { it.trim().trimStart('-', '•').trim() }
        .filter { it.length >= 4 }
        .distinct()
        .take(12)
        .mapIndexed { index, question ->
            OpenQuestionEntity(
                id = "$id:question:$index",
                domainId = domainId,
                sessionId = sessionId,
                summaryId = id,
                question = question,
                status = "open",
                sourceTurnIds = sourceTurnIds,
                createdAt = now,
                updatedAt = now
            )
        }

internal fun buildContinueLastQuery(
    summary: SessionSummaryEntity?,
    questions: List<OpenQuestionEntity>,
    domainId: String
): String =
    buildString {
        appendLine(summary?.title.orEmpty())
        appendLine(summary?.summary.orEmpty())
        appendLine(summary?.keyTakeaways.orEmpty())
        appendLine(summary?.openQuestions.orEmpty())
        appendLine(summary?.nextQuestions.orEmpty())
        questions.take(5).forEach { appendLine(it.question) }
        appendLine(domainId)
    }.trim()

internal fun SessionSummaryEntity.toRestoreSnippet(): String =
    buildString {
        append("摘要：$title")
        if (summary.isNotBlank()) append(" / ${summary.take(120)}")
        if (nextQuestions.isNotBlank()) append(" / 下一步：${nextQuestions.take(120)}")
    }

internal fun openQuestionRestoreStatus(status: String): String =
    when (status) {
        "in_progress" -> "进行中"
        "open" -> "待深挖"
        else -> status.ifBlank { "问题" }
    }

internal fun SessionSummaryEntity.toPromptContext(): String =
    """
    Recent learning session summary:
    - title: $title
    - summary: $summary
    - key takeaways:
    $keyTakeaways
    - open questions:
    $openQuestions
    - suggested next questions:
    $nextQuestions

    Use this as continuity for the current domain. It is a session summary, not long-term memory.
    """.trimIndent()

internal fun DomainEntity.toPromptContext(): String =
    buildString {
        appendLine("Current learning domain:")
        appendLine("- name: $name")
        if (description.isNotBlank()) appendLine("- description: $description")
        if (learningGoal.isNotBlank()) appendLine("- learning goal: $learningGoal")
        if (currentQuestion.isNotBlank()) appendLine("- current question: $currentQuestion")
        if (keywords.isNotBlank()) appendLine("- keywords: $keywords")
        appendLine()
        appendLine("Use this domain context to stay within the user's current learning scope.")
    }.trim()

internal fun JSONObject.optBulletListText(name: String): String {
    val raw = optListText(name)
    return raw
        .split(',', '，', ';', '；', '\n', '|')
        .map { it.trim().trimStart('-', '•').trim() }
        .filter { it.length >= 2 }
        .distinct()
        .take(12)
        .joinToString(separator = "\n") { "- $it" }
}

internal fun SessionSummaryEntity.toWeeklyReviewSnippet(): String =
    buildString {
        appendLine("### $title")
        appendLine(summary)
        if (keyTakeaways.isNotBlank()) appendLine("Key takeaways:\n$keyTakeaways")
        if (openQuestions.isNotBlank()) appendLine("Open questions:\n$openQuestions")
        if (nextActions.isNotBlank()) appendLine("Next actions:\n$nextActions")
    }.trim()
