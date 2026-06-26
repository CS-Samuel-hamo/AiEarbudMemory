package com.aiearbudmemory.conversation

import android.util.Log
import com.aiearbudmemory.data.BuiltInDomains
import com.aiearbudmemory.data.DomainDao
import com.aiearbudmemory.data.DomainEntity
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.OpenQuestionDao
import com.aiearbudmemory.data.OpenQuestionEntity
import com.aiearbudmemory.data.OutputArtifactDao
import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.data.SessionDao
import com.aiearbudmemory.data.SessionSummaryDao
import com.aiearbudmemory.data.SessionSummaryEntity
import com.aiearbudmemory.data.TurnEntity
import com.aiearbudmemory.diagnostics.AiEarbudLog
import com.aiearbudmemory.materials.MaterialStudyPlanner
import com.aiearbudmemory.memory.MemoryRepository
import com.aiearbudmemory.providers.ChatMessage
import com.aiearbudmemory.providers.ChatRequest
import com.aiearbudmemory.providers.LlmProvider
import com.aiearbudmemory.rag.toSnippets
import java.util.UUID

/**
 * Generates output artifacts (study notes, question trees, weekly reviews, etc.).
 */
class ArtifactGenerator(
    private val outputArtifactDao: OutputArtifactDao,
    private val openQuestionDao: OpenQuestionDao,
    private val sessionSummaryDao: SessionSummaryDao,
    private val domainDao: DomainDao?,
    private val sessionDao: SessionDao,
    private val memoryRepository: MemoryRepository,
    private val llmProvider: LlmProvider,
    private val llmModelProvider: suspend () -> String,
    private val clock: () -> Long,
    private val materialStudyPlanner: MaterialStudyPlanner = MaterialStudyPlanner
) {
    suspend fun generateOutputArtifact(
        sessionId: String,
        type: String,
        options: ArtifactGenerationOptions = ArtifactGenerationOptions()
    ): OutputArtifactEntity {
        val session = sessionDao.getById(sessionId) ?: error("Session not found")
        val domainId = session.domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        val summary = sessionSummaryDao.getForSession(sessionId) ?: error("Session has no summary")
        val sourceMemories = memoryRepository.hybridSearch(
            query = listOf(summary.title, summary.summary, summary.keyTakeaways, summary.openQuestions)
                .joinToString("\n"),
            limit = 5,
            domainId = domainId
        )
        val turns = sessionDao.let {
            // turns are fetched from TurnDao externally
            emptyList<TurnEntity>()
        }
        val artifactType = type.normalizeArtifactType()
        val fallback = buildArtifactFallback(artifactType, summary, emptyList(), sourceMemories, options)
        val model = runCatching { llmModelProvider() }.getOrElse { "mock-short-zh" }
        val generated = runCatching {
            llmProvider.complete(
                ChatRequest(
                    model = model,
                    messages = listOf(
                        ChatMessage(
                            role = "system",
                            content = """
                                You create a Markdown learning artifact for AiEarbudMemory.
                                The artifact is user-facing, concise, structured, and source-grounded.
                                Follow the user's output options exactly.
                                Do not claim web facts not present in the supplied context.
                            """.trimIndent()
                        ),
                        ChatMessage(
                            role = "user",
                            content = """
                                Artifact type: $artifactType

                                Output options:
                                ${options.promptText()}

                                Session summary:
                                ${summary.summary}

                                Key takeaways:
                                ${summary.keyTakeaways}

                                Open questions:
                                ${summary.openQuestions}

                                Relevant memory:
                                ${sourceMemories.toSnippets().joinToString("\n")}

                                Dialogue:
                                ${summary.summary}
                            """.trimIndent()
                        )
                    ),
                    temperature = 0.2,
                    maxTokens = 1200
                )
            ).text.trim()
        }.getOrDefault("")
        val content = generated.takeIf { it.length >= 40 } ?: fallback
        val now = clock()
        val artifact = OutputArtifactEntity(
            id = UUID.randomUUID().toString(),
            domainId = domainId,
            type = artifactType,
            title = artifactTitle(artifactType, summary.title),
            content = content,
            sourceSessionIds = sessionId,
            sourceMemoryIds = sourceMemories.joinToString(",") { it.id },
            status = "draft",
            createdAt = now,
            updatedAt = now
        )
        outputArtifactDao.upsert(artifact)
        return artifact
    }
}

// ── Helper functions ───────────────────────────────────────────

internal fun String.normalizeArtifactType(): String {
    val value = trim().lowercase()
    return when {
        value.contains("question") || value.contains("问题") -> "question_tree"
        value.contains("note") || value.contains("笔记") -> "study_note"
        value.contains("map") || value.contains("地图") -> "industry_map"
        value.contains("decision") || value.contains("决策") -> "decision_memo"
        value.contains("review") || value.contains("复盘") -> "weekly_review"
        value.contains("draft") || value.contains("草稿") -> "article_draft"
        value.contains("action") || value.contains("行动") -> "action_plan"
        else -> "study_note"
    }
}

internal fun artifactTitle(type: String, summaryTitle: String): String =
    "${artifactTypeLabel(type)}：${summaryTitle.ifBlank { "未命名主题" }.take(32)}"

internal fun artifactTypeLabel(type: String): String =
    when (type) {
        "question_tree" -> "问题树"
        "industry_map" -> "行业地图"
        "decision_memo" -> "决策备忘录"
        "weekly_review" -> "周复盘"
        "article_draft" -> "文章草稿"
        "action_plan" -> "行动计划"
        else -> "学习笔记"
    }

internal fun String.toPromptLabel(): String =
    when (this) {
        ArtifactGenerationOptions.DEPTH_BRIEF -> "brief and selective"
        ArtifactGenerationOptions.DEPTH_DETAILED -> "detailed and source-rich"
        ArtifactGenerationOptions.PURPOSE_RESEARCH -> "research and analysis"
        ArtifactGenerationOptions.PURPOSE_OUTPUT -> "external output or draft"
        ArtifactGenerationOptions.PURPOSE_LEARNING -> "learning and retention"
        else -> "standard"
    }

internal fun ArtifactGenerationOptions.toMarkdownSummary(): String =
    """
    - 深度：${normalizedDepth.toChineseOptionLabel()}
    - 用途：${normalizedPurpose.toChineseOptionLabel()}
    - 反方观点/风险：${if (includeContrarian) "包含" else "不强制"}
    - 下一步行动：${if (includeActions) "包含" else "不强制"}
    """.trimIndent()

internal fun String.toChineseOptionLabel(): String =
    when (this) {
        ArtifactGenerationOptions.DEPTH_BRIEF -> "简洁"
        ArtifactGenerationOptions.DEPTH_DETAILED -> "详细"
        ArtifactGenerationOptions.PURPOSE_RESEARCH -> "研究分析"
        ArtifactGenerationOptions.PURPOSE_OUTPUT -> "对外产出"
        ArtifactGenerationOptions.PURPOSE_LEARNING -> "学习复习"
        else -> "标准"
    }

internal fun buildArtifactFallback(
    type: String,
    summary: SessionSummaryEntity,
    turns: List<TurnEntity>,
    memories: List<MemoryCardEntity>,
    options: ArtifactGenerationOptions
): String {
    val sourceNotes = memories.take(5).joinToString(separator = "\n") { memory ->
        val note = memory.summary.ifBlank { memory.content.take(80) }
        "- ${memory.title}：$note"
    }
    return if (type == "question_tree") {
        """
        # ${artifactTitle(type, summary.title)}

        ## 核心问题
        ${summary.title}

        ## 已知结论
        ${summary.keyTakeaways.ifBlank { "- 暂无明确结论" }}

        ## 产出要求
        ${options.toMarkdownSummary()}

        ## 待深挖问题
        ${summary.openQuestions.ifBlank { "- 下一步继续追问底层变量" }}

        ${if (options.includeContrarian) "## 反方观点与风险\n- 当前问题树可能遗漏外部资料验证和真实用户反馈。\n" else ""}

        ## 下一步问题
        ${summary.nextQuestions.ifBlank { "- 继续拆解关键约束和反方观点" }}

        ## 来源
        - Session: ${summary.sessionId}
        ${if (sourceNotes.isNotBlank()) sourceNotes else "- 暂无长期记忆来源"}
        """.trimIndent()
    } else {
        """
        # ${artifactTitle(type, summary.title)}

        ## 摘要
        ${summary.summary}

        ## 关键收获
        ${summary.keyTakeaways.ifBlank { "- 暂无" }}

        ## 产出要求
        ${options.toMarkdownSummary()}

        ## 开放问题
        ${summary.openQuestions.ifBlank { "- 暂无" }}

        ${if (options.includeContrarian) "## 反方观点与风险\n- 当前成果只基于本轮对话和本地记忆，需要继续验证关键假设。\n" else ""}

        ${if (options.includeActions) "## 下一步\n${summary.nextActions.ifBlank { "- 继续学习并复盘" }}\n" else ""}

        ## 对话来源
        ${turns.takeLast(8).joinToString(separator = "\n") { "- ${it.memoryRoleLabel()}：${it.content.take(100)}" }}

        ## 记忆来源
        ${if (sourceNotes.isNotBlank()) sourceNotes else "- 暂无长期记忆来源"}
        """.trimIndent()
    }
}

internal fun buildWeeklyReviewQuery(
    domain: DomainEntity?,
    summaries: List<SessionSummaryEntity>,
    questions: List<OpenQuestionEntity>,
    artifacts: List<OutputArtifactEntity>,
    domainId: String
): String =
    buildString {
        appendLine(domain?.name.orEmpty())
        appendLine(domain?.learningGoal.orEmpty())
        appendLine(domain?.currentQuestion.orEmpty())
        summaries.take(8).forEach {
            appendLine(it.title)
            appendLine(it.summary)
            appendLine(it.keyTakeaways)
            appendLine(it.openQuestions)
        }
        questions.take(12).forEach { appendLine(it.question) }
        artifacts.take(8).forEach {
            appendLine(it.title)
            appendLine(it.content.take(300))
        }
        appendLine(domainId)
    }.trim()

internal fun buildWeeklyReviewFallback(
    domain: DomainEntity?,
    domainId: String,
    days: Int,
    summaries: List<SessionSummaryEntity>,
    questions: List<OpenQuestionEntity>,
    sourceArtifacts: List<OutputArtifactEntity>,
    memories: List<MemoryCardEntity>,
    options: ArtifactGenerationOptions
): String {
    val domainName = domain?.name?.takeIf { it.isNotBlank() } ?: "当前领域"
    val takeaways = summaries
        .flatMap { it.keyTakeaways.toBulletItems() }
        .distinct()
        .take(8)
    val nextActions = summaries
        .flatMap { it.nextActions.toBulletItems() }
        .distinct()
        .take(6)
    val openQuestionItems = (
        questions.map { it.question } +
            summaries.flatMap { it.openQuestions.toBulletItems() } +
            summaries.flatMap { it.nextQuestions.toBulletItems() }
        )
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()
        .take(10)
    val memoryNotes = memories.take(6).map { memory ->
        val note = memory.summary.ifBlank { memory.content.take(90) }
        "${memory.title}：$note"
    }
    return """
        # 周复盘：$domainName

        ## 复盘范围
        - 时间窗口：最近 ${days.coerceAtLeast(1)} 天
        - 领域 ID：$domainId
        - 会话摘要：${summaries.size}
        - 开放问题：${questions.size}
        - 近期成果：${sourceArtifacts.size}
        - 相关长期记忆：${memories.size}

        ## 产出要求
        ${options.toMarkdownSummary()}

        ## 本周推进
        ${summaries.take(6).joinToString(separator = "\n") { "- ${it.title}：${it.summary.take(120)}" }.ifBlank { "- 本周还没有可用摘要；建议先完成一次学习并点击“总结本轮”。" }}

        ## 关键收获
        ${takeaways.toMarkdownBullets("- 暂无明确收获；下一轮应先沉淀摘要或确认长期记忆。")}

        ## 资产变化
        - 新近成果：${sourceArtifacts.take(5).joinToString(" / ") { "${artifactTypeLabel(it.type)}《${it.title}》" }.ifBlank { "暂无" }}
        - 可调用记忆：${memoryNotes.toMarkdownBullets("- 暂无相关长期记忆")}

        ## 未解决问题
        ${openQuestionItems.toMarkdownBullets("- 暂无开放问题；建议在下一轮总结时生成下一步问题。")}

        ## 下周最小行动
        ${nextActions.toMarkdownBullets("- 选择一个开放问题继续问答，并在结束后生成学习笔记或问题树。")}

        ## 风险与缺口
        ${if (options.includeContrarian) "- 如果本周摘要少于 2 条，复盘可能只反映局部对话。\n- 如果长期记忆为空，后续回答主要依赖 session summary，而不是稳定 memory。\n- 本复盘只基于本地领域资产，不代表外部资料已交叉验证。" else "- 未强制展开反方观点或风险。"}

        ## 来源
        - Session summaries: ${summaries.joinToString(",") { it.sessionId }.ifBlank { "无" }}
        - Memories: ${memories.joinToString(",") { it.id }.ifBlank { "无" }}
        - Artifacts: ${sourceArtifacts.joinToString(",") { it.id }.ifBlank { "无" }}
    """.trimIndent()
}
