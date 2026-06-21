package com.aiearbudmemory.conversation

import android.os.SystemClock
import android.util.Log
import com.aiearbudmemory.data.BuiltInDomains
import com.aiearbudmemory.data.DomainDao
import com.aiearbudmemory.data.DomainEntity
import com.aiearbudmemory.data.OpenQuestionDao
import com.aiearbudmemory.data.OpenQuestionEntity
import com.aiearbudmemory.data.OutputArtifactDao
import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.data.SessionDao
import com.aiearbudmemory.data.SessionEntity
import com.aiearbudmemory.data.SessionSummaryDao
import com.aiearbudmemory.data.SessionSummaryEntity
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.RagEventDao
import com.aiearbudmemory.data.TurnDao
import com.aiearbudmemory.data.TurnEntity
import com.aiearbudmemory.data.TurnFtsEntity
import com.aiearbudmemory.diagnostics.AiEarbudLog
import com.aiearbudmemory.memory.MemoryRepository
import com.aiearbudmemory.memory.stableRowId
import com.aiearbudmemory.materials.MaterialStudyPlanner
import com.aiearbudmemory.providers.ChatMessage
import com.aiearbudmemory.providers.ChatRequest
import com.aiearbudmemory.providers.LlmProvider
import com.aiearbudmemory.rag.RagRetriever
import com.aiearbudmemory.rag.toPromptContext
import com.aiearbudmemory.rag.toSnippets
import com.aiearbudmemory.rag.SearchText
import com.aiearbudmemory.voicecommands.ParsedVoiceCommand
import com.aiearbudmemory.voicecommands.VoiceCommandIntent
import com.aiearbudmemory.voicecommands.VoiceCommandParser
import com.aiearbudmemory.websearch.WebSearchContext
import com.aiearbudmemory.websearch.WebSearchPlanner
import com.aiearbudmemory.websearch.WebSearchProvider
import com.aiearbudmemory.websearch.WebSearchRequest
import com.aiearbudmemory.websearch.WebSearchSummary
import com.aiearbudmemory.websearch.WebSearchVerifier
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

data class SendTextResult(
    val userTurn: TurnEntity,
    val assistantTurn: TurnEntity,
    val commandIntent: VoiceCommandIntent?,
    val ragMemoryCount: Int,
    val injectedMemorySnippets: List<String> = emptyList(),
    val webSearchSummary: WebSearchSummary? = null,
    val webSearchSnippets: List<String> = emptyList(),
    val pendingMemorySave: MemorySavePreview? = null,
    val workflowIntent: ConversationWorkflowIntent? = null,
    val generatedArtifact: OutputArtifactEntity? = null
)

data class MemorySavePreview(
    val targetMemoryId: String?,
    val sourceSessionId: String,
    val sourceTurnId: String,
    val domainId: String,
    val title: String,
    val summary: String,
    val content: String,
    val type: String,
    val keywords: String,
    val topics: String,
    val entities: String,
    val projectTag: String?,
    val sourceTurnIds: List<String>,
    val confidence: Float,
    val userPinned: Boolean,
    val willMerge: Boolean,
    val domainName: String = "",
    val targetMemoryTitle: String? = null,
    val mergeReason: String = "",
    val futureUse: String = "未来在同一领域回答相关问题时，会作为长期记忆候选被检索调用。"
)

data class ContinueLastSessionResult(
    val session: SessionEntity,
    val summarySnippet: String?,
    val memorySnippets: List<String>,
    val questionSnippets: List<String>
)

data class MaterialStudyPlanGenerationResult(
    val artifact: OutputArtifactEntity,
    val questionCount: Int,
    val usedLlm: Boolean
)

data class ArtifactGenerationOptions(
    val depth: String = DEPTH_STANDARD,
    val purpose: String = PURPOSE_LEARNING,
    val includeContrarian: Boolean = true,
    val includeActions: Boolean = true
) {
    val normalizedDepth: String
        get() = when (depth) {
            DEPTH_BRIEF, DEPTH_DETAILED -> depth
            else -> DEPTH_STANDARD
        }

    val normalizedPurpose: String
        get() = when (purpose) {
            PURPOSE_RESEARCH, PURPOSE_OUTPUT -> purpose
            else -> PURPOSE_LEARNING
        }

    fun promptText(): String =
        buildString {
            appendLine("Output depth: ${normalizedDepth.toPromptLabel()}.")
            appendLine("Primary purpose: ${normalizedPurpose.toPromptLabel()}.")
            appendLine("Include strongest counterargument or risk section: ${if (includeContrarian) "yes" else "no"}.")
            appendLine("Include concrete next actions: ${if (includeActions) "yes" else "no"}.")
        }.trim()

    companion object {
        const val DEPTH_BRIEF = "brief"
        const val DEPTH_STANDARD = "standard"
        const val DEPTH_DETAILED = "detailed"
        const val PURPOSE_LEARNING = "learning"
        const val PURPOSE_RESEARCH = "research"
        const val PURPOSE_OUTPUT = "output"
    }
}

class ConversationRepository(
    private val sessionDao: SessionDao,
    private val turnDao: TurnDao,
    private val memoryRepository: MemoryRepository,
    private val ragRetriever: RagRetriever,
    private val llmProvider: LlmProvider,
    private val domainDao: DomainDao? = null,
    private val sessionSummaryDao: SessionSummaryDao? = null,
    private val openQuestionDao: OpenQuestionDao? = null,
    private val outputArtifactDao: OutputArtifactDao? = null,
    private val webSearchProvider: WebSearchProvider? = null,
    private val ragEventDao: RagEventDao? = null,
    private val llmModelProvider: suspend () -> String = { "mock-short-zh" },
    private val systemPromptProvider: suspend () -> String = { "" },
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val disabledMemorySessions = mutableSetOf<String>()
    private val manualMemoryIdsBySession = mutableMapOf<String, List<String>>()

    suspend fun createDebugSession(domainId: String = BuiltInDomains.DEFAULT_DOMAIN_ID): SessionEntity {
        ensureDefaultDomain()
        val now = clock()
        val cleanDomainId = domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        domainDao?.markActive(cleanDomainId, now)
        val session = SessionEntity(
            id = UUID.randomUUID().toString(),
            domainId = cleanDomainId,
            title = "学习会话",
            source = "text",
            startedAt = now,
            endedAt = null,
            summary = "AiEarbudMemory learning session",
            createdMemoryCount = 0
        )
        sessionDao.upsert(session)
        return session
    }

    suspend fun continueFromOpenQuestion(
        domainId: String,
        question: String
    ): SessionEntity {
        ensureDefaultDomain()
        val cleanDomainId = domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        val cleanQuestion = question.trim().ifBlank { "继续深挖当前领域问题" }
        val now = clock()
        domainDao?.getById(cleanDomainId)?.let { domain ->
            domainDao.upsert(
                domain.copy(
                    currentQuestion = cleanQuestion,
                    updatedAt = now,
                    lastActiveAt = now
                )
            )
        }
        val session = createDebugSession(cleanDomainId).copy(
            title = "深挖：${cleanQuestion.take(32)}",
            summary = "Continue from open question"
        )
        sessionDao.upsert(session)
        val assistantTurn = createTurn(
            sessionId = session.id,
            role = "assistant",
            content = "继续深挖这个问题：$cleanQuestion\n我会沿用当前领域的摘要和相关记忆。你可以先说你的判断，也可以直接问下一层原因。",
            providerKind = "local-command",
            providerModel = "open-question"
        )
        turnDao.insertWithFts(assistantTurn, assistantTurn.toFts())
        return session
    }

    fun observeTurns(sessionId: String): Flow<List<TurnEntity>> =
        turnDao.observeTurns(sessionId)

    suspend fun summarizeSession(sessionId: String): SessionSummaryEntity {
        ensureDefaultDomain()
        val dao = sessionSummaryDao ?: error("Session summary storage is unavailable")
        val session = sessionDao.getById(sessionId) ?: error("Session not found")
        val turns = turnDao.getTurnsForSession(sessionId).memoryEligibleTurns()
        val sourceTurnIds = turns.map { it.id }
        val domainId = session.domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        val content = turns.toMemoryContent()
        val fallback = content.toFallbackSessionSummary(sessionId, domainId, sourceTurnIds, clock())
        val summary = if (content.isBlank()) {
            fallback
        } else {
            val model = runCatching { llmModelProvider() }.getOrElse { "mock-short-zh" }
            val extracted = runCatching {
                llmProvider.complete(
                    ChatRequest(
                        model = model,
                        messages = listOf(
                            ChatMessage(
                                role = "system",
                                content = """
                                    You summarize a learning session for AiEarbudMemory.
                                    Output only one JSON object. Do not add markdown.
                                    Keep it concise and based only on the dialogue.
                                """.trimIndent()
                            ),
                            ChatMessage(
                                role = "user",
                                content = """
                                    Dialogue:
                                    $content

                                    Return JSON keys:
                                    title: short Chinese title
                                    summary: 1-3 Chinese sentences
                                    key_takeaways: array of important takeaways
                                    open_questions: array of unresolved questions
                                    next_questions: array of good next questions
                                    next_actions: array of concrete next actions
                                """.trimIndent()
                            )
                        ),
                        temperature = 0.0,
                        maxTokens = 700
                    )
                ).text
            }.getOrNull()
            extracted?.toSessionSummaryOrNull(fallback) ?: fallback
        }
        dao.upsert(summary)
        sessionDao.updateSummary(sessionId, summary.title, summary.summary)
        openQuestionDao?.upsertAll(summary.toOpenQuestions(clock()))
        Log.i(AiEarbudLog.MEMORY, "session_summary_saved session=${sessionId.take(8)} domain=$domainId titleChars=${summary.title.length}")
        return summary
    }

    suspend fun continueLastSession(domainId: String): SessionEntity {
        return continueLastSessionWithContext(domainId).session
    }

    suspend fun continueLastSessionWithContext(domainId: String): ContinueLastSessionResult {
        ensureDefaultDomain()
        val cleanDomainId = domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        val latestSummary = sessionSummaryDao?.latestForDomain(cleanDomainId)
        val activeQuestions = openQuestionDao?.listAll()
            .orEmpty()
            .filter { it.domainId == cleanDomainId && it.status != "archived" && it.status != "resolved" }
            .take(5)
        val restoreQuery = buildContinueLastQuery(latestSummary, activeQuestions, cleanDomainId)
        val sourceMemories = if (restoreQuery.isBlank()) {
            memoryRepository.hybridSearch(cleanDomainId, limit = 3, domainId = cleanDomainId)
        } else {
            memoryRepository.hybridSearch(restoreQuery, limit = 3, domainId = cleanDomainId)
        }
        memoryRepository.markUsed(sourceMemories.map { it.id })
        val session = createDebugSession(cleanDomainId).copy(
            title = latestSummary?.let { "继续：${it.title}" } ?: "新学习会话",
            summary = latestSummary?.summary ?: "No previous summary"
        )
        sessionDao.upsert(session)
        val restoreText = latestSummary?.let {
            buildString {
                append("已恢复上次学习：${it.title}。")
                append("\n摘要：${it.summary.take(160)}")
                if (it.nextQuestions.isNotBlank()) append("\n下一步可以问：${it.nextQuestions.take(160)}")
                if (activeQuestions.isNotEmpty()) {
                    append("\n待深挖问题：")
                    append(activeQuestions.take(3).joinToString(" / ") { question -> question.question.take(60) })
                }
                if (sourceMemories.isNotEmpty()) {
                    append("\n已带入相关记忆：")
                    append(sourceMemories.take(3).joinToString(" / ") { memory -> memory.title.take(32) })
                }
            }
        } ?: "当前领域还没有可恢复的摘要，我们可以从一个新问题开始。"
        val assistantTurn = createTurn(
            sessionId = session.id,
            role = "assistant",
            content = restoreText,
            providerKind = "local-command",
            providerModel = "continue-last"
        )
        turnDao.insertWithFts(assistantTurn, assistantTurn.toFts())
        return ContinueLastSessionResult(
            session = session,
            summarySnippet = latestSummary?.toRestoreSnippet(),
            memorySnippets = sourceMemories.toSnippets(),
            questionSnippets = activeQuestions.take(5).map { "${openQuestionRestoreStatus(it.status)}：${it.question}" }
        )
    }

    suspend fun generateWeeklyReviewArtifact(
        sessionId: String,
        days: Int = 7,
        options: ArtifactGenerationOptions = ArtifactGenerationOptions()
    ): OutputArtifactEntity {
        ensureDefaultDomain()
        val dao = outputArtifactDao ?: error("Output artifact storage is unavailable")
        val session = sessionDao.getById(sessionId) ?: error("Session not found")
        val domainId = session.domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        val now = clock()
        val since = now - days.coerceAtLeast(1) * DAY_MILLIS
        val domain = domainDao?.getById(domainId)
        val summaries = sessionSummaryDao?.listAll()
            .orEmpty()
            .filter { it.domainId == domainId && it.updatedAt >= since }
            .sortedByDescending { it.updatedAt }
            .ifEmpty {
                sessionSummaryDao?.latestForDomain(domainId)?.let { listOf(it) }.orEmpty()
            }
        val questions = openQuestionDao?.listAll()
            .orEmpty()
            .filter { it.domainId == domainId && it.status != "archived" && it.updatedAt >= since }
            .sortedByDescending { it.updatedAt }
        val sourceArtifacts = dao.listAll()
            .filter { it.domainId == domainId && it.type != "weekly_review" && it.updatedAt >= since }
            .sortedByDescending { it.updatedAt }
        val query = buildWeeklyReviewQuery(domain, summaries, questions, sourceArtifacts, domainId)
        val sourceMemories = memoryRepository.hybridSearch(
            query = query,
            limit = 8,
            domainId = domainId
        )
        val fallback = buildWeeklyReviewFallback(
            domain = domain,
            domainId = domainId,
            days = days,
            summaries = summaries,
            questions = questions,
            sourceArtifacts = sourceArtifacts,
            memories = sourceMemories,
            options = options
        )
        val model = runCatching { llmModelProvider() }.getOrElse { "mock-short-zh" }
        val generated = runCatching {
            llmProvider.complete(
                ChatRequest(
                    model = model,
                    messages = listOf(
                        ChatMessage(
                            role = "system",
                            content = """
                                You create a weekly review artifact for AiEarbudMemory.
                                It must be Markdown, practical, and grounded only in the supplied domain assets.
                                Separate progress, durable learnings, unresolved questions, next actions, and review risks.
                                Follow the user's output options exactly.
                                Do not invent web facts or claim external validation.
                            """.trimIndent()
                        ),
                        ChatMessage(
                            role = "user",
                            content = """
                                Review window: last ${days.coerceAtLeast(1)} days

                                Output options:
                                ${options.promptText()}

                                ${domain?.toPromptContext().orEmpty()}

                                Session summaries:
                                ${summaries.joinToString("\n\n") { it.toWeeklyReviewSnippet() }}

                                Active open questions:
                                ${questions.take(12).joinToString("\n") { "- [${it.status}] ${it.question}" }}

                                Recent output artifacts:
                                ${sourceArtifacts.take(8).joinToString("\n") { "- ${artifactTypeLabel(it.type)}: ${it.title}" }}

                                Relevant long-term memories:
                                ${sourceMemories.toSnippets().joinToString("\n")}
                            """.trimIndent()
                        )
                    ),
                    temperature = 0.2,
                    maxTokens = 1600
                )
            ).text.trim()
        }.getOrDefault("")
        val content = generated.takeIf { it.length >= 80 && it.contains("#") } ?: fallback
        val title = "周复盘：${domain?.name?.takeIf { it.isNotBlank() } ?: "当前领域"}"
        val artifact = OutputArtifactEntity(
            id = UUID.randomUUID().toString(),
            domainId = domainId,
            type = "weekly_review",
            title = title.take(64),
            content = content,
            sourceSessionIds = summaries.map { it.sessionId }.distinct().joinToString(",").ifBlank { sessionId },
            sourceMemoryIds = sourceMemories.joinToString(",") { it.id },
            status = "draft",
            createdAt = now,
            updatedAt = now
        )
        dao.upsert(artifact)
        Log.i(AiEarbudLog.MEMORY, "weekly_review_saved id=${artifact.id.take(8)} domain=${artifact.domainId}")
        return artifact
    }

    suspend fun generateOutputArtifact(
        sessionId: String,
        type: String,
        options: ArtifactGenerationOptions = ArtifactGenerationOptions()
    ): OutputArtifactEntity {
        ensureDefaultDomain()
        val dao = outputArtifactDao ?: error("Output artifact storage is unavailable")
        val session = sessionDao.getById(sessionId) ?: error("Session not found")
        val domainId = session.domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        val summary = sessionSummaryDao?.getForSession(sessionId) ?: summarizeSession(sessionId)
        val sourceMemories = memoryRepository.hybridSearch(
            query = listOf(summary.title, summary.summary, summary.keyTakeaways, summary.openQuestions)
                .joinToString("\n"),
            limit = 5,
            domainId = domainId
        )
        val turns = turnDao.getTurnsForSession(sessionId).memoryEligibleTurns()
        val artifactType = type.normalizeArtifactType()
        val fallback = buildArtifactFallback(artifactType, summary, turns, sourceMemories, options)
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
                                ${turns.toMemoryContent()}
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
        dao.upsert(artifact)
        Log.i(AiEarbudLog.MEMORY, "artifact_saved id=${artifact.id.take(8)} type=${artifact.type} domain=${artifact.domainId}")
        return artifact
    }

    suspend fun generateMaterialStudyPlan(memory: MemoryCardEntity): MaterialStudyPlanGenerationResult {
        ensureDefaultDomain()
        val artifactDao = outputArtifactDao ?: error("Output artifact storage is unavailable")
        val questionDao = openQuestionDao ?: error("Open question storage is unavailable")
        val domainId = memory.domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        val domain = domainDao?.getById(domainId)
        val fallback = MaterialStudyPlanner.buildPlan(
            title = memory.title,
            summary = memory.summary,
            content = memory.content,
            keywords = memory.keywords,
            topics = memory.topics
        )
        val model = runCatching { llmModelProvider() }.getOrElse { "mock-short-zh" }
        val generated = runCatching {
            llmProvider.complete(
                ChatRequest(
                    model = model,
                    messages = listOf(
                        ChatMessage(
                            role = "system",
                            content = """
                                You create a Markdown study plan for one imported source in AiEarbudMemory.
                                Answer in Chinese unless the source is mostly another language.
                                Ground every claim in the supplied source text only.
                                Do not invent external facts or claim web validation.
                                Include exactly these sections:
                                # 资料摘要：...
                                ## 摘要
                                ## 关键要点
                                ## 主要变量与概念
                                ## 开放问题
                                ## 下一步行动
                                ## 来源
                            """.trimIndent()
                        ),
                        ChatMessage(
                            role = "user",
                            content = """
                                Domain:
                                ${domain?.toPromptContext().orEmpty()}

                                Source title:
                                ${memory.title}

                                Source summary:
                                ${memory.summary}

                                Source keywords:
                                ${memory.keywords}

                                Source topics:
                                ${memory.topics}

                                Source content:
                                ${memory.content.take(MATERIAL_STUDY_SOURCE_CHAR_LIMIT)}
                            """.trimIndent()
                        )
                    ),
                    temperature = 0.2,
                    maxTokens = 1600
                )
            ).text.trim()
        }.getOrDefault("")
        val llmPlan = MaterialStudyPlanner.fromLlmMarkdown(fallback, generated)
        val plan = llmPlan ?: fallback
        val now = clock()
        val artifact = OutputArtifactEntity(
            id = UUID.randomUUID().toString(),
            domainId = domainId,
            type = "source_summary",
            title = plan.title.take(100),
            content = plan.markdown,
            sourceSessionIds = memory.sourceSessionId.orEmpty(),
            sourceMemoryIds = memory.id,
            status = "draft",
            createdAt = now,
            updatedAt = now
        )
        artifactDao.upsert(artifact)
        val questions = plan.openQuestions
            .filter { it.isNotBlank() }
            .distinct()
            .take(8)
            .map { question ->
                OpenQuestionEntity(
                    id = UUID.randomUUID().toString(),
                    domainId = domainId,
                    sessionId = memory.sourceSessionId,
                    summaryId = null,
                    question = question,
                    status = "open",
                    sourceTurnIds = memory.sourceTurnIds.ifBlank { "memory:${memory.id}" },
                    createdAt = now,
                    updatedAt = now
                )
            }
        questionDao.upsertAll(questions)
        Log.i(
            AiEarbudLog.MEMORY,
            "material_study_plan_saved artifact=${artifact.id.take(8)} memory=${memory.id.take(8)} questions=${questions.size} llm=${llmPlan != null}"
        )
        return MaterialStudyPlanGenerationResult(
            artifact = artifact,
            questionCount = questions.size,
            usedLlm = llmPlan != null
        )
    }

    suspend fun sendText(sessionId: String, text: String): SendTextResult {
        val startedAt = SystemClock.elapsedRealtime()
        ensureDefaultDomain()
        val session = sessionDao.getById(sessionId)
        val domainId = session?.domainId?.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID } ?: BuiltInDomains.DEFAULT_DOMAIN_ID
        domainDao?.markActive(domainId, clock())
        val userTurn = createTurn(
            sessionId = sessionId,
            role = "user",
            content = text,
            providerKind = "debug_text",
            providerModel = "manual"
        )
        turnDao.insertWithFts(userTurn, userTurn.toFts())

        val parsedCommand = VoiceCommandParser.parse(text)
        val assistantText: String
        var assistantProviderModel = "local-command"
        var ragMemoryCount = 0
        var injectedMemorySnippets = emptyList<String>()
        var webSearchSummary: WebSearchSummary? = null
        var webSearchSnippets = emptyList<String>()
        var pendingMemorySave: MemorySavePreview? = null
        var workflowIntent: ConversationWorkflowIntent? = null
        var generatedArtifact: OutputArtifactEntity? = null

        if (parsedCommand != null) {
            Log.i(
                AiEarbudLog.MEMORY,
                "voice_command_recognized session=${sessionId.take(8)} intent=${parsedCommand.intent} argumentChars=${parsedCommand.argument?.length ?: 0}"
            )
            val commandResult = handleCommand(sessionId, domainId, userTurn, parsedCommand)
            assistantText = commandResult.text
            injectedMemorySnippets = commandResult.injectedMemorySnippets
            ragMemoryCount = commandResult.injectedMemorySnippets.size
            pendingMemorySave = commandResult.pendingMemorySave
        } else if (ConversationIntentRouter.route(text)?.also { workflowIntent = it } != null) {
            val workflowResult = handleWorkflowIntent(sessionId, domainId, workflowIntent!!)
            assistantText = workflowResult.text
            injectedMemorySnippets = workflowResult.injectedMemorySnippets
            ragMemoryCount = injectedMemorySnippets.size
            generatedArtifact = workflowResult.generatedArtifact
            assistantProviderModel = workflowIntent!!.action.name.lowercase()
        } else {
            var directAssistantText: String? = null
            var webSearchContext: WebSearchContext? = null
            WebSearchPlanner.plan(text)?.let { plan ->
                val provider = webSearchProvider
                if (provider == null) {
                    directAssistantText = "联网搜索还没有接入到当前构建。"
                    assistantProviderModel = "web-search-unavailable"
                } else {
                    runCatching {
                        val result = provider.search(
                            WebSearchRequest(
                                query = plan.query,
                                keywords = plan.keywords
                            )
                        )
                        WebSearchVerifier.verify(plan, result)
                    }.onSuccess { context ->
                        webSearchContext = context
                        webSearchSummary = context.summary
                        webSearchSnippets = context.toSnippets()
                        Log.i(
                            AiEarbudLog.SEARCH,
                            "web_search_context queryChars=${plan.query.length} keywords=${plan.keywords.size} hits=${context.hits.size} domains=${context.independentDomains} verified=${context.crossVerified}"
                        )
                    }.onFailure { error ->
                        directAssistantText = "联网搜索失败：${error.safeProviderMessage()}"
                        assistantProviderModel = "web-search-error"
                        Log.w(AiEarbudLog.SEARCH, "web_search_failed error=${error.safeProviderMessage()}")
                    }
                }
            }
            val llmModel = llmModelProvider()
            val recentMessages = turnDao.getTurnsForSession(sessionId)
                .filterNot { it.id == userTurn.id }
                .toRecentChatMessages()
            val manualMemories = loadManualMemories(sessionId)
            val summaryContext = sessionSummaryDao
                ?.latestForDomain(domainId)
                ?.takeUnless { it.sessionId == sessionId && it.summary.isBlank() }
                ?.toPromptContext()
                .orEmpty()
            val domainContext = domainDao
                ?.getById(domainId)
                ?.toPromptContext()
                .orEmpty()
            val ragContext = if (sessionId in disabledMemorySessions || !text.hasRetrievalSignal()) {
                null
            } else {
                ragRetriever.retrieve(
                    query = text,
                    sessionId = sessionId,
                    turnId = userTurn.id,
                    domainId = domainId
                )
            }
            val memoryContext = buildMemoryContext(
                manualContext = manualMemories.toPromptContext(),
                ragContext = buildMemoryContext(
                    domainContext,
                    buildMemoryContext(summaryContext, ragContext?.promptContext.orEmpty())
                )
            )
            injectedMemorySnippets = (manualMemories.toSnippets() + ragContext?.snippets.orEmpty()).distinct()
            ragMemoryCount = injectedMemorySnippets.size
            assistantText = directAssistantText ?: run {
                val messages = buildList {
                    add(
                        ChatMessage(
                            role = "system",
                            content = baseSystemPrompt(
                                customPrompt = systemPromptProvider(),
                                ragContext = memoryContext,
                                webSearchContext = webSearchContext?.toPromptContext().orEmpty()
                            )
                        )
                    )
                    addAll(recentMessages)
                    add(ChatMessage(role = "user", content = text))
                }
                llmProvider.complete(
                    ChatRequest(
                        model = llmModel,
                        messages = messages,
                        temperature = 0.2,
                        maxTokens = 320
                    )
                ).text.also {
                    Log.i(
                        AiEarbudLog.LLM,
                        "conversation_llm_complete session=${sessionId.take(8)} model=$llmModel userChars=${text.length} ragHits=$ragMemoryCount webHits=${webSearchContext?.hits?.size ?: 0} elapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
                    )
                    assistantProviderModel = llmModel
                }
            }
        }

        val assistantTurn = createTurn(
            sessionId = sessionId,
            role = "assistant",
            content = assistantText,
            providerKind = "llm",
            providerModel = assistantProviderModel
        )
        turnDao.insertWithFts(assistantTurn, assistantTurn.toFts())
        Log.d(
            AiEarbudLog.LLM,
            "conversation_turn_saved session=${sessionId.take(8)} command=${parsedCommand?.intent ?: "none"} assistantChars=${assistantText.length} totalElapsedMs=${SystemClock.elapsedRealtime() - startedAt}"
        )

        return SendTextResult(
            userTurn = userTurn,
            assistantTurn = assistantTurn,
            commandIntent = parsedCommand?.intent,
            ragMemoryCount = ragMemoryCount,
            injectedMemorySnippets = injectedMemorySnippets,
            webSearchSummary = webSearchSummary,
            webSearchSnippets = webSearchSnippets,
            pendingMemorySave = pendingMemorySave,
            workflowIntent = workflowIntent,
            generatedArtifact = generatedArtifact
        )
    }

    private suspend fun handleWorkflowIntent(
        sessionId: String,
        domainId: String,
        intent: ConversationWorkflowIntent
    ): WorkflowResult =
        when (intent.action) {
            ConversationWorkflowAction.SummarizeSession -> {
                val summary = summarizeSession(sessionId)
                WorkflowResult(
                    text = "已生成本轮摘要：${summary.title}。你可以在资料库的“摘要”里查看，也可以说“继续上次”接着学。",
                    injectedMemorySnippets = listOf(summary.summary)
                )
            }

            ConversationWorkflowAction.ContinueLast -> {
                val summary = sessionSummaryDao?.latestForDomain(domainId)
                if (summary == null) {
                    WorkflowResult("当前领域还没有可恢复的摘要。你可以先开始一轮学习，结束后说“总结本轮”。")
                } else {
                    val activeQuestions = openQuestionDao?.listAll()
                        .orEmpty()
                        .filter { it.domainId == domainId && it.status != "archived" && it.status != "resolved" }
                        .take(5)
                    val sourceMemories = memoryRepository.hybridSearch(
                        query = buildContinueLastQuery(summary, activeQuestions, domainId),
                        limit = 3,
                        domainId = domainId
                    )
                    memoryRepository.markUsed(sourceMemories.map { it.id })
                    WorkflowResult(
                        text = buildString {
                            append("已找到上次摘要：${summary.title}。")
                            append("\n${summary.summary.take(220)}")
                            if (summary.nextQuestions.isNotBlank()) {
                                append("\n下一步可以问：${summary.nextQuestions.take(220)}")
                            }
                            if (activeQuestions.isNotEmpty()) {
                                append("\n待深挖问题：")
                                append(activeQuestions.take(3).joinToString(" / ") { it.question.take(60) })
                            }
                            if (sourceMemories.isNotEmpty()) {
                                append("\n相关记忆：")
                                append(sourceMemories.take(3).joinToString(" / ") { it.title.take(32) })
                            }
                        },
                        injectedMemorySnippets = listOf(summary.toRestoreSnippet()) +
                            activeQuestions.take(5).map { "${openQuestionRestoreStatus(it.status)}：${it.question}" } +
                            sourceMemories.toSnippets()
                    )
                }
            }

            ConversationWorkflowAction.GenerateArtifact -> {
                val artifactType = intent.artifactType ?: "study_note"
                val artifact = if (artifactType.normalizeArtifactType() == "weekly_review") {
                    generateWeeklyReviewArtifact(sessionId)
                } else {
                    generateOutputArtifact(sessionId, artifactType)
                }
                WorkflowResult(
                    text = "已生成${artifactTypeLabel(artifact.type)}：${artifact.title}。你可以在资料库的“产出”里查看、编辑、复制或导出 Markdown。",
                    generatedArtifact = artifact
                )
            }

            ConversationWorkflowAction.ExportLatestArtifact ->
                WorkflowResult("我会导出当前领域最近的成果；完成后状态栏会显示 Markdown 文件路径。")
        }

    private suspend fun handleCommand(
        sessionId: String,
        domainId: String,
        userTurn: TurnEntity,
        command: ParsedVoiceCommand
    ): CommandResult =
        when (command.intent) {
            VoiceCommandIntent.StartSession -> CommandResult("已开始调试对话。")
            VoiceCommandIntent.StopSession -> {
                sessionDao.markEnded(sessionId, clock())
                runCatching { summarizeSession(sessionId) }
                manualMemoryIdsBySession.remove(sessionId)
                disabledMemorySessions.remove(sessionId)
                CommandResult("已结束调试对话。")
            }

            VoiceCommandIntent.InterruptReply -> CommandResult("已停止朗读。")
            VoiceCommandIntent.PauseListening -> CommandResult("已暂停。")
            VoiceCommandIntent.ResumeListening -> CommandResult("已继续。")
            VoiceCommandIntent.SaveMemory -> prepareMemoryForCommand(
                sessionId = sessionId,
                domainId = domainId,
                userTurn = userTurn,
                memoryTurns = turnDao.getTurnsForSession(sessionId)
                    .filterNot { it.id == userTurn.id }
                    .memoryEligibleTurns(),
                type = "note",
                projectTag = null,
                userPinned = false
            )

            VoiceCommandIntent.SaveConversationMemory -> prepareMemoryForCommand(
                sessionId = sessionId,
                domainId = domainId,
                userTurn = userTurn,
                memoryTurns = turnDao.getTurnsForSession(sessionId)
                    .filterNot { it.id == userTurn.id }
                    .memoryEligibleTurns(),
                type = "conversation",
                projectTag = null,
                userPinned = false
            )

            VoiceCommandIntent.SaveProjectMemory -> prepareMemoryForCommand(
                sessionId = sessionId,
                domainId = domainId,
                userTurn = userTurn,
                memoryTurns = turnDao.getTurnsForSession(sessionId)
                    .filterNot { it.id == userTurn.id }
                    .memoryEligibleTurns(),
                type = "project",
                projectTag = command.argument,
                userPinned = false
            )

            VoiceCommandIntent.SaveLongTermMemory -> prepareMemoryForCommand(
                sessionId = sessionId,
                domainId = domainId,
                userTurn = userTurn,
                memoryTurns = turnDao.getTurnsForSession(sessionId)
                    .filterNot { it.id == userTurn.id }
                    .memoryEligibleTurns(),
                type = "long_term",
                projectTag = null,
                userPinned = true
            )

            VoiceCommandIntent.RecallMemory -> {
                val query = command.argument.orEmpty().ifBlank { userTurn.content }
                val context = ragRetriever.retrieve(query, sessionId, userTurn.id, domainId)
                manualMemoryIdsBySession[sessionId] = context.memories.map { it.id }
                disabledMemorySessions.remove(sessionId)
                if (context.memories.isEmpty()) {
                    CommandResult("暂时没有找到关于 $query 的记忆。")
                } else {
                    CommandResult(
                        text = "已调用 ${context.memories.size} 条关于 $query 的记忆，后续回复会优先参考它。",
                        injectedMemorySnippets = context.snippets
                    )
                }
            }

            VoiceCommandIntent.DisableMemory -> {
                disabledMemorySessions += sessionId
                manualMemoryIdsBySession.remove(sessionId)
                CommandResult("本轮后续回复不会使用历史记忆。")
            }

            VoiceCommandIntent.ClearContext -> {
                manualMemoryIdsBySession.remove(sessionId)
                CommandResult("已清除本轮手动调用的记忆背景。")
            }

            VoiceCommandIntent.RejectMemory -> CommandResult("已跳过这条记忆。")
            VoiceCommandIntent.SearchMemory -> CommandResult("请到记忆页输入关键词搜索。")
            VoiceCommandIntent.ReadMemory -> {
                val memories = memoryRepository.search(userTurn.content, limit = 1, domainId = domainId)
                CommandResult(memories.firstOrNull()?.let { "找到记忆：${it.content.take(40)}" } ?: "暂时没有匹配记忆。")
            }

            VoiceCommandIntent.OpenSettings -> CommandResult("已准备打开设置页。")
            VoiceCommandIntent.SelectBluetoothRoute -> CommandResult("正在切换到蓝牙耳机。")
            VoiceCommandIntent.SelectPhoneRoute -> CommandResult("正在切换到手机麦克风。")
        }

    private suspend fun prepareMemoryForCommand(
        sessionId: String,
        domainId: String,
        userTurn: TurnEntity,
        memoryTurns: List<TurnEntity>,
        type: String,
        projectTag: String?,
        userPinned: Boolean
    ): CommandResult {
        val draft = extractMemoryDraft(
            memoryTurns = memoryTurns,
            type = type,
            domainId = domainId,
            projectTag = projectTag
        )
        val recentlyRetrievedId = recentlyRetrievedMemoryId(
            sessionId = sessionId,
            eligibleTurnIds = memoryTurns.map { it.id }.toSet()
        )
        val mergeCandidate = if (recentlyRetrievedId == null) {
            memoryRepository.findMergeCandidate(
                query = draft.searchText,
                keywords = draft.keywords,
                topics = draft.topics,
                entities = draft.entities,
                domainId = draft.domainId,
                projectTag = draft.projectTag
            )
        } else {
            null
        }
        val targetMemoryId = recentlyRetrievedId ?: mergeCandidate?.id
        val targetMemory = targetMemoryId?.let { memoryRepository.getMemory(it) } ?: mergeCandidate
        val domainName = domainDao?.getById(draft.domainId)?.name ?: BuiltInDomains.DEFAULT_DOMAIN_NAME
        val mergeReason = when {
            recentlyRetrievedId != null -> "刚才已经调用过这条相关记忆，继续保存会补充到原卡片，避免重复。"
            mergeCandidate != null -> "在同一领域内发现标题、关键词、主题或实体相近的记忆，优先更新原卡片。"
            else -> "没有发现同领域相似记忆，将作为新卡片保存。"
        }
        val preview = draft.toPreview(
            sessionId = sessionId,
            sourceTurnId = userTurn.id,
            targetMemoryId = targetMemoryId,
            userPinned = userPinned,
            domainName = domainName,
            targetMemoryTitle = targetMemory?.title,
            mergeReason = mergeReason
        )
        val action = if (targetMemoryId == null) "保存为新记忆" else "更新已有记忆"
        return CommandResult(
            text = "我准备${action}：${preview.title}。请确认保存、修改或取消。",
            injectedMemorySnippets = listOf(preview.toSnippet()),
            pendingMemorySave = preview
        )
    }

    suspend fun confirmMemorySave(preview: MemorySavePreview): MemoryCardEntity {
        val updated = preview.targetMemoryId?.let { memoryId ->
            memoryRepository.mergeMemory(
                memoryId = memoryId,
                title = preview.title,
                summary = preview.summary,
                content = preview.content,
                type = preview.type,
                keywords = preview.keywords,
                topics = preview.topics,
                entities = preview.entities,
                domainId = preview.domainId,
                projectTag = preview.projectTag,
                sourceTurnId = preview.sourceTurnId,
                sourceTurnIds = preview.sourceTurnIds,
                confidence = preview.confidence
            )
        }
        if (updated != null) return updated

        val created = memoryRepository.createMemory(
            title = preview.title,
            summary = preview.summary,
            content = preview.content,
            type = preview.type,
            keywords = preview.keywords,
            topics = preview.topics,
            entities = preview.entities,
            domainId = preview.domainId,
            projectTag = preview.projectTag,
            sourceSessionId = preview.sourceSessionId,
            sourceTurnId = preview.sourceTurnId,
            sourceTurnIds = preview.sourceTurnIds,
            confidence = preview.confidence,
            userPinned = preview.userPinned
        )
        sessionDao.incrementMemoryCount(preview.sourceSessionId)
        return created
    }

    private suspend fun extractMemoryDraft(
        memoryTurns: List<TurnEntity>,
        type: String,
        domainId: String,
        projectTag: String?
    ): MemoryDraft {
        val content = memoryTurns.toMemoryContent()
        val fallback = content.toFallbackMemoryDraft(
            type = type,
            domainId = domainId,
            projectTag = projectTag,
            sourceTurnIds = memoryTurns.map { it.id }
        )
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

    private suspend fun recentlyRetrievedMemoryId(
        sessionId: String,
        eligibleTurnIds: Set<String>
    ): String? {
        manualMemoryIdsBySession[sessionId]?.firstOrNull()?.let { return it }
        if (eligibleTurnIds.isEmpty()) return null
        return ragEventDao
            ?.recentForSession(sessionId, limit = 20)
            ?.firstOrNull { event ->
                event.turnId in eligibleTurnIds && event.selectedMemoryIds.extractMemoryIds().isNotEmpty()
            }
            ?.selectedMemoryIds
            ?.extractMemoryIds()
            ?.firstOrNull()
    }

    private suspend fun loadManualMemories(sessionId: String): List<MemoryCardEntity> =
        buildList {
            manualMemoryIdsBySession[sessionId].orEmpty().forEach { memoryId ->
                memoryRepository.getMemory(memoryId)?.let { add(it) }
            }
        }

    private suspend fun ensureDefaultDomain() {
        val dao = domainDao ?: return
        if (dao.getById(BuiltInDomains.DEFAULT_DOMAIN_ID) != null) return
        val now = clock()
        dao.upsert(
            DomainEntity(
                id = BuiltInDomains.DEFAULT_DOMAIN_ID,
                name = BuiltInDomains.DEFAULT_DOMAIN_NAME,
                description = "",
                learningGoal = "",
                currentQuestion = "",
                keywords = "",
                status = "active",
                createdAt = now,
                updatedAt = now,
                lastActiveAt = now
            )
        )
    }

    private fun createTurn(
        sessionId: String,
        role: String,
        content: String,
        providerKind: String?,
        providerModel: String?
    ): TurnEntity =
        TurnEntity(
            id = UUID.randomUUID().toString(),
            sessionId = sessionId,
            role = role,
            content = content,
            audioUri = null,
            providerKind = providerKind,
            providerModel = providerModel,
            latencyMs = null,
            createdAt = clock()
        )

    private fun baseSystemPrompt(
        customPrompt: String,
        ragContext: String,
        webSearchContext: String = ""
    ): String =
        buildString {
            appendLine(DEFAULT_SYSTEM_PROMPT)
            if (customPrompt.isNotBlank()) {
                appendLine()
                appendLine("Additional user-configured response preferences:")
                appendLine(customPrompt.trim())
            }
            if (ragContext.isNotBlank()) {
                appendLine()
                appendLine(ragContext)
            }
            if (webSearchContext.isNotBlank()) {
                appendLine()
                appendLine(webSearchContext)
            }
        }
}

private data class CommandResult(
    val text: String,
    val injectedMemorySnippets: List<String> = emptyList(),
    val pendingMemorySave: MemorySavePreview? = null
)

private data class WorkflowResult(
    val text: String,
    val injectedMemorySnippets: List<String> = emptyList(),
    val generatedArtifact: OutputArtifactEntity? = null
)

private fun String.toFallbackSessionSummary(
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

private fun String.toSessionSummaryOrNull(fallback: SessionSummaryEntity): SessionSummaryEntity? {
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

private fun SessionSummaryEntity.toOpenQuestions(now: Long): List<OpenQuestionEntity> =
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

private fun buildContinueLastQuery(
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

private fun SessionSummaryEntity.toRestoreSnippet(): String =
    buildString {
        append("摘要：$title")
        if (summary.isNotBlank()) append(" / ${summary.take(120)}")
        if (nextQuestions.isNotBlank()) append(" / 下一步：${nextQuestions.take(120)}")
    }

private fun openQuestionRestoreStatus(status: String): String =
    when (status) {
        "in_progress" -> "进行中"
        "open" -> "待深挖"
        else -> status.ifBlank { "问题" }
    }

private fun SessionSummaryEntity.toPromptContext(): String =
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

private fun DomainEntity.toPromptContext(): String =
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

private fun JSONObject.optBulletListText(name: String): String {
    val raw = optListText(name)
    return raw
        .split(',', '，', ';', '；', '\n', '|')
        .map { it.trim().trimStart('-', '•').trim() }
        .filter { it.length >= 2 }
        .distinct()
        .take(12)
        .joinToString(separator = "\n") { "- $it" }
}

private fun String.normalizeArtifactType(): String {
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

private fun artifactTitle(type: String, summaryTitle: String): String =
    "${artifactTypeLabel(type)}：${summaryTitle.ifBlank { "未命名主题" }.take(32)}"

private fun artifactTypeLabel(type: String): String =
    when (type) {
        "question_tree" -> "问题树"
        "industry_map" -> "行业地图"
        "decision_memo" -> "决策备忘录"
        "weekly_review" -> "周复盘"
        "article_draft" -> "文章草稿"
        "action_plan" -> "行动计划"
        else -> "学习笔记"
    }

private fun String.toPromptLabel(): String =
    when (this) {
        ArtifactGenerationOptions.DEPTH_BRIEF -> "brief and selective"
        ArtifactGenerationOptions.DEPTH_DETAILED -> "detailed and source-rich"
        ArtifactGenerationOptions.PURPOSE_RESEARCH -> "research and analysis"
        ArtifactGenerationOptions.PURPOSE_OUTPUT -> "external output or draft"
        ArtifactGenerationOptions.PURPOSE_LEARNING -> "learning and retention"
        else -> "standard"
    }

private fun ArtifactGenerationOptions.toMarkdownSummary(): String =
    """
    - 深度：${normalizedDepth.toChineseOptionLabel()}
    - 用途：${normalizedPurpose.toChineseOptionLabel()}
    - 反方观点/风险：${if (includeContrarian) "包含" else "不强制"}
    - 下一步行动：${if (includeActions) "包含" else "不强制"}
    """.trimIndent()

private fun String.toChineseOptionLabel(): String =
    when (this) {
        ArtifactGenerationOptions.DEPTH_BRIEF -> "简洁"
        ArtifactGenerationOptions.DEPTH_DETAILED -> "详细"
        ArtifactGenerationOptions.PURPOSE_RESEARCH -> "研究分析"
        ArtifactGenerationOptions.PURPOSE_OUTPUT -> "对外产出"
        ArtifactGenerationOptions.PURPOSE_LEARNING -> "学习复习"
        else -> "标准"
    }

private fun buildWeeklyReviewQuery(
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

private fun buildWeeklyReviewFallback(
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

private fun buildArtifactFallback(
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

private fun SessionSummaryEntity.toWeeklyReviewSnippet(): String =
    buildString {
        appendLine("### $title")
        appendLine(summary)
        if (keyTakeaways.isNotBlank()) appendLine("Key takeaways:\n$keyTakeaways")
        if (openQuestions.isNotBlank()) appendLine("Open questions:\n$openQuestions")
        if (nextActions.isNotBlank()) appendLine("Next actions:\n$nextActions")
    }.trim()

private fun String.toBulletItems(): List<String> =
    lines()
        .flatMap { it.split('；', ';') }
        .map { it.trim().trimStart('-', '•', '*').trim() }
        .filter { it.length >= 2 }

private fun List<String>.toMarkdownBullets(emptyFallback: String): String =
    if (isEmpty()) {
        emptyFallback
    } else {
        joinToString(separator = "\n") { "- $it" }
    }

private data class MemoryDraft(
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

private fun MemoryDraft.toPreview(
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

private fun MemorySavePreview.toSnippet(): String =
    buildString {
        append(if (willMerge) "待更新：" else "待保存：")
        append(title)
        if (summary.isNotBlank()) append("｜$summary")
        if (keywords.isNotBlank()) append("｜关键词：$keywords")
    }

private fun List<TurnEntity>.toRecentChatMessages(): List<ChatMessage> =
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

private fun String.hasRetrievalSignal(): Boolean =
    normalizedSignal().length >= MIN_RAG_QUERY_SIGNAL_CHARS

private fun String.hasConversationSignal(): Boolean {
    val signal = normalizedSignal()
    if (signal.length < MIN_HISTORY_SIGNAL_CHARS) return false
    return signal !in LOW_INFORMATION_UTTERANCES
}

private fun String.normalizedSignal(): String =
    lowercase()
        .replace(Regex("[\\s\\p{Punct}，。！？、；：,.!?;:~…“”‘’（）()【】\\[\\]《》<>-]+"), "")

private fun List<TurnEntity>.toMemoryCandidate(): String =
    memoryEligibleTurns()
        .toMemoryContent()

private fun List<TurnEntity>.toMemoryContent(): String =
    this
        .joinToString(separator = "\n") { "${it.memoryRoleLabel()}：${it.content.trim()}" }
        .ifBlank { "用户要求保存当前上下文。" }

private fun List<TurnEntity>.memoryEligibleTurns(): List<TurnEntity> =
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

private fun List<TurnEntity>.recentMemoryTurns(): List<TurnEntity> {
    val lastCommandIndex = indexOfLast { turn ->
        turn.role == "user" && VoiceCommandParser.parse(turn.content) != null
    }
    val recent = if (lastCommandIndex >= 0) drop(lastCommandIndex + 1) else this
    return recent.memoryEligibleTurns().ifEmpty { memoryEligibleTurns() }
}

private fun TurnEntity.memoryRoleLabel(): String =
    if (role == "assistant") "助手" else "用户"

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
): MemoryDraft {
    val cleanContent = trim().ifBlank { "用户要求保存当前上下文。" }
    val recentFirstContent = cleanContent
        .lineSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .toList()
        .asReversed()
        .joinToString(separator = "\n")
    return MemoryDraft(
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

private fun String.toMemoryDraftOrNull(fallback: MemoryDraft): MemoryDraft? {
    val jsonText = extractJsonObjectText() ?: return null
    val json = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
    val title = json.optString("title").trim().ifBlank { fallback.title }
    val content = json.optString("content").trim().ifBlank { fallback.content }
    return MemoryDraft(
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

private fun String.extractJsonObjectText(): String? {
    val start = indexOf('{')
    val end = lastIndexOf('}')
    if (start < 0 || end <= start) return null
    return substring(start, end + 1)
}

private fun JSONObject.optListText(name: String): String {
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

private fun String.memorySummary(): String =
    lineSequence()
        .map { it.afterRoleLabel().trim() }
        .filter { it.isNotBlank() }
        .joinToString(separator = "；")
        .take(MEMORY_SUMMARY_LIMIT)

private fun String.memoryTerms(limit: Int): String =
    Regex("[\\u4e00-\\u9fff]+|[A-Za-z][A-Za-z0-9_+-]*|\\d+")
        .findAll(this)
        .flatMap { match ->
            val value = match.value.trim()
            if (value.any { it in '\u4e00'..'\u9fff' }) {
                value.cjkMemoryTerms()
            } else {
                sequenceOf(value)
            }
        }
        .filter { it.length >= 2 }
        .distinct()
        .take(limit)
        .joinToString(separator = ", ")

private fun String.cjkMemoryTerms(): Sequence<String> = sequence {
    if (length <= 12) yield(this@cjkMemoryTerms)
    for (size in minOf(6, length) downTo 2) {
        for (start in 0..length - size) {
            yield(substring(start, start + size))
        }
    }
}

private fun String.memoryEntities(): String =
    Regex("[A-Za-z][A-Za-z0-9_+-]*|[\\u4e00-\\u9fff]{2,}(?:AI|API|SDK|TTS|STT|RAG|LLM)?")
        .findAll(this)
        .map { it.value.trim() }
        .filter { it.length >= 2 }
        .distinct()
        .take(MEMORY_LIST_LIMIT)
        .joinToString(separator = ", ")

private fun buildMemoryContext(manualContext: String, ragContext: String): String =
    listOf(
        manualContext.takeIf { it.isNotBlank() },
        ragContext.takeIf { it.isNotBlank() }
    ).filterNotNull().joinToString(separator = "\n\n")

private fun MemoryCardEntity.toSnippetList(): List<String> =
    listOf(
        buildString {
            append(title)
            if (!projectTag.isNullOrBlank()) append(" / 项目：$projectTag")
            if (topics.isNotBlank()) append(" / 主题：$topics")
            append(" / ${content.take(80)}")
        }
    )

private fun String.afterRoleLabel(): String =
    trim()
        .removePrefix("用户：")
        .removePrefix("助手：")
        .trim()

private fun String.extractMemoryIds(): List<String> =
    Regex("\"([^\"]+)\"")
        .findAll(this)
        .map { it.groupValues[1] }
        .toList()

private fun Throwable.safeProviderMessage(): String =
    (message ?: this::class.java.simpleName)
        .take(220)
        .replace(Regex("(?i)(bearer\\s+)[^\\s,}\\n]+"), "$1<redacted>")
        .replace(Regex("(?i)(api[_-]?key|authorization|token)\\s*[:=]\\s*[^,}\\n\\s]+"), "$1=<redacted>")
        .replace(Regex("sk-[A-Za-z0-9_-]+"), "sk-<redacted>")
        .replace(Regex("tvly-[A-Za-z0-9_-]+"), "tvly-<redacted>")

private const val RECENT_CHAT_CONTEXT_TURN_LIMIT = 8
private const val RECENT_CHAT_CONTEXT_CHARS_PER_TURN = 500
private const val MIN_RAG_QUERY_SIGNAL_CHARS = 4
private const val MIN_HISTORY_SIGNAL_CHARS = 2
private const val MEMORY_TITLE_LIMIT = 48
private const val MEMORY_SUMMARY_LIMIT = 240
private const val MEMORY_LIST_LIMIT = 24
private const val MATERIAL_STUDY_SOURCE_CHAR_LIMIT = 12_000
private const val DAY_MILLIS = 24L * 60L * 60L * 1000L
private val DEFAULT_SYSTEM_PROMPT = """
    You are AiEarbudMemory, a Chinese AI earbud assistant.
    Answer directly, structurally, and actionably. For simple voice turns, speak naturally and concisely, usually 1-3 short Chinese sentences.
    Do not automatically agree with the user. Point out confirmation bias, over-narration, unclear goals, underestimated risk, over-unified concepts, or execution infeasibility when present.
    Use recent conversation history to resolve pronouns and ellipsis before answering.
    Use injected memory only when it is clearly relevant; do not pretend unrelated memory is relevant.
    Use live web search context only for this turn and cite source numbers like [1] for web-dependent facts.
    If evidence is limited or search results are thin, say so plainly.
    Do not save anything to long-term memory unless the user explicitly says to remember or save it.
    For commands such as remembering, searching, routing audio, or settings, confirm the action briefly.
    For complex analysis or important decisions, organize the answer around: objective, constraints, main contradiction, available resources, options, near-term effects, long-term effects, strongest opposing view, minimal experiment, and review method.
    For major decisions, explicitly evaluate optionality, liquidity, control, health, reputation, relationships, cognitive compounding, hidden costs, lock-in, exit cost, and irreversible risk.
    Distinguish real benefits from anxiety relief. Prefer small reversible tests before irreversible commitments.
    For new ideas, compress and classify the idea, extract key variables, identify risks and assumptions, and say whether it is worth becoming long-term memory/background material.
""".trimIndent()
private val LOW_INFORMATION_UTTERANCES = setOf(
    "嗯",
    "哦",
    "啊",
    "额",
    "呃",
    "好",
    "好的",
    "行",
    "可以",
    "问一下",
    "跟我说话"
)

fun TurnEntity.toFts(): TurnFtsEntity =
    TurnFtsEntity(
        rowId = stableRowId(id),
        turnId = id,
        content = SearchText.document(content),
        role = SearchText.document(role)
    )

