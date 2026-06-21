package com.aiearbudmemory.ui

import com.aiearbudmemory.data.BuiltInDomains
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.OpenQuestionEntity
import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.data.SessionSummaryEntity

internal const val DOMAIN_BUNDLE_EXPORTED_EVENT = "domain_bundle_exported"
internal const val DOMAIN_MARKDOWN_FOLDER_EXPORTED_EVENT = "domain_markdown_folder_exported"
internal const val DOMAIN_MARKDOWN_TREE_EXPORTED_EVENT = "domain_markdown_tree_exported"
internal const val DOMAIN_MARKDOWN_ZIP_SHARED_EVENT = "domain_markdown_zip_shared"
internal const val DOMAIN_MARKDOWN_ZIP_DOCUMENT_SAVED_EVENT = "domain_markdown_zip_document_saved"
internal const val MATERIAL_TEXT_IMPORTED_EVENT = "material_text_imported"
internal const val MATERIAL_STUDY_PLAN_GENERATED_EVENT = "material_study_plan_generated"

internal data class DomainMarkdownBundle(
    val fileName: String,
    val content: String,
    val domainId: String,
    val memoryCount: Int,
    val summaryCount: Int,
    val questionCount: Int,
    val artifactCount: Int
)

internal data class MarkdownExportFile(
    val relativePath: String,
    val content: String
)

internal data class DomainMarkdownFolderExport(
    val directoryName: String,
    val files: List<MarkdownExportFile>,
    val domainId: String,
    val memoryCount: Int,
    val summaryCount: Int,
    val questionCount: Int,
    val artifactCount: Int
)

internal fun MainUiState.toDomainMarkdownBundle(nowMillis: Long = System.currentTimeMillis()): DomainMarkdownBundle {
    val domain = domains.firstOrNull { it.id == activeDomainId }
    val domainName = domain?.name?.takeIf { it.isNotBlank() } ?: BuiltInDomains.DEFAULT_DOMAIN_NAME
    val domainDescription = domain?.description.orEmpty()
    val domainLearningGoal = domain?.learningGoal.orEmpty()
    val domainCurrentQuestion = domain?.currentQuestion.orEmpty()
    val domainKeywords = domain?.keywords.orEmpty()
    val memories = allMemories
        .filter { it.domainId == activeDomainId && !it.isArchived }
        .sortedWith(compareByDescending<com.aiearbudmemory.data.MemoryCardEntity> { it.userPinned }.thenByDescending { it.updatedAt })
    val summaries = sessionSummaries
        .filter { it.domainId == activeDomainId }
        .sortedByDescending { it.updatedAt }
    val questions = openQuestions
        .filter { it.domainId == activeDomainId }
        .sortedByDescending { it.updatedAt }
    val artifacts = outputArtifacts
        .filter { it.domainId == activeDomainId }
        .sortedByDescending { it.updatedAt }

    val content = buildString {
        appendLine("# ${domainName.redactedForDomainBundle()} - AiEarbudMemory 领域资产包")
        appendLine()
        appendLine("> 本文件由 AiEarbudMemory 本地导出生成。分享前请人工检查敏感信息。")
        appendLine()
        appendLine("## 导出信息")
        appendLine()
        appendLine("- 导出时间：$nowMillis")
        appendLine("- 领域 ID：${activeDomainId.redactedForDomainBundle()}")
        appendLine("- 记忆：${memories.size}")
        appendLine("- 摘要：${summaries.size}")
        appendLine("- 开放问题：${questions.size}")
        appendLine("- 成果：${artifacts.size}")
        appendLine()
        appendLine("## 领域")
        appendLine()
        appendLine("- 名称：${domainName.redactedForDomainBundle()}")
        appendLine("- 状态：${domain?.status.orEmpty().redactedForDomainBundle()}")
        appendLine("- 描述：${domainDescription.ifBlank { "未填写" }.redactedForDomainBundle()}")
        appendLine("- 学习目标：${domainLearningGoal.ifBlank { "未填写" }.redactedForDomainBundle()}")
        appendLine("- 当前主问题：${domainCurrentQuestion.ifBlank { "未填写" }.redactedForDomainBundle()}")
        appendLine("- 关键词：${domainKeywords.ifBlank { "未填写" }.redactedForDomainBundle()}")
        appendLine()

        appendLine("## 长期记忆")
        appendLine()
        if (memories.isEmpty()) {
            appendLine("当前领域还没有长期记忆。")
            appendLine()
        } else {
            memories.forEachIndexed { index, memory ->
                appendLine("### ${index + 1}. ${memory.title.redactedForDomainBundle()}")
                appendLine()
                appendLine("- 类型：${memory.type.redactedForDomainBundle()}")
                appendLine("- 置信度：${memory.confidence}")
                appendLine("- 置顶：${if (memory.userPinned) "是" else "否"}")
                appendLine("- 关键词：${memory.keywords.ifBlank { "无" }.redactedForDomainBundle()}")
                appendLine("- 主题：${memory.topics.ifBlank { "无" }.redactedForDomainBundle()}")
                appendLine("- 实体：${memory.entities.ifBlank { "无" }.redactedForDomainBundle()}")
                appendLine("- 来源 turns：${memory.sourceTurnIds.ifBlank { memory.sourceTurnId.orEmpty() }.ifBlank { "无" }.redactedForDomainBundle()}")
                appendLine("- 更新时间：${memory.updatedAt}")
                appendLine()
                appendLine(memory.summary.ifBlank { memory.content }.redactedForDomainBundle())
                if (memory.summary.isNotBlank() && memory.content.isNotBlank() && memory.content != memory.summary) {
                    appendLine()
                    appendLine(memory.content.redactedForDomainBundle())
                }
                appendLine()
            }
        }

        appendLine("## 会话摘要")
        appendLine()
        if (summaries.isEmpty()) {
            appendLine("当前领域还没有会话摘要。")
            appendLine()
        } else {
            summaries.forEachIndexed { index, summary ->
                appendLine("### ${index + 1}. ${summary.title.ifBlank { "未命名摘要" }.redactedForDomainBundle()}")
                appendLine()
                appendLine("- Session：${summary.sessionId.redactedForDomainBundle()}")
                appendLine("- 来源 turns：${summary.sourceTurnIds.ifBlank { "无" }.redactedForDomainBundle()}")
                appendLine("- 更新时间：${summary.updatedAt}")
                appendLine()
                appendLine(summary.summary.redactedForDomainBundle())
                appendBundleList("关键收获", summary.keyTakeaways)
                appendBundleList("开放问题", summary.openQuestions)
                appendBundleList("下一步问题", summary.nextQuestions)
                appendBundleList("下一步行动", summary.nextActions)
                appendLine()
            }
        }

        appendLine("## 开放问题")
        appendLine()
        if (questions.isEmpty()) {
            appendLine("当前领域还没有开放问题。")
            appendLine()
        } else {
            questions.forEachIndexed { index, question ->
                appendLine("### ${index + 1}. ${question.question.redactedForDomainBundle()}")
                appendLine()
                appendLine("- 状态：${question.status.redactedForDomainBundle()}")
                appendLine("- Session：${question.sessionId.orEmpty().ifBlank { "无" }.redactedForDomainBundle()}")
                appendLine("- 来源 turns：${question.sourceTurnIds.ifBlank { "无" }.redactedForDomainBundle()}")
                appendLine("- 更新时间：${question.updatedAt}")
                appendLine()
            }
        }

        appendLine("## 产出物")
        appendLine()
        if (artifacts.isEmpty()) {
            appendLine("当前领域还没有产出物。")
            appendLine()
        } else {
            artifacts.forEachIndexed { index, artifact ->
                appendLine("### ${index + 1}. ${artifact.title.redactedForDomainBundle()}")
                appendLine()
                appendLine("- 类型：${artifact.type.redactedForDomainBundle()}")
                appendLine("- 状态：${artifact.status.redactedForDomainBundle()}")
                appendLine("- 来源 sessions：${artifact.sourceSessionIds.ifBlank { "无" }.redactedForDomainBundle()}")
                appendLine("- 来源 memories：${artifact.sourceMemoryIds.ifBlank { "无" }.redactedForDomainBundle()}")
                appendLine("- 更新时间：${artifact.updatedAt}")
                appendLine()
                appendLine(artifact.content.redactedForDomainBundle())
                appendLine()
            }
        }
    }

    return DomainMarkdownBundle(
        fileName = "aiearbudmemory-domain-${domainName.safeDomainBundleFilePart()}-$nowMillis.md",
        content = content,
        domainId = activeDomainId,
        memoryCount = memories.size,
        summaryCount = summaries.size,
        questionCount = questions.size,
        artifactCount = artifacts.size
    )
}

private fun StringBuilder.appendBundleList(title: String, raw: String) {
    if (raw.isBlank()) return
    appendLine()
    appendLine("**$title**")
    raw.lines()
        .map { it.trim().trimStart('-', '*', ' ', '　') }
        .filter { it.isNotBlank() }
        .forEach { appendLine("- ${it.redactedForDomainBundle()}") }
}

internal fun String.redactedForDomainBundle(): String =
    replace(Regex("(?i)(bearer\\s+)[^\\s,}\\n]+"), "$1<redacted>")
        .replace(Regex("(?i)(api[_-]?key|authorization|token)\\s*[:=]\\s*[^,}\\n\\s]+"), "$1=<redacted>")
        .replace(Regex("sk-[A-Za-z0-9_-]+"), "sk-<redacted>")

private fun String.safeDomainBundleFilePart(): String =
    redactedForDomainBundle()
        .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-")
        .trim('-')
        .ifBlank { "domain" }
        .take(48)

internal fun MainUiState.toObsidianMarkdownFolder(nowMillis: Long = System.currentTimeMillis()): DomainMarkdownFolderExport {
    val snapshot = activeDomainSnapshot()
    val domainName = snapshot.domainName
    val files = mutableListOf<MarkdownExportFile>()
    val memoryFiles = snapshot.memories.mapIndexed { index, memory ->
        "memories/${numberedMarkdownFileName(index, memory.title)}" to memory.toObsidianMemoryMarkdown(domainName)
    }
    val summaryFiles = snapshot.summaries.mapIndexed { index, summary ->
        "summaries/${numberedMarkdownFileName(index, summary.title.ifBlank { "未命名摘要" })}" to summary.toObsidianSummaryMarkdown(domainName)
    }
    val questionFiles = snapshot.questions.mapIndexed { index, question ->
        "questions/${numberedMarkdownFileName(index, question.question.take(48).ifBlank { "开放问题" })}" to question.toObsidianQuestionMarkdown(domainName)
    }
    val artifactFiles = snapshot.artifacts.mapIndexed { index, artifact ->
        "artifacts/${numberedMarkdownFileName(index, artifact.title)}" to artifact.toObsidianArtifactMarkdown(domainName)
    }

    files += MarkdownExportFile(
        relativePath = "index.md",
        content = buildString {
            appendLine("# ${domainName.redactedForDomainBundle()} - AiEarbudMemory Obsidian 包")
            appendLine()
            appendLine("> 本文件夹由 AiEarbudMemory 本地导出生成。导入 Obsidian/Markdown 文件夹前，请人工检查敏感信息。")
            appendLine()
            appendLine("## 领域")
            appendLine()
            appendLine("- 领域 ID：${activeDomainId.redactedForDomainBundle()}")
            appendLine("- 描述：${snapshot.domainDescription.ifBlank { "未填写" }.redactedForDomainBundle()}")
            appendLine("- 学习目标：${snapshot.domainLearningGoal.ifBlank { "未填写" }.redactedForDomainBundle()}")
            appendLine("- 当前主问题：${snapshot.domainCurrentQuestion.ifBlank { "未填写" }.redactedForDomainBundle()}")
            appendLine("- 关键词：${snapshot.domainKeywords.ifBlank { "未填写" }.redactedForDomainBundle()}")
            appendLine("- 导出时间：$nowMillis")
            appendLine()
            appendObsidianIndexSection("长期记忆", memoryFiles)
            appendObsidianIndexSection("会话摘要", summaryFiles)
            appendObsidianIndexSection("开放问题", questionFiles)
            appendObsidianIndexSection("产出物", artifactFiles)
        }
    )
    files += memoryFiles.map { MarkdownExportFile(it.first, it.second) }
    files += summaryFiles.map { MarkdownExportFile(it.first, it.second) }
    files += questionFiles.map { MarkdownExportFile(it.first, it.second) }
    files += artifactFiles.map { MarkdownExportFile(it.first, it.second) }

    return DomainMarkdownFolderExport(
        directoryName = "aiearbudmemory-domain-${domainName.safeDomainBundleFilePart()}-obsidian-$nowMillis",
        files = files,
        domainId = activeDomainId,
        memoryCount = snapshot.memories.size,
        summaryCount = snapshot.summaries.size,
        questionCount = snapshot.questions.size,
        artifactCount = snapshot.artifacts.size
    )
}

private data class ActiveDomainMarkdownSnapshot(
    val domainName: String,
    val domainDescription: String,
    val domainLearningGoal: String,
    val domainCurrentQuestion: String,
    val domainKeywords: String,
    val memories: List<MemoryCardEntity>,
    val summaries: List<SessionSummaryEntity>,
    val questions: List<OpenQuestionEntity>,
    val artifacts: List<OutputArtifactEntity>
)

private fun MainUiState.activeDomainSnapshot(): ActiveDomainMarkdownSnapshot {
    val domain = domains.firstOrNull { it.id == activeDomainId }
    return ActiveDomainMarkdownSnapshot(
        domainName = domain?.name?.takeIf { it.isNotBlank() } ?: BuiltInDomains.DEFAULT_DOMAIN_NAME,
        domainDescription = domain?.description.orEmpty(),
        domainLearningGoal = domain?.learningGoal.orEmpty(),
        domainCurrentQuestion = domain?.currentQuestion.orEmpty(),
        domainKeywords = domain?.keywords.orEmpty(),
        memories = allMemories
            .filter { it.domainId == activeDomainId && !it.isArchived }
            .sortedWith(compareByDescending<MemoryCardEntity> { it.userPinned }.thenByDescending { it.updatedAt }),
        summaries = sessionSummaries
            .filter { it.domainId == activeDomainId }
            .sortedByDescending { it.updatedAt },
        questions = openQuestions
            .filter { it.domainId == activeDomainId }
            .sortedByDescending { it.updatedAt },
        artifacts = outputArtifacts
            .filter { it.domainId == activeDomainId }
            .sortedByDescending { it.updatedAt }
    )
}

private fun StringBuilder.appendObsidianIndexSection(
    title: String,
    files: List<Pair<String, String>>
) {
    appendLine("## $title")
    appendLine()
    if (files.isEmpty()) {
        appendLine("- 暂无")
    } else {
        files.forEach { (path, content) ->
            val label = content.lineSequence().firstOrNull()?.trimStart('#', ' ').orEmpty().ifBlank { path }
            appendLine("- [[${path.removeSuffix(".md")}|${label.redactedForDomainBundle()}]]")
        }
    }
    appendLine()
}

private fun MemoryCardEntity.toObsidianMemoryMarkdown(domainName: String): String =
    buildString {
        appendLine("# ${title.redactedForDomainBundle()}")
        appendLine()
        appendLine("- 类型：${type.redactedForDomainBundle()}")
        appendLine("- 领域：${domainName.redactedForDomainBundle()}")
        appendLine("- 置信度：$confidence")
        appendLine("- 置顶：${if (userPinned) "是" else "否"}")
        appendLine("- 关键词：${keywords.ifBlank { "无" }.redactedForDomainBundle()}")
        appendLine("- 主题：${topics.ifBlank { "无" }.redactedForDomainBundle()}")
        appendLine("- 实体：${entities.ifBlank { "无" }.redactedForDomainBundle()}")
        appendLine("- 来源 turns：${sourceTurnIds.ifBlank { sourceTurnId.orEmpty() }.ifBlank { "无" }.redactedForDomainBundle()}")
        appendLine("- 更新时间：$updatedAt")
        appendLine()
        appendLine("## 摘要")
        appendLine(summary.ifBlank { content }.redactedForDomainBundle())
        if (content.isNotBlank() && content != summary) {
            appendLine()
            appendLine("## 内容")
            appendLine(content.redactedForDomainBundle())
        }
    }

private fun SessionSummaryEntity.toObsidianSummaryMarkdown(domainName: String): String =
    buildString {
        appendLine("# ${title.ifBlank { "未命名摘要" }.redactedForDomainBundle()}")
        appendLine()
        appendLine("- 领域：${domainName.redactedForDomainBundle()}")
        appendLine("- Session：${sessionId.redactedForDomainBundle()}")
        appendLine("- 来源 turns：${sourceTurnIds.ifBlank { "无" }.redactedForDomainBundle()}")
        appendLine("- 更新时间：$updatedAt")
        appendLine()
        appendLine("## 摘要")
        appendLine(summary.redactedForDomainBundle())
        appendBundleList("关键收获", keyTakeaways)
        appendBundleList("开放问题", openQuestions)
        appendBundleList("下一步问题", nextQuestions)
        appendBundleList("下一步行动", nextActions)
    }

private fun OpenQuestionEntity.toObsidianQuestionMarkdown(domainName: String): String =
    buildString {
        appendLine("# ${question.redactedForDomainBundle()}")
        appendLine()
        appendLine("- 领域：${domainName.redactedForDomainBundle()}")
        appendLine("- 状态：${status.redactedForDomainBundle()}")
        appendLine("- Session：${sessionId.orEmpty().ifBlank { "无" }.redactedForDomainBundle()}")
        appendLine("- 来源 turns：${sourceTurnIds.ifBlank { "无" }.redactedForDomainBundle()}")
        appendLine("- 更新时间：$updatedAt")
        appendLine()
        appendLine("## 问题")
        appendLine(question.redactedForDomainBundle())
    }

private fun OutputArtifactEntity.toObsidianArtifactMarkdown(domainName: String): String =
    buildString {
        appendLine("# ${title.redactedForDomainBundle()}")
        appendLine()
        appendLine("- 类型：${type.redactedForDomainBundle()}")
        appendLine("- 领域：${domainName.redactedForDomainBundle()}")
        appendLine("- 状态：${status.redactedForDomainBundle()}")
        appendLine("- 来源 sessions：${sourceSessionIds.ifBlank { "无" }.redactedForDomainBundle()}")
        appendLine("- 来源 memories：${sourceMemoryIds.ifBlank { "无" }.redactedForDomainBundle()}")
        appendLine("- 更新时间：$updatedAt")
        appendLine()
        appendLine(content.redactedForDomainBundle())
    }

private fun numberedMarkdownFileName(index: Int, title: String): String =
    "${(index + 1).toString().padStart(3, '0')}-${title.safeDomainBundleFilePart().ifBlank { "item" }}.md"
