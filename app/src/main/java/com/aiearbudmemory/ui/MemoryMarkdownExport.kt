package com.aiearbudmemory.ui

import com.aiearbudmemory.conversation.SendTextResult
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.TurnEntity
import com.aiearbudmemory.voice.TurnAssemblyDecision
import com.aiearbudmemory.voicecommands.VoiceCommandIntent

// ── ViewModel helpers ──────────────────────────────────────────

internal fun TurnAssemblyDecision.logLabel(): String =
    when (this) {
        is TurnAssemblyDecision.Ignore -> "ignore:$reason"
        is TurnAssemblyDecision.Hold -> "hold:$reason"
        is TurnAssemblyDecision.Send -> "send:$reason"
    }

internal fun List<String>.toActiveMemoryId(previous: String?): String? =
    when {
        isEmpty() -> null
        size == 1 -> first()
        previous != null && previous in this -> previous
        else -> null
    }

internal fun SendTextResult.clearsPendingMemoryRecall(): Boolean =
    commandIntent == VoiceCommandIntent.SelectMemoryContext ||
        commandIntent == VoiceCommandIntent.ClearContext ||
        commandIntent == VoiceCommandIntent.DisableMemory

// ── Memory export helpers ──────────────────────────────────────

internal fun List<MemoryCardEntity>.memoryExportFileName(): String {
    val title = firstOrNull()?.title
        ?.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-")
        ?.trim('-')
        ?.take(36)
        ?.ifBlank { null }
        ?: "selected-memories"
    return "aiearbudmemory-$title-${System.currentTimeMillis()}.md"
}

internal fun MemoryCardEntity.safeMemoryMarkdownFileName(): String {
    val safeTitle = title
        .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-")
        .trim('-')
        .take(48)
        .ifBlank { id.take(8) }
    return "$safeTitle.md"
}

fun String.toMemoryExportTemplateLabel(): String =
    when (this) {
        MEMORY_EXPORT_TEMPLATE_STUDY_NOTE -> "学习笔记"
        MEMORY_EXPORT_TEMPLATE_QUESTION_TREE -> "问题树"
        MEMORY_EXPORT_TEMPLATE_ACTION_PLAN -> "行动清单"
        else -> "原始 Markdown"
    }

internal fun MemoryCardEntity.sourceTurnIdList(): List<String> =
    listOf(sourceTurnIds, sourceTurnId.orEmpty())
        .flatMap { it.split(',', '，', ';', '；', '\n', '|') }
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()

internal fun List<MemoryCardEntity>.toSelectedMemoryMarkdown(
    template: String,
    sourceTurnsByMemory: Map<String, List<TurnEntity>> = emptyMap()
): String =
    when (template) {
        MEMORY_EXPORT_TEMPLATE_STUDY_NOTE -> toStudyNoteMarkdown(sourceTurnsByMemory)
        MEMORY_EXPORT_TEMPLATE_QUESTION_TREE -> toQuestionTreeMarkdown(sourceTurnsByMemory)
        MEMORY_EXPORT_TEMPLATE_ACTION_PLAN -> toActionPlanMarkdown(sourceTurnsByMemory)
        else -> toRawMemoryMarkdown(sourceTurnsByMemory)
    }

internal fun List<MemoryCardEntity>.toLlmExportContext(
    sourceTurnsByMemory: Map<String, List<TurnEntity>>
): String =
    joinToString(separator = "\n\n") { memory ->
        buildString {
            appendLine("## Memory: ${memory.title}")
            appendLine("type: ${memory.type}")
            if (memory.summary.isNotBlank()) appendLine("summary: ${memory.summary}")
            if (memory.keywords.isNotBlank()) appendLine("keywords: ${memory.keywords}")
            if (memory.topics.isNotBlank()) appendLine("topics: ${memory.topics}")
            if (memory.entities.isNotBlank()) appendLine("entities: ${memory.entities}")
            appendLine("content:")
            appendLine(memory.content.compactForMarkdown(1200))
            val turns = sourceTurnsByMemory[memory.id].orEmpty()
            if (turns.isNotEmpty()) {
                appendLine("source_dialogue:")
                turns.take(12).forEach { turn ->
                    appendLine("- ${turn.role}: ${turn.content.compactForMarkdown(360)}")
                }
            }
        }
    }

internal fun List<MemoryCardEntity>.toRawMemoryMarkdown(
    sourceTurnsByMemory: Map<String, List<TurnEntity>>
): String =
    buildString {
        appendLine("# AiEarbudMemory 记忆导出")
        appendLine()
        appendLine("- 导出时间：${System.currentTimeMillis()}")
        appendLine("- 记忆数量：$size")
        appendLine("- 整理格式：原始 Markdown")
        appendLine()
        this@toRawMemoryMarkdown.forEachIndexed { index, memory ->
            appendLine("## ${index + 1}. ${memory.title}")
            appendLine()
            appendLine("- 类型：${memory.type}")
            if (memory.summary.isNotBlank()) appendLine("- 摘要：${memory.summary}")
            if (memory.keywords.isNotBlank()) appendLine("- 关键词：${memory.keywords}")
            if (memory.topics.isNotBlank()) appendLine("- 主题：${memory.topics}")
            if (memory.entities.isNotBlank()) appendLine("- 实体：${memory.entities}")
            appendLine("- 更新：${memory.updatedAt}")
            appendLine()
            appendLine(memory.content)
            appendMemorySourceDialogue(
                memory = memory,
                sourceTurns = sourceTurnsByMemory[memory.id].orEmpty(),
                sourceRequested = sourceTurnsByMemory.containsKey(memory.id)
            )
            appendLine()
        }
    }

internal fun List<MemoryCardEntity>.toStudyNoteMarkdown(
    sourceTurnsByMemory: Map<String, List<TurnEntity>>
): String =
    buildString {
        appendLine("# 学习笔记：所选记忆")
        appendLine()
        appendLine("- 记忆数量：$size")
        appendLine("- 生成方式：本地模板整理")
        appendLine()
        this@toStudyNoteMarkdown.forEachIndexed { index, memory ->
            appendLine("## ${index + 1}. ${memory.title}")
            appendLine()
            appendLine("### 核心摘要")
            appendLine(memory.summary.ifBlank { memory.content.compactForMarkdown(360) })
            appendLine()
            appendLine("### 主要内容")
            appendLine(memory.content)
            if (memory.keywords.isNotBlank() || memory.topics.isNotBlank()) {
                appendLine()
                appendLine("### 关键词与主题")
                if (memory.keywords.isNotBlank()) appendLine("- 关键词：${memory.keywords}")
                if (memory.topics.isNotBlank()) appendLine("- 主题：${memory.topics}")
            }
            appendMemorySourceDialogue(
                memory = memory,
                sourceTurns = sourceTurnsByMemory[memory.id].orEmpty(),
                sourceRequested = sourceTurnsByMemory.containsKey(memory.id)
            )
            appendLine()
        }
    }

internal fun List<MemoryCardEntity>.toQuestionTreeMarkdown(
    sourceTurnsByMemory: Map<String, List<TurnEntity>>
): String =
    buildString {
        appendLine("# 问题树：所选记忆")
        appendLine()
        appendLine("- 记忆数量：$size")
        appendLine("- 生成方式：本地模板整理")
        appendLine()
        this@toQuestionTreeMarkdown.forEachIndexed { index, memory ->
            appendLine("## ${index + 1}. ${memory.title}")
            appendLine()
            appendLine("- 核心问题：${memory.summary.ifBlank { memory.title }}")
            appendLine("- 已知内容：${memory.content.compactForMarkdown(520)}")
            if (memory.keywords.isNotBlank()) appendLine("- 相关关键词：${memory.keywords}")
            appendLine()
            appendLine("### 可继续追问")
            appendLine("- 这个结论的依据和边界条件是什么？")
            appendLine("- 有没有反例、替代解释或需要交叉验证的地方？")
            appendLine("- 下一步最低成本的验证动作是什么？")
            appendMemorySourceDialogue(
                memory = memory,
                sourceTurns = sourceTurnsByMemory[memory.id].orEmpty(),
                sourceRequested = sourceTurnsByMemory.containsKey(memory.id)
            )
            appendLine()
        }
    }

internal fun List<MemoryCardEntity>.toActionPlanMarkdown(
    sourceTurnsByMemory: Map<String, List<TurnEntity>>
): String =
    buildString {
        appendLine("# 行动清单：所选记忆")
        appendLine()
        appendLine("- 记忆数量：$size")
        appendLine("- 生成方式：本地模板整理")
        appendLine()
        this@toActionPlanMarkdown.forEachIndexed { index, memory ->
            appendLine("## ${index + 1}. ${memory.title}")
            appendLine()
            appendLine("### 背景")
            appendLine(memory.summary.ifBlank { memory.content.compactForMarkdown(360) })
            appendLine()
            appendLine("### 下一步行动")
            appendLine("- 确认这条记忆是否仍然准确。")
            appendLine("- 针对关键词补充资料或继续提问：${memory.keywords.ifBlank { memory.title }}")
            appendLine("- 把可执行结论整理成一条新的行动或输出草稿。")
            appendLine()
            appendLine("### 待验证")
            appendLine("- 来源是否充分。")
            appendLine("- 是否存在反例、过期信息或执行成本被低估。")
            appendMemorySourceDialogue(
                memory = memory,
                sourceTurns = sourceTurnsByMemory[memory.id].orEmpty(),
                sourceRequested = sourceTurnsByMemory.containsKey(memory.id)
            )
            appendLine()
        }
    }

internal fun StringBuilder.appendMemorySourceDialogue(
    memory: MemoryCardEntity,
    sourceTurns: List<TurnEntity>,
    sourceRequested: Boolean
) {
    if (!sourceRequested) return
    appendLine()
    appendLine("### 来源原始对话")
    if (sourceTurns.isNotEmpty()) {
        sourceTurns.forEach { turn ->
            appendLine("- ${turn.role}: ${turn.content.compactForMarkdown(700)}")
        }
    } else {
        val sourceIds = memory.sourceTurnIdList()
        if (sourceIds.isEmpty()) {
            appendLine("- 未记录来源 turn。")
        } else {
            appendLine("- 本机未找到来源原文，来源 turn：${sourceIds.joinToString(",")}")
        }
    }
}

internal fun String.compactForMarkdown(maxChars: Int): String {
    val compact = trim().replace(Regex("\\s+"), " ")
    return if (compact.length <= maxChars) compact else compact.take(maxChars).trimEnd() + "..."
}

internal fun List<MemoryCardEntity>.toSelectedMemoryMarkdown(includeSource: Boolean): String =
    buildString {
        appendLine("# AiEarbudMemory 记忆导出")
        appendLine()
        appendLine("- 导出时间：${System.currentTimeMillis()}")
        appendLine("- 记忆数量：$size")
        appendLine()
        this@toSelectedMemoryMarkdown.forEachIndexed { index, memory ->
            appendLine("## ${index + 1}. ${memory.title}")
            appendLine()
            appendLine("- 类型：${memory.type}")
            if (memory.summary.isNotBlank()) appendLine("- 摘要：${memory.summary}")
            if (memory.keywords.isNotBlank()) appendLine("- 关键词：${memory.keywords}")
            if (memory.topics.isNotBlank()) appendLine("- 主题：${memory.topics}")
            if (memory.entities.isNotBlank()) appendLine("- 实体：${memory.entities}")
            appendLine("- 更新：${memory.updatedAt}")
            appendLine()
            appendLine(memory.content)
            if (includeSource) {
                val source = memory.sourceTurnIds.ifBlank { memory.sourceTurnId.orEmpty() }
                if (source.isNotBlank()) {
                    appendLine()
                    appendLine("来源 turn：$source")
                }
            }
            appendLine()
        }
    }
