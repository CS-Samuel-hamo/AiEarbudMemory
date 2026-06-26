package com.aiearbudmemory

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.aiearbudmemory.conversation.ArtifactGenerationOptions
import com.aiearbudmemory.conversation.ConversationRepository
import com.aiearbudmemory.data.AiEarbudMemoryDatabase
import com.aiearbudmemory.data.DomainEntity
import com.aiearbudmemory.data.OpenQuestionEntity
import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.data.SessionSummaryEntity
import com.aiearbudmemory.memory.MemoryRepository
import com.aiearbudmemory.providers.ChatRequest
import com.aiearbudmemory.providers.ChatResult
import com.aiearbudmemory.providers.LlmProvider
import com.aiearbudmemory.providers.MockLlmProvider
import com.aiearbudmemory.rag.RagRetriever
import com.aiearbudmemory.voicecommands.VoiceCommandIntent
import com.aiearbudmemory.websearch.WebSearchHit
import com.aiearbudmemory.websearch.WebSearchProvider
import com.aiearbudmemory.websearch.WebSearchRequest
import com.aiearbudmemory.websearch.WebSearchResult
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConversationRepositoryTest {
    private lateinit var database: AiEarbudMemoryDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AiEarbudMemoryDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun textDebugConversationSavesEveryTurn() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider()
        )
        val session = repository.createDebugSession()

        val result = repository.sendText(session.id, "你好")
        val turns = database.turnDao().getTurnsForSession(session.id)

        assertEquals("user", result.userTurn.role)
        assertEquals("assistant", result.assistantTurn.role)
        assertEquals(2, turns.size)
    }

    @Test
    fun commandIsParsedAndNotSentToRealProvider() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider()
        )
        val session = repository.createDebugSession()

        val result = repository.sendText(session.id, "打开设置")
        val turns = database.turnDao().getTurnsForSession(session.id)

        assertEquals(VoiceCommandIntent.OpenSettings, result.commandIntent)
        assertTrue(turns.last().content.contains("设置"))
    }

    @Test
    fun savePreviousTextCommandCreatesSearchableMemory() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider()
        )
        val session = repository.createDebugSession()

        repository.sendText(session.id, "我们做一个蓝牙耳机 AI 助手")
        val saveResult = repository.sendText(session.id, "保存刚才这段")
        repository.confirmMemorySave(saveResult.pendingMemorySave!!)
        val searchResults = memoryRepository.search("蓝牙耳机")

        assertEquals(VoiceCommandIntent.SaveMemory, saveResult.commandIntent)
        assertTrue(saveResult.pendingMemorySave != null)
        assertEquals(1, searchResults.size)
        assertTrue(searchResults.first().content.contains("蓝牙耳机"))
        assertTrue(searchResults.first().content.contains("用户：我们做一个蓝牙耳机 AI 助手"))
        assertTrue(searchResults.first().content.contains("助手："))
    }

    @Test
    fun saveMemoryUsesStructuredLlmExtractionWhenAvailable() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = JsonMemoryLlmProvider(),
            ragEventDao = database.ragEventDao()
        )
        val session = repository.createDebugSession()

        repository.sendText(session.id, "我们要把 DeepSeek API 接到蓝牙耳机助手里")
        repository.sendText(session.id, "还要保存关键词、主题和实体")
        val save = repository.sendText(session.id, "记住这个")
        repository.confirmMemorySave(save.pendingMemorySave!!)
        val searchResults = memoryRepository.search("DeepSeek 实体")

        assertEquals(VoiceCommandIntent.SaveMemory, save.commandIntent)
        assertTrue(save.pendingMemorySave != null)
        assertEquals(1, searchResults.size)
        val saved = searchResults.first()
        assertEquals("蓝牙耳机助手 DeepSeek 接入", saved.title)
        assertTrue(saved.summary.contains("DeepSeek API"))
        assertTrue(saved.keywords.contains("DeepSeek"))
        assertTrue(saved.topics.contains("蓝牙耳机助手"))
        assertTrue(saved.entities.contains("DeepSeek API"))
        assertTrue(saved.sourceTurnIds.isNotBlank())
        assertTrue(!saved.content.contains("用户："))
    }

    @Test
    fun saveMemoryCommandStoresWholeSessionDialogueAndSkipsCommands() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider()
        )
        val session = repository.createDebugSession()

        repository.sendText(session.id, "打开设置")
        repository.sendText(session.id, "我们做一个蓝牙耳机 AI 助手")
        repository.sendText(session.id, "它需要保存对话记忆")
        val save = repository.sendText(session.id, "记住这个")
        repository.confirmMemorySave(save.pendingMemorySave!!)
        val searchResults = memoryRepository.search("蓝牙耳机")

        assertTrue(save.pendingMemorySave != null)
        assertEquals(1, searchResults.size)
        val saved = searchResults.first().content
        assertTrue(saved.contains("用户：我们做一个蓝牙耳机 AI 助手"))
        assertTrue(saved.contains("用户：它需要保存对话记忆"))
        assertTrue(saved.contains("助手："))
        assertTrue(!saved.contains("打开设置"))
        assertTrue(!saved.contains("已准备打开设置页"))
        assertTrue(!saved.contains("记住这个"))
        assertTrue(!saved.contains("已保存为记忆"))
    }

    @Test
    fun saveMemoryCommandDoesNotTruncateCurrentSessionDialogue() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider()
        )
        val session = repository.createDebugSession()

        repeat(6) { index ->
            repository.sendText(session.id, "第${index + 1}段蓝牙耳机助手需求")
        }
        val save = repository.sendText(session.id, "记住这个")
        repository.confirmMemorySave(save.pendingMemorySave!!)
        val searchResults = memoryRepository.search("第1段")

        assertTrue(save.pendingMemorySave != null)
        assertEquals(1, searchResults.size)
        val saved = searchResults.first().content
        assertTrue(saved.contains("用户：第1段蓝牙耳机助手需求"))
        assertTrue(saved.contains("用户：第6段蓝牙耳机助手需求"))
    }

    @Test
    fun saveMemoryCreatesNewMemoryWhenNoContextIsSelected() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val existing = memoryRepository.createMemory(
            title = "蓝牙耳机助手项目",
            content = "用户正在做蓝牙耳机 AI 助手。",
            type = "project"
        )
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider(),
            ragEventDao = database.ragEventDao()
        )
        val session = repository.createDebugSession()

        repository.sendText(session.id, "蓝牙耳机助手项目还要支持什么")
        repository.sendText(session.id, "还需要支持关键词索引和主题索引")
        val saveResult = repository.sendText(session.id, "记住这个")
        repository.confirmMemorySave(saveResult.pendingMemorySave!!)
        val searchResults = memoryRepository.search("关键词索引")

        assertEquals(VoiceCommandIntent.SaveMemory, saveResult.commandIntent)
        assertFalse(saveResult.pendingMemorySave?.willMerge == true)
        assertEquals(1, searchResults.size)
        assertFalse(existing.id == searchResults.first().id)
        assertTrue(searchResults.first().content.contains("关键词索引"))
        assertTrue(searchResults.first().keywords, searchResults.first().keywords.contains("关键词"))
        assertTrue(searchResults.first().topics.isNotBlank())
    }

    @Test
    fun recallCommandShowsCandidatesAndOnlyConfirmedContextCanBeUpdated() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val existing = memoryRepository.createMemory(
            title = "蓝牙耳机项目",
            content = "用户正在做蓝牙耳机 AI 助手。",
            type = "project"
        )
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider(),
            ragEventDao = database.ragEventDao()
        )
        val session = repository.createDebugSession()

        val recall = repository.sendText(session.id, "调用上次关于蓝牙耳机项目的记忆")
        val select = repository.sendText(session.id, "用第1条")
        repository.sendText(session.id, "还要加入本地向量检索")
        val save = repository.sendText(session.id, "记住这个")
        repository.confirmMemorySave(save.pendingMemorySave!!)
        val searchResults = memoryRepository.search("本地向量检索")

        assertEquals(VoiceCommandIntent.RecallMemory, recall.commandIntent)
        assertTrue(recall.pendingMemoryRecallCandidates.isNotEmpty())
        assertEquals(VoiceCommandIntent.SelectMemoryContext, select.commandIntent)
        assertEquals(listOf(existing.id), select.contextMemoryIds)
        assertEquals(VoiceCommandIntent.SaveMemory, save.commandIntent)
        assertTrue(save.pendingMemorySave?.willMerge == true)
        assertEquals(existing.id, searchResults.first().id)
        assertTrue(searchResults.first().content.contains("补充"))
        assertTrue(searchResults.first().content.contains("本地向量检索"))
    }

    @Test
    fun recallCandidateDoesNotMakeFollowingSaveAppendUntilSelected() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val existing = memoryRepository.createMemory(
            title = "蓝牙耳机项目",
            content = "用户正在做蓝牙耳机 AI 助手。",
            type = "project"
        )
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider(),
            ragEventDao = database.ragEventDao()
        )
        val session = repository.createDebugSession()

        val recall = repository.sendText(session.id, "调用上次关于蓝牙耳机项目的记忆")
        repository.sendText(session.id, "还要加入本地向量检索")
        val save = repository.sendText(session.id, "记住这个")
        val saved = repository.confirmMemorySave(save.pendingMemorySave!!)

        assertEquals(VoiceCommandIntent.RecallMemory, recall.commandIntent)
        assertTrue(recall.pendingMemoryRecallCandidates.isNotEmpty())
        assertEquals(VoiceCommandIntent.SaveMemory, save.commandIntent)
        assertTrue(save.pendingMemorySave?.willMerge == false)
        assertTrue(saved.id != existing.id)
        assertFalse(memoryRepository.getMemory(existing.id)!!.content.contains("本地向量检索"))
    }

    @Test
    fun saveToProjectCreatesIndexedProjectMemory() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider(),
            ragEventDao = database.ragEventDao()
        )
        val session = repository.createDebugSession()

        repository.sendText(session.id, "这个新话题是耳机助手二期")
        val save = repository.sendText(session.id, "保存到项目耳机助手")
        repository.confirmMemorySave(save.pendingMemorySave!!)
        val searchResults = memoryRepository.search("耳机助手")

        assertEquals(VoiceCommandIntent.SaveProjectMemory, save.commandIntent)
        assertTrue(save.pendingMemorySave != null)
        assertEquals("耳机助手", searchResults.first().projectTag)
        assertTrue(searchResults.first().topics.isNotBlank())
        assertTrue(searchResults.first().keywords.contains("耳机"))
    }

    @Test
    fun disableMemoryCommandStopsAutomaticRagForSession() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        memoryRepository.createMemory(
            title = "蓝牙耳机项目",
            content = "用户正在做蓝牙耳机 AI 助手。",
            type = "project"
        )
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider(),
            ragEventDao = database.ragEventDao()
        )
        val session = repository.createDebugSession()

        val command = repository.sendText(session.id, "不要使用历史记忆")
        val result = repository.sendText(session.id, "蓝牙耳机项目是什么")

        assertEquals(VoiceCommandIntent.DisableMemory, command.commandIntent)
        assertEquals(0, result.ragMemoryCount)
        assertTrue(!result.assistantTurn.content.contains("我记得相关信息"))
    }

    @Test
    fun webSearchInjectsCrossVerifiedContextIntoLlmWithoutSavingMemory() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val llmProvider = CapturingLlmProvider()
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = llmProvider,
            webSearchProvider = FixedWebSearchProvider(),
            ragEventDao = database.ragEventDao()
        )
        val session = repository.createDebugSession()

        val result = repository.sendText(session.id, "查一下 Android 蓝牙耳机 通话音频 路由 最新要求")

        assertEquals(true, result.webSearchSummary?.crossVerified)
        assertEquals(2, result.webSearchSummary?.independentDomains)
        assertTrue(result.webSearchSnippets.any { it.contains("android.example.com") })
        val systemPrompt = llmProvider.lastRequest?.messages?.firstOrNull()?.content.orEmpty()
        assertTrue(systemPrompt.contains("Live web search context"))
        assertTrue(systemPrompt.contains("Cross-check: verified"))
        assertEquals(0, memoryRepository.search("Android").size)
    }

    @Test
    fun customSystemPromptIsInjectedIntoLlmRequest() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val llmProvider = CapturingLlmProvider()
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = llmProvider,
            ragEventDao = database.ragEventDao(),
            systemPromptProvider = { "你是一个测试用耳机助手，只回答一句话。" }
        )
        val session = repository.createDebugSession()

        repository.sendText(session.id, "你好")

        val systemPrompt = llmProvider.lastRequest?.messages?.firstOrNull()?.content.orEmpty()
        assertTrue(systemPrompt.contains("测试用耳机助手"))
    }

    @Test
    fun artifactGenerationOptionsAreInjectedIntoLlmRequest() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val llmProvider = CapturingLlmProvider()
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = llmProvider,
            sessionSummaryDao = database.sessionSummaryDao(),
            outputArtifactDao = database.outputArtifactDao(),
            ragEventDao = database.ragEventDao()
        )
        val session = repository.createDebugSession()

        repository.sendText(session.id, "我们讨论 AI 耳机行业地图")
        repository.generateOutputArtifact(
            sessionId = session.id,
            type = "industry_map",
            options = ArtifactGenerationOptions(
                depth = ArtifactGenerationOptions.DEPTH_DETAILED,
                purpose = ArtifactGenerationOptions.PURPOSE_RESEARCH,
                includeContrarian = false,
                includeActions = true
            )
        )

        val prompt = llmProvider.lastRequest?.messages?.lastOrNull()?.content.orEmpty()
        assertTrue(prompt.contains("Artifact type: industry_map"))
        assertTrue(prompt.contains("Output options:"))
        assertTrue(prompt.contains("detailed and source-rich"))
        assertTrue(prompt.contains("research and analysis"))
        assertTrue(prompt.contains("counterargument or risk section: no"))
        assertTrue(prompt.contains("concrete next actions: yes"))
    }

    @Test
    fun weeklyReviewUsesCurrentDomainAssetsOnly() = runTest {
        val now = 10_000_000L
        val memoryRepository = MemoryRepository(database.memoryDao(), clock = { now })
        val aiDomain = domain("domain-ai-earbud", "AI 耳机")
        val otherDomain = domain("domain-macro", "宏观")
        database.domainDao().upsert(aiDomain)
        database.domainDao().upsert(otherDomain)
        database.sessionSummaryDao().upsert(
            summary(
                id = "summary-ai",
                sessionId = "session-ai",
                domainId = aiDomain.id,
                title = "AI 耳机本周学习",
                body = "本周验证普通蓝牙耳机作为 AI 学习入口。"
            )
        )
        database.sessionSummaryDao().upsert(
            summary(
                id = "summary-macro",
                sessionId = "session-macro",
                domainId = otherDomain.id,
                title = "宏观学习",
                body = "讨论利率周期。"
            )
        )
        database.openQuestionDao().upsert(
            OpenQuestionEntity(
                id = "question-ai",
                domainId = aiDomain.id,
                sessionId = "session-ai",
                summaryId = "summary-ai",
                question = "蓝牙麦克风链路如何验证？",
                status = "open",
                sourceTurnIds = "turn-ai",
                createdAt = now,
                updatedAt = now
            )
        )
        database.outputArtifactDao().upsert(
            OutputArtifactEntity(
                id = "artifact-other",
                domainId = otherDomain.id,
                type = "study_note",
                title = "宏观笔记",
                content = "利率周期内容",
                sourceSessionIds = "session-macro",
                sourceMemoryIds = "",
                status = "draft",
                createdAt = now,
                updatedAt = now
            )
        )
        memoryRepository.createMemory(
            title = "AI 耳机入口",
            content = "普通蓝牙耳机可以作为 AI 助手入口。",
            domainId = aiDomain.id
        )
        memoryRepository.createMemory(
            title = "利率周期",
            content = "这是另一个领域的记忆。",
            domainId = otherDomain.id
        )
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider(),
            domainDao = database.domainDao(),
            sessionSummaryDao = database.sessionSummaryDao(),
            openQuestionDao = database.openQuestionDao(),
            outputArtifactDao = database.outputArtifactDao(),
            ragEventDao = database.ragEventDao(),
            clock = { now }
        )
        val session = repository.createDebugSession(aiDomain.id)

        val review = repository.generateWeeklyReviewArtifact(session.id)

        assertEquals("weekly_review", review.type)
        assertEquals(aiDomain.id, review.domainId)
        assertTrue(review.title.contains("AI 耳机"))
        assertTrue(review.content.contains("本周验证普通蓝牙耳机"))
        assertTrue(review.content.contains("蓝牙麦克风链路"))
        assertTrue(review.content.contains("AI 耳机入口"))
        assertFalse(review.content.contains("利率周期"))
        assertFalse(review.content.contains("宏观笔记"))
    }

    @Test
    fun ordinaryConversationDoesNotInjectDomainContextIntoLlmRequest() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val llmProvider = CapturingLlmProvider()
        val domain = DomainEntity(
            id = "domain-ai-earbud",
            name = "AI 耳机",
            description = "用普通蓝牙耳机作为 AI 学习入口",
            learningGoal = "形成可导出的领域资产",
            currentQuestion = "如何从问答沉淀成问题树？",
            keywords = "AI耳机, 领域学习, 问题树",
            status = "active",
            createdAt = 1L,
            updatedAt = 1L,
            lastActiveAt = 1L
        )
        database.domainDao().upsert(domain)
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = llmProvider,
            domainDao = database.domainDao(),
            sessionSummaryDao = database.sessionSummaryDao(),
            ragEventDao = database.ragEventDao()
        )
        val session = repository.createDebugSession(domain.id)

        repository.sendText(session.id, "这个产品主线怎么设计？")

        val systemPrompt = llmProvider.lastRequest?.messages?.firstOrNull()?.content.orEmpty()
        assertFalse(systemPrompt.contains("Current learning domain"))
        assertFalse(systemPrompt.contains(domain.name))
        assertFalse(systemPrompt.contains(domain.learningGoal))
        assertFalse(systemPrompt.contains(domain.currentQuestion))
    }

    @Test
    fun sessionSummaryOpenQuestionsContinueAndArtifactStayInDomain() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val domain = DomainEntity(
            id = "domain-ai-earbud",
            name = "AI 耳机",
            description = "长期学习 AI 耳机产品",
            learningGoal = "把问答沉淀成领域资产",
            currentQuestion = "记忆和产出如何协同",
            keywords = "AI耳机, 记忆, RAG",
            status = "active",
            createdAt = 1L,
            updatedAt = 1L,
            lastActiveAt = 1L
        )
        database.domainDao().upsert(domain)
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = JsonLearningAssetLlmProvider(),
            domainDao = database.domainDao(),
            sessionSummaryDao = database.sessionSummaryDao(),
            openQuestionDao = database.openQuestionDao(),
            outputArtifactDao = database.outputArtifactDao(),
            ragEventDao = database.ragEventDao()
        )
        val session = repository.createDebugSession(domain.id)

        repository.sendText(session.id, "我们学习蓝牙耳机 AI 助手的产品结构")
        repository.sendText(session.id, "核心问题是如何把记忆变成长期领域资产？")
        val summary = repository.summarizeSession(session.id)
        memoryRepository.createMemory(
            title = "领域资产记忆",
            content = "长期领域资产需要把摘要、开放问题、长期记忆和成果放在同一个领域下。",
            summary = "摘要、问题、记忆和成果共同构成领域资产。",
            keywords = "领域资产,记忆,开放问题",
            topics = "领域学习",
            domainId = domain.id
        )
        val continuedResult = repository.continueLastSessionWithContext(domain.id)
        val continued = continuedResult.session
        val artifact = repository.generateOutputArtifact(session.id, "question_tree")
        val questions = database.openQuestionDao().listAll()
        val continuedTurns = database.turnDao().getTurnsForSession(continued.id)

        assertEquals(domain.id, summary.domainId)
        assertTrue(summary.summary.contains("领域资产"))
        assertTrue(questions.any { it.domainId == domain.id && it.question.contains("长期领域资产") })
        assertEquals(domain.id, continued.domainId)
        assertTrue(continuedTurns.first().content.contains("已恢复上次学习"))
        assertTrue(continuedTurns.first().content.contains("待深挖问题"))
        assertTrue(continuedResult.summarySnippet?.contains("摘要") == true)
        assertTrue(continuedResult.questionSnippets.any { it.contains("长期领域资产") })
        assertTrue(continuedResult.memorySnippets.any { it.contains("领域资产记忆") })
        assertEquals(domain.id, artifact.domainId)
        assertEquals("question_tree", artifact.type)
        assertTrue(artifact.content.contains("## 问题树"))
        assertTrue(database.outputArtifactDao().listAll().any { it.id == artifact.id })
    }

    @Test
    fun continueFromOpenQuestionCreatesDomainSessionAndUpdatesCurrentQuestion() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val domain = DomainEntity(
            id = "domain-ai-earbud",
            name = "AI 耳机",
            description = "长期学习 AI 耳机产品",
            learningGoal = "把问答沉淀成领域资产",
            currentQuestion = "",
            keywords = "AI耳机, 记忆, RAG",
            status = "active",
            createdAt = 1L,
            updatedAt = 1L,
            lastActiveAt = 1L
        )
        database.domainDao().upsert(domain)
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider(),
            domainDao = database.domainDao(),
            sessionSummaryDao = database.sessionSummaryDao(),
            openQuestionDao = database.openQuestionDao(),
            outputArtifactDao = database.outputArtifactDao(),
            ragEventDao = database.ragEventDao()
        )
        val question = "如何把开放问题变成下一轮学习入口？"

        val session = repository.continueFromOpenQuestion(domain.id, question)
        val turns = database.turnDao().getTurnsForSession(session.id)
        val updatedDomain = database.domainDao().getById(domain.id)

        assertEquals(domain.id, session.domainId)
        assertTrue(session.title?.contains("深挖") == true)
        assertTrue(turns.first().content.contains(question))
        assertEquals(question, updatedDomain?.currentQuestion)
    }

    @Test
    fun workflowCommandGeneratesArtifactWithoutSavingLongTermMemory() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider(),
            domainDao = database.domainDao(),
            sessionSummaryDao = database.sessionSummaryDao(),
            openQuestionDao = database.openQuestionDao(),
            outputArtifactDao = database.outputArtifactDao(),
            ragEventDao = database.ragEventDao()
        )
        val session = repository.createDebugSession()

        repository.sendText(session.id, "我们要学习蓝牙耳机 AI 助手的商业化路径")
        val result = repository.sendText(session.id, "生成行动计划")
        val artifacts = database.outputArtifactDao().listAll()

        assertEquals("action_plan", result.generatedArtifact?.type)
        assertEquals("生成行动计划", result.workflowIntent?.displayName)
        assertEquals(1, artifacts.size)
        assertEquals(0, memoryRepository.search("商业化").size)
    }

    @Test
    fun materialStudyPlanUsesStructuredLlmMarkdownAndCreatesOpenQuestions() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MaterialStudyPlanLlmProvider(),
            domainDao = database.domainDao(),
            openQuestionDao = database.openQuestionDao(),
            outputArtifactDao = database.outputArtifactDao()
        )
        val source = memoryRepository.createMemory(
            title = "AI Earbud Source",
            summary = "普通蓝牙耳机可以成为 AI 学习入口。",
            content = "普通蓝牙耳机的优势是低成本，但风险是麦克风兼容性和隐私信任。",
            type = "source",
            keywords = "蓝牙耳机, AI 学习",
            topics = "AI耳机"
        )

        val result = repository.generateMaterialStudyPlan(source)
        val questions = database.openQuestionDao().listAll()

        assertTrue(result.usedLlm)
        assertEquals("source_summary", result.artifact.type)
        assertTrue(result.artifact.content.contains("LLM增强摘要"))
        assertEquals(result.questionCount, questions.size)
        assertTrue(questions.any { it.question.contains("验证") })
    }

    @Test
    fun materialStudyPlanFallsBackWhenLlmMarkdownIsInvalid() = runTest {
        val memoryRepository = MemoryRepository(database.memoryDao())
        val repository = ConversationRepository(
            sessionDao = database.sessionDao(),
            turnDao = database.turnDao(),
            memoryRepository = memoryRepository,
            ragRetriever = RagRetriever(memoryRepository, database.ragEventDao()),
            llmProvider = MockLlmProvider(),
            domainDao = database.domainDao(),
            openQuestionDao = database.openQuestionDao(),
            outputArtifactDao = database.outputArtifactDao()
        )
        val source = memoryRepository.createMemory(
            title = "Fallback Source",
            summary = "导入资料摘要。",
            content = "导入资料用于生成本地规则摘要和开放问题。",
            type = "source",
            keywords = "导入资料",
            topics = "资料摘要"
        )

        val result = repository.generateMaterialStudyPlan(source)

        assertFalse(result.usedLlm)
        assertEquals("source_summary", result.artifact.type)
        assertEquals(5, result.questionCount)
    }
}

private class CapturingLlmProvider : LlmProvider {
    var lastRequest: ChatRequest? = null

    override suspend fun complete(request: ChatRequest): ChatResult {
        lastRequest = request
        return ChatResult(
            text = "联网搜索后回答。",
            providerRequestId = "captured",
            usage = null
        )
    }
}

private class MaterialStudyPlanLlmProvider : LlmProvider {
    override suspend fun complete(request: ChatRequest): ChatResult =
        ChatResult(
            text = """
                # 资料摘要：AI Earbud Source

                ## 摘要
                LLM增强摘要：普通蓝牙耳机可以成为低成本 AI 学习入口，但需要验证麦克风兼容性和隐私信任。

                ## 关键要点
                - 低成本入口来自已有蓝牙耳机和用户习惯。
                - 风险集中在麦克风兼容性、后台限制和隐私信任。

                ## 主要变量与概念
                - 蓝牙耳机
                - AI 学习入口
                - 隐私信任

                ## 开放问题
                - 如何验证不同蓝牙耳机的麦克风兼容性？
                - 哪些隐私提示能降低用户使用焦虑？
                - 这一路线是否需要外部资料继续验证？

                ## 下一步行动
                - 用真机测试蓝牙耳机输入。
                - 对比手机麦克风兜底体验。

                ## 来源
                - AI Earbud Source
            """.trimIndent(),
            providerRequestId = "material-study-plan",
            usage = null
        )
}

private fun domain(id: String, name: String) = DomainEntity(
    id = id,
    name = name,
    description = "描述 $name",
    learningGoal = "学习目标 $name",
    currentQuestion = "主问题 $name",
    keywords = name,
    status = "active",
    createdAt = 1L,
    updatedAt = 1L,
    lastActiveAt = 1L
)

private fun summary(
    id: String,
    sessionId: String,
    domainId: String,
    title: String,
    body: String
) = SessionSummaryEntity(
    id = id,
    sessionId = sessionId,
    domainId = domainId,
    title = title,
    summary = body,
    keyTakeaways = "- 普通蓝牙耳机可以作为 AI 学习入口",
    openQuestions = "- 蓝牙麦克风链路如何验证？",
    nextQuestions = "- 如何降低配置门槛？",
    nextActions = "- 继续真机验证\n- 生成领域包",
    sourceTurnIds = "turn-1",
    createdAt = 10_000_000L,
    updatedAt = 10_000_000L
)

private class FixedWebSearchProvider : WebSearchProvider {
    override suspend fun search(request: WebSearchRequest): WebSearchResult =
        WebSearchResult(
            query = request.query,
            hits = listOf(
                WebSearchHit(
                    title = "Android communication audio routing for Bluetooth headsets",
                    url = "https://android.example.com/audio-routing",
                    snippet = "Android 蓝牙耳机 通话音频 路由 需要使用通信音频设备。",
                    score = 0.95
                ),
                WebSearchHit(
                    title = "Bluetooth headset communication mode notes",
                    url = "https://audio.example.org/bluetooth-sco",
                    snippet = "蓝牙耳机 通话音频 通常通过 SCO 或通信设备路由处理。",
                    score = 0.88
                )
            )
        )
}

private class JsonMemoryLlmProvider : LlmProvider {
    override suspend fun complete(request: ChatRequest): ChatResult {
        val isMemoryExtraction = request.messages.firstOrNull()?.content.orEmpty()
            .contains("extract durable memory cards", ignoreCase = true)
        val text = if (isMemoryExtraction) {
            """
            {
              "title": "蓝牙耳机助手 DeepSeek 接入",
              "summary": "本轮确认蓝牙耳机助手需要接入 DeepSeek API，并保存关键词、主题和实体索引。",
              "content": "蓝牙耳机助手需要接入 DeepSeek API；保存记忆时要生成关键词、主题和实体，方便后续召回。",
              "keywords": ["DeepSeek", "API", "蓝牙耳机助手", "关键词", "实体"],
              "topics": ["蓝牙耳机助手", "记忆索引", "LLM 接入"],
              "entities": ["DeepSeek API", "AiEarbudMemory"],
              "confidence": 0.95
            }
            """.trimIndent()
        } else {
            "普通回复。"
        }
        return ChatResult(
            text = text,
            providerRequestId = "json-memory",
            usage = null
        )
    }
}

private class JsonLearningAssetLlmProvider : LlmProvider {
    override suspend fun complete(request: ChatRequest): ChatResult {
        val system = request.messages.firstOrNull()?.content.orEmpty()
        val text = when {
            system.contains("summarize a learning session", ignoreCase = true) -> {
                """
                {
                  "title": "AI 耳机领域资产",
                  "summary": "本轮讨论如何把 AI 耳机问答沉淀为长期领域资产。",
                  "key_takeaways": ["Session 只保留过程", "长期记忆需要用户确认", "产出物进入资料库"],
                  "open_questions": ["如何把记忆变成长期领域资产？"],
                  "next_questions": ["下一步如何验证领域内 RAG 不串库？"],
                  "next_actions": ["生成问题树", "继续上次学习"]
                }
                """.trimIndent()
            }

            system.contains("Markdown learning artifact", ignoreCase = true) -> {
                """
                # 问题树：AI 耳机领域资产

                ## 问题树
                - 如何把记忆变成长期领域资产？
                - RAG 调用如何避免跨领域串库？
                - 产出物如何回到资料库和领域详情？
                """.trimIndent()
            }

            else -> "好的，继续推进。"
        }
        return ChatResult(
            text = text,
            providerRequestId = "json-learning-asset",
            usage = null
        )
    }
}
