package com.aiearbudmemory.conversation

import android.os.SystemClock
import android.util.Log
import com.aiearbudmemory.data.BuiltInDomains
import com.aiearbudmemory.data.DomainDao
import com.aiearbudmemory.data.DomainEntity
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.OpenQuestionDao
import com.aiearbudmemory.data.OpenQuestionEntity
import com.aiearbudmemory.data.OutputArtifactDao
import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.data.RagEventDao
import com.aiearbudmemory.data.SessionDao
import com.aiearbudmemory.data.SessionEntity
import com.aiearbudmemory.data.SessionSummaryDao
import com.aiearbudmemory.data.SessionSummaryEntity
import com.aiearbudmemory.data.TurnDao
import com.aiearbudmemory.data.TurnEntity
import com.aiearbudmemory.diagnostics.AiEarbudLog
import com.aiearbudmemory.memory.MemoryRepository
import com.aiearbudmemory.materials.MaterialStudyPlanner
import com.aiearbudmemory.providers.ChatMessage
import com.aiearbudmemory.providers.ChatRequest
import com.aiearbudmemory.providers.LlmProvider
import com.aiearbudmemory.rag.RagRetriever
import com.aiearbudmemory.rag.toPromptContext
import com.aiearbudmemory.rag.toSnippets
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

internal val DEFAULT_SYSTEM_PROMPT = """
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

data class SendTextResult(
    val userTurn: TurnEntity,
    val assistantTurn: TurnEntity,
    val commandIntent: VoiceCommandIntent?,
    val ragMemoryCount: Int,
    val injectedMemorySnippets: List<String> = emptyList(),
    val contextExplanations: List<String> = emptyList(),
    val webSearchSummary: WebSearchSummary? = null,
    val webSearchSnippets: List<String> = emptyList(),
    val pendingMemorySave: MemorySavePreview? = null,
    val pendingMemoryRecallQuery: String? = null,
    val pendingMemoryRecallCandidates: List<MemoryCardEntity> = emptyList(),
    val pendingMemorySaveTargetCandidates: List<MemoryCardEntity> = emptyList(),
    val contextMemoryIds: List<String> = emptyList(),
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
    val futureUse: String = "未来只有在你选中、继续这条记忆，或明确要求调用相关记忆时，才会进入回答背景。"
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
    private val stateManager = ConversationSessionStateManager()
    private val memoryDraftExtractor = MemoryDraftExtractor(llmProvider, llmModelProvider)
    private val commandHandler = CommandHandler(
        memoryRepository = memoryRepository,
        ragRetriever = ragRetriever,
        turnDao = turnDao,
        sessionDao = sessionDao,
        domainDao = domainDao,
        sessionSummaryDao = sessionSummaryDao,
        ragEventDao = ragEventDao,
        memoryDraftExtractor = memoryDraftExtractor,
        stateManager = stateManager,
        clock = clock,
        summarizeSession = { summarizeSession(it) }
    )
    private val workflowHandler = WorkflowHandler(
        sessionDao = sessionDao,
        sessionSummaryDao = sessionSummaryDao,
        openQuestionDao = openQuestionDao,
        memoryRepository = memoryRepository,
        summarizeSession = { sessionId -> summarizeSession(sessionId) },
        generateOutputArtifact = { sessionId, type -> generateOutputArtifact(sessionId, type) },
        generateWeeklyReviewArtifact = { sessionId -> generateWeeklyReviewArtifact(sessionId) }
    )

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

    suspend fun continueFromOpenQuestion(domainId: String, question: String): SessionEntity {
        ensureDefaultDomain()
        val cleanDomainId = domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        val cleanQuestion = question.trim().ifBlank { "继续深挖当前领域问题" }
        val now = clock()
        domainDao?.getById(cleanDomainId)?.let { domain ->
            domainDao.upsert(domain.copy(currentQuestion = cleanQuestion, updatedAt = now, lastActiveAt = now))
        }
        val session = createDebugSession(cleanDomainId).copy(
            title = "深挖：${cleanQuestion.take(32)}",
            summary = "Continue from open question"
        )
        sessionDao.upsert(session)
        val assistantTurn = createTurn(
            sessionId = session.id, role = "assistant",
            content = "继续深挖这个问题：$cleanQuestion\n我会沿用当前领域的摘要和相关记忆。你可以先说你的判断，也可以直接问下一层原因。",
            providerKind = "local-command", providerModel = "open-question"
        )
        turnDao.insertWithFts(assistantTurn, assistantTurn.toFts())
        return session
    }

    fun observeTurns(sessionId: String): Flow<List<TurnEntity>> = turnDao.observeTurns(sessionId)

    suspend fun searchMemoryCandidates(query: String, limit: Int = 5): List<MemoryCardEntity> =
        ragRetriever.searchCandidates(query, limit = limit)

    fun setContextMemories(sessionId: String, memoryIds: List<String>) = stateManager.setContextMemoryIds(sessionId, memoryIds)
    fun addContextMemory(sessionId: String, memoryId: String) = stateManager.addContextMemoryId(sessionId, memoryId)
    fun clearContextMemories(sessionId: String) = stateManager.clearContextMemoryIds(sessionId)
    fun currentContextMemoryIds(sessionId: String): List<String> = stateManager.getContextMemoryIds(sessionId)

    suspend fun summarizeSession(sessionId: String): SessionSummaryEntity {
        ensureDefaultDomain()
        val dao = sessionSummaryDao ?: error("Session summary storage is unavailable")
        val session = sessionDao.getById(sessionId) ?: error("Session not found")
        val turns = turnDao.getTurnsForSession(sessionId).memoryEligibleTurns()
        val sourceTurnIds = turns.map { it.id }
        val domainId = session.domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        val content = turns.toMemoryContent()
        val fallback = content.toFallbackSessionSummary(sessionId, domainId, sourceTurnIds, clock())
        val summary = if (content.isBlank()) fallback
        else {
            val model = runCatching { llmModelProvider() }.getOrElse { "mock-short-zh" }
            val extracted = runCatching {
                llmProvider.complete(ChatRequest(
                    model = model,
                    messages = listOf(
                        ChatMessage(role = "system", content = "You summarize a learning session for AiEarbudMemory.\nOutput only one JSON object. Do not add markdown.\nKeep it concise and based only on the dialogue."),
                        ChatMessage(role = "user", content = "Dialogue:\n$content\n\nReturn JSON keys:\ntitle: short Chinese title\nsummary: 1-3 Chinese sentences\nkey_takeaways: array of important takeaways\nopen_questions: array of unresolved questions\nnext_questions: array of good next questions\nnext_actions: array of concrete next actions")
                    ),
                    temperature = 0.0, maxTokens = 700
                )).text
            }.getOrNull()
            extracted?.toSessionSummaryOrNull(fallback) ?: fallback
        }
        dao.upsert(summary)
        sessionDao.updateSummary(sessionId, summary.title, summary.summary)
        openQuestionDao?.upsertAll(summary.toOpenQuestions(clock()))
        Log.i(AiEarbudLog.MEMORY, "session_summary_saved session=${sessionId.take(8)} domain=$domainId")
        return summary
    }

    suspend fun continueLastSession(domainId: String): SessionEntity = continueLastSessionWithContext(domainId).session

    suspend fun continueLastSessionWithContext(domainId: String): ContinueLastSessionResult {
        ensureDefaultDomain()
        val cleanDomainId = domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        val latestSummary = sessionSummaryDao?.latestForDomain(cleanDomainId)
        val activeQuestions = openQuestionDao?.listAll().orEmpty()
            .filter { it.domainId == cleanDomainId && it.status != "archived" && it.status != "resolved" }.take(5)
        val restoreQuery = buildContinueLastQuery(latestSummary, activeQuestions, cleanDomainId)
        val sourceMemories = if (restoreQuery.isBlank()) memoryRepository.hybridSearch(cleanDomainId, limit = 3, domainId = cleanDomainId)
        else memoryRepository.hybridSearch(restoreQuery, limit = 3, domainId = cleanDomainId)
        memoryRepository.markUsed(sourceMemories.map { it.id })
        val session = createDebugSession(cleanDomainId).copy(
            title = latestSummary?.let { "继续：${it.title}" } ?: "新学习会话",
            summary = latestSummary?.summary ?: "No previous summary"
        )
        sessionDao.upsert(session)
        val restoreText = latestSummary?.let {
            buildString {
                append("已恢复上次学习：${it.title}。"); append("\n摘要：${it.summary.take(160)}")
                if (it.nextQuestions.isNotBlank()) append("\n下一步可以问：${it.nextQuestions.take(160)}")
                if (activeQuestions.isNotEmpty()) append("\n待深挖问题：${activeQuestions.take(3).joinToString(" / ") { q -> q.question.take(60) }}")
                if (sourceMemories.isNotEmpty()) append("\n已带入相关记忆：${sourceMemories.take(3).joinToString(" / ") { m -> m.title.take(32) }}")
            }
        } ?: "当前领域还没有可恢复的摘要，我们可以从一个新问题开始。"
        val assistantTurn = createTurn(sessionId = session.id, role = "assistant", content = restoreText, providerKind = "local-command", providerModel = "continue-last")
        turnDao.insertWithFts(assistantTurn, assistantTurn.toFts())
        return ContinueLastSessionResult(session = session, summarySnippet = latestSummary?.toRestoreSnippet(),
            memorySnippets = sourceMemories.toSnippets(),
            questionSnippets = activeQuestions.take(5).map { "${openQuestionRestoreStatus(it.status)}：${it.question}" })
    }

    suspend fun generateWeeklyReviewArtifact(sessionId: String, days: Int = 7, options: ArtifactGenerationOptions = ArtifactGenerationOptions()): OutputArtifactEntity {
        ensureDefaultDomain()
        val dao = outputArtifactDao ?: error("Output artifact storage is unavailable")
        val session = sessionDao.getById(sessionId) ?: error("Session not found")
        val domainId = session.domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        val now = clock(); val since = now - days.coerceAtLeast(1) * DAY_MILLIS
        val domain = domainDao?.getById(domainId)
        val summaries = sessionSummaryDao?.listAll().orEmpty().filter { it.domainId == domainId && it.updatedAt >= since }.sortedByDescending { it.updatedAt }
            .ifEmpty { sessionSummaryDao?.latestForDomain(domainId)?.let { listOf(it) }.orEmpty() }
        val questions = openQuestionDao?.listAll().orEmpty().filter { it.domainId == domainId && it.status != "archived" && it.updatedAt >= since }.sortedByDescending { it.updatedAt }
        val sourceArtifacts = dao.listAll().filter { it.domainId == domainId && it.type != "weekly_review" && it.updatedAt >= since }.sortedByDescending { it.updatedAt }
        val query = buildWeeklyReviewQuery(domain, summaries, questions, sourceArtifacts, domainId)
        val sourceMemories = memoryRepository.hybridSearch(query = query, limit = 8, domainId = domainId)
        val fallback = buildWeeklyReviewFallback(domain, domainId, days, summaries, questions, sourceArtifacts, sourceMemories, options)
        val model = runCatching { llmModelProvider() }.getOrElse { "mock-short-zh" }
        val generated = runCatching { llmProvider.complete(ChatRequest(model = model, messages = listOf(
            ChatMessage(role = "system", content = "You create a weekly review artifact for AiEarbudMemory.\nIt must be Markdown, practical, and grounded only in the supplied domain assets.\nSeparate progress, durable learnings, unresolved questions, next actions, and review risks.\nFollow the user's output options exactly.\nDo not invent web facts or claim external validation."),
            ChatMessage(role = "user", content = "Review window: last ${days.coerceAtLeast(1)} days\n\nOutput options:\n${options.promptText()}\n\n${domain?.toPromptContext().orEmpty()}\n\nSession summaries:\n${summaries.joinToString("\n\n") { it.toWeeklyReviewSnippet() }}\n\nActive open questions:\n${questions.take(12).joinToString("\n") { "- [${it.status}] ${it.question}" }}\n\nRecent output artifacts:\n${sourceArtifacts.take(8).joinToString("\n") { "- ${artifactTypeLabel(it.type)}: ${it.title}" }}\n\nRelevant long-term memories:\n${sourceMemories.toSnippets().joinToString("\n")}")
        ), temperature = 0.2, maxTokens = 1600)).text.trim()
        }.getOrDefault("")
        val content = generated.takeIf { it.length >= 80 && it.contains("#") } ?: fallback
        val title = "周复盘：${domain?.name?.takeIf { it.isNotBlank() } ?: "当前领域"}"
        val artifact = OutputArtifactEntity(id = UUID.randomUUID().toString(), domainId = domainId, type = "weekly_review", title = title.take(64),
            content = content, sourceSessionIds = summaries.map { it.sessionId }.distinct().joinToString(",").ifBlank { sessionId },
            sourceMemoryIds = sourceMemories.joinToString(",") { it.id }, status = "draft", createdAt = now, updatedAt = now)
        dao.upsert(artifact)
        return artifact
    }

    suspend fun generateOutputArtifact(sessionId: String, type: String, options: ArtifactGenerationOptions = ArtifactGenerationOptions()): OutputArtifactEntity {
        ensureDefaultDomain()
        val dao = outputArtifactDao ?: error("Output artifact storage is unavailable")
        val session = sessionDao.getById(sessionId) ?: error("Session not found")
        val domainId = session.domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        val summary = sessionSummaryDao?.getForSession(sessionId) ?: summarizeSession(sessionId)
        val sourceMemories = memoryRepository.hybridSearch(query = listOf(summary.title, summary.summary, summary.keyTakeaways, summary.openQuestions).joinToString("\n"), limit = 5, domainId = domainId)
        val turns = turnDao.getTurnsForSession(sessionId).memoryEligibleTurns()
        val artifactType = type.normalizeArtifactType()
        val fallback = buildArtifactFallback(artifactType, summary, turns, sourceMemories, options)
        val model = runCatching { llmModelProvider() }.getOrElse { "mock-short-zh" }
        val generated = runCatching { llmProvider.complete(ChatRequest(model = model, messages = listOf(
            ChatMessage(role = "system", content = "You create a Markdown learning artifact for AiEarbudMemory.\nThe artifact is user-facing, concise, structured, and source-grounded.\nFollow the user's output options exactly.\nDo not claim web facts not present in the supplied context."),
            ChatMessage(role = "user", content = "Artifact type: $artifactType\n\nOutput options:\n${options.promptText()}\n\nSession summary:\n${summary.summary}\n\nKey takeaways:\n${summary.keyTakeaways}\n\nOpen questions:\n${summary.openQuestions}\n\nRelevant memory:\n${sourceMemories.toSnippets().joinToString("\n")}\n\nDialogue:\n${turns.toMemoryContent()}")
        ), temperature = 0.2, maxTokens = 1200)).text.trim()
        }.getOrDefault("")
        val content = generated.takeIf { it.length >= 40 } ?: fallback
        val now = clock()
        val artifact = OutputArtifactEntity(id = UUID.randomUUID().toString(), domainId = domainId, type = artifactType,
            title = artifactTitle(artifactType, summary.title), content = content, sourceSessionIds = sessionId,
            sourceMemoryIds = sourceMemories.joinToString(",") { it.id }, status = "draft", createdAt = now, updatedAt = now)
        dao.upsert(artifact)
        Log.i(AiEarbudLog.MEMORY, "artifact_saved id=${artifact.id.take(8)} type=${artifact.type}")
        return artifact
    }

    suspend fun generateMaterialStudyPlan(memory: MemoryCardEntity): MaterialStudyPlanGenerationResult {
        ensureDefaultDomain()
        val artifactDao = outputArtifactDao ?: error("Output artifact storage is unavailable")
        val questionDao = openQuestionDao ?: error("Open question storage is unavailable")
        val domainId = memory.domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID }
        val domain = domainDao?.getById(domainId)
        val fallback = MaterialStudyPlanner.buildPlan(title = memory.title, summary = memory.summary, content = memory.content, keywords = memory.keywords, topics = memory.topics)
        val model = runCatching { llmModelProvider() }.getOrElse { "mock-short-zh" }
        val generated = runCatching { llmProvider.complete(ChatRequest(model = model, messages = listOf(
            ChatMessage(role = "system", content = "You create a Markdown study plan for one imported source in AiEarbudMemory.\nAnswer in Chinese unless the source is mostly another language.\nGround every claim in the supplied source text only.\nDo not invent external facts or claim web validation.\nInclude exactly these sections:\n# Source Summary\n## Summary\n## Key Takeaways\n## Main Variables and Concepts\n## Open Questions\n## Next Actions\n## Source"),
            ChatMessage(role = "user", content = "Domain:\n${domain?.toPromptContext().orEmpty()}\n\nSource title:\n${memory.title}\n\nSource summary:\n${memory.summary}\n\nSource keywords:\n${memory.keywords}\n\nSource topics:\n${memory.topics}\n\nSource content:\n${memory.content.take(12_000)}")
        ), temperature = 0.2, maxTokens = 1600)).text.trim()
        }.getOrDefault("")
        val llmPlan = MaterialStudyPlanner.fromLlmMarkdown(fallback, generated)
        val plan = llmPlan ?: fallback
        val now = clock()
        val artifact = OutputArtifactEntity(id = UUID.randomUUID().toString(), domainId = domainId, type = "source_summary",
            title = plan.title.take(100), content = plan.markdown, sourceSessionIds = memory.sourceSessionId.orEmpty(),
            sourceMemoryIds = memory.id, status = "draft", createdAt = now, updatedAt = now)
        artifactDao.upsert(artifact)
        val questions = plan.openQuestions.filter { it.isNotBlank() }.distinct().take(8).map { q ->
            OpenQuestionEntity(id = UUID.randomUUID().toString(), domainId = domainId, sessionId = memory.sourceSessionId, summaryId = null,
                question = q, status = "open", sourceTurnIds = "memory:${memory.id}", createdAt = now, updatedAt = now)
        }
        questionDao.upsertAll(questions)
        Log.i(AiEarbudLog.MEMORY, "material_study_plan_saved questions=${questions.size}")
        return MaterialStudyPlanGenerationResult(artifact = artifact, questionCount = questions.size, usedLlm = llmPlan != null)
    }

    suspend fun sendText(sessionId: String, text: String): SendTextResult {
        val startedAt = SystemClock.elapsedRealtime()
        ensureDefaultDomain()
        val session = sessionDao.getById(sessionId)
        val domainId = session?.domainId?.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID } ?: BuiltInDomains.DEFAULT_DOMAIN_ID
        domainDao?.markActive(domainId, clock())
        val userTurn = createTurn(sessionId = sessionId, role = "user", content = text, providerKind = "debug_text", providerModel = "manual")
        turnDao.insertWithFts(userTurn, userTurn.toFts())
        val parsedCommand = VoiceCommandParser.parse(text)
        var assistantText: String; var assistantProviderModel = "local-command"
        var ragMemoryCount: Int; var injectedMemorySnippets: List<String>
        var contextExplanations = emptyList<String>()
        var webSearchSummary: WebSearchSummary? = null; var webSearchSnippets = emptyList<String>()
        var pendingMemorySave: MemorySavePreview? = null; var pendingMemoryRecallQuery: String? = null
        var pendingMemoryRecallCandidates = emptyList<MemoryCardEntity>()
        var pendingMemorySaveTargetCandidates = emptyList<MemoryCardEntity>()
        var workflowIntent: ConversationWorkflowIntent? = null
        var generatedArtifact: OutputArtifactEntity? = null

        if (parsedCommand != null) {
            val commandResult = commandHandler.handleCommand(sessionId, domainId, userTurn, parsedCommand)
            assistantText = commandResult.text; injectedMemorySnippets = commandResult.injectedMemorySnippets
            ragMemoryCount = commandResult.injectedMemorySnippets.size; pendingMemorySave = commandResult.pendingMemorySave
            pendingMemoryRecallQuery = commandResult.pendingMemoryRecallQuery
            pendingMemoryRecallCandidates = commandResult.pendingMemoryRecallCandidates
            pendingMemorySaveTargetCandidates = commandResult.pendingMemorySaveTargetCandidates
        } else if (ConversationIntentRouter.route(text)?.also { workflowIntent = it } != null) {
            val workflowResult = workflowHandler.handle(sessionId, domainId, workflowIntent!!)
            assistantText = workflowResult.text; injectedMemorySnippets = workflowResult.injectedMemorySnippets
            ragMemoryCount = injectedMemorySnippets.size; generatedArtifact = workflowResult.generatedArtifact
            assistantProviderModel = workflowIntent!!.action.name.lowercase()
        } else {
            var directAssistantText: String? = null
            var webSearchContext: WebSearchContext? = null
            WebSearchPlanner.plan(text)?.let { plan ->
                val provider = webSearchProvider
                if (provider == null) { directAssistantText = "联网搜索还没有接入到当前构建。"; assistantProviderModel = "web-search-unavailable" }
                else {
                    runCatching {
                        val result = provider.search(WebSearchRequest(query = plan.query, keywords = plan.keywords))
                        WebSearchVerifier.verify(plan, result)
                    }.onSuccess { context ->
                        webSearchContext = context; webSearchSummary = context.summary; webSearchSnippets = context.toSnippets()
                        Log.i(AiEarbudLog.SEARCH, "web_search_context query=${plan.query} hits=${context.hits.size}")
                    }.onFailure { error -> directAssistantText = "联网搜索失败：${error.safeProviderMessage()}"; assistantProviderModel = "web-search-error" }
                }
            }
            val llmModel = llmModelProvider()
            val recentMessages = turnDao.getTurnsForSession(sessionId).filterNot { it.id == userTurn.id }.toRecentChatMessages()
            val selectedMemoryIds = stateManager.getContextMemoryIds(sessionId)
            val ragContext = if (stateManager.isMemoryDisabled(sessionId) || selectedMemoryIds.isEmpty()) null
            else ragRetriever.retrieveSelected(memoryIds = selectedMemoryIds, sessionId = sessionId, turnId = userTurn.id, query = text)
            val memoryContext = ragContext?.promptContext.orEmpty()
            injectedMemorySnippets = ragContext?.snippets.orEmpty().distinct()
            contextExplanations = ragContext?.memories.orEmpty().toContextExplanations(text)
            ragMemoryCount = injectedMemorySnippets.size
            assistantText = directAssistantText ?: llmProvider.complete(ChatRequest(
                model = llmModel,
                messages = buildList {
                    add(ChatMessage(role = "system", content = baseSystemPrompt(customPrompt = systemPromptProvider(), ragContext = memoryContext, webSearchContext = webSearchContext?.toPromptContext().orEmpty())))
                    addAll(recentMessages); add(ChatMessage(role = "user", content = text))
                }, temperature = 0.2, maxTokens = 320
            )).text.also { assistantProviderModel = llmModel }
        }
        val assistantTurn = createTurn(sessionId = sessionId, role = "assistant", content = assistantText, providerKind = "llm", providerModel = assistantProviderModel)
        turnDao.insertWithFts(assistantTurn, assistantTurn.toFts())
        Log.d(AiEarbudLog.LLM, "conversation_turn_saved elapsed=${SystemClock.elapsedRealtime() - startedAt}ms")
        return SendTextResult(userTurn = userTurn, assistantTurn = assistantTurn, commandIntent = parsedCommand?.intent,
            ragMemoryCount = ragMemoryCount, injectedMemorySnippets = injectedMemorySnippets,
            contextExplanations = contextExplanations, webSearchSummary = webSearchSummary, webSearchSnippets = webSearchSnippets,
            pendingMemorySave = pendingMemorySave, pendingMemoryRecallQuery = pendingMemoryRecallQuery,
            pendingMemoryRecallCandidates = pendingMemoryRecallCandidates,
            pendingMemorySaveTargetCandidates = pendingMemorySaveTargetCandidates,
            contextMemoryIds = stateManager.getContextMemoryIds(sessionId), workflowIntent = workflowIntent,
            generatedArtifact = generatedArtifact)
    }

    suspend fun confirmMemorySave(preview: MemorySavePreview): MemoryCardEntity {
        preview.targetMemoryId?.let { memoryId ->
            memoryRepository.mergeMemory(memoryId = memoryId, title = preview.title, summary = preview.summary,
                content = preview.content, type = preview.type, keywords = preview.keywords, topics = preview.topics,
                entities = preview.entities, domainId = preview.domainId, projectTag = preview.projectTag,
                sourceTurnId = preview.sourceTurnId, sourceTurnIds = preview.sourceTurnIds, confidence = preview.confidence)?.let { return it }
        }
        val created = memoryRepository.createMemory(title = preview.title, summary = preview.summary, content = preview.content,
            type = preview.type, keywords = preview.keywords, topics = preview.topics, entities = preview.entities,
            domainId = preview.domainId, projectTag = preview.projectTag, sourceSessionId = preview.sourceSessionId,
            sourceTurnId = preview.sourceTurnId, sourceTurnIds = preview.sourceTurnIds, confidence = preview.confidence, userPinned = preview.userPinned)
        sessionDao.incrementMemoryCount(preview.sourceSessionId)
        return created
    }

    private suspend fun ensureDefaultDomain() {
        val dao = domainDao ?: return
        if (dao.getById(BuiltInDomains.DEFAULT_DOMAIN_ID) != null) return
        val now = clock()
        dao.upsert(DomainEntity(id = BuiltInDomains.DEFAULT_DOMAIN_ID, name = BuiltInDomains.DEFAULT_DOMAIN_NAME,
            description = "", learningGoal = "", currentQuestion = "", keywords = "", status = "active",
            createdAt = now, updatedAt = now, lastActiveAt = now))
    }

    private fun createTurn(sessionId: String, role: String, content: String, providerKind: String?, providerModel: String?): TurnEntity =
        TurnEntity(id = UUID.randomUUID().toString(), sessionId = sessionId, role = role, content = content,
            audioUri = null, providerKind = providerKind, providerModel = providerModel, latencyMs = null, createdAt = clock())

    private fun baseSystemPrompt(customPrompt: String, ragContext: String, webSearchContext: String = ""): String =
        buildString {
            appendLine(DEFAULT_SYSTEM_PROMPT)
            if (customPrompt.isNotBlank()) { appendLine(); appendLine("Additional user-configured response preferences:"); appendLine(customPrompt.trim()) }
            if (ragContext.isNotBlank()) { appendLine(); appendLine(ragContext) }
            if (webSearchContext.isNotBlank()) { appendLine(); appendLine(webSearchContext) }
        }
}
