package com.aiearbudmemory

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.aiearbudmemory.data.AiEarbudMemoryDatabase
import com.aiearbudmemory.memory.MemoryRepository
import com.aiearbudmemory.memory.MemoryEmbeddingStatus
import com.aiearbudmemory.providers.EmbeddingProvider
import com.aiearbudmemory.providers.EmbeddingRequest
import com.aiearbudmemory.providers.EmbeddingResult
import com.aiearbudmemory.rag.RagRetriever
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomRagTest {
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
    fun memoryCardsCanBeCreatedAndSearchedWithFts() = runTest {
        val repository = MemoryRepository(database.memoryDao())
        repository.createMemory(
            title = "蓝牙耳机项目",
            content = "用户正在做 Android AI 蓝牙耳机助手。",
            type = "fact"
        )

        val results = repository.search("耳机助手")

        assertEquals(1, results.size)
        assertEquals("fact", results.first().type)
        assertTrue(results.first().content.contains("蓝牙耳机"))
        assertTrue(results.first().keywords.contains("蓝牙"))
        assertTrue(results.first().topics.isNotBlank())
    }

    @Test
    fun ragRetrievesLocalMemoryAndWritesAuditEvent() = runTest {
        val repository = MemoryRepository(database.memoryDao())
        val retriever = RagRetriever(repository, database.ragEventDao())
        repository.createMemory(
            title = "回复偏好",
            content = "用户喜欢简短中文回复。",
            type = "preference"
        )

        val context = retriever.retrieve(
            query = "请简短回复",
            sessionId = "session-1",
            turnId = "turn-1"
        )

        assertEquals(1, context.memories.size)
        assertTrue(context.promptContext.contains("Relevant user memory"))
        assertTrue(context.promptContext.contains("topics:"))
        assertTrue(context.promptContext.contains("keywords:"))
    }

    @Test
    fun ragRetrievalIsScopedToSelectedDomain() = runTest {
        val repository = MemoryRepository(database.memoryDao())
        val retriever = RagRetriever(repository, database.ragEventDao())
        val earbudMemory = repository.createMemory(
            title = "AI 耳机路线",
            content = "蓝牙耳机 AI 助手需要通信音频路由和长期记忆。",
            type = "concept",
            domainId = "domain-earbud"
        )
        val semiMemory = repository.createMemory(
            title = "半导体路线",
            content = "蓝牙耳机芯片供应链属于另一个半导体研究领域。",
            type = "concept",
            domainId = "domain-semi"
        )

        val context = retriever.retrieve(
            query = "蓝牙耳机路线",
            sessionId = "session-domain",
            turnId = "turn-domain",
            domainId = "domain-earbud",
            limit = 5
        )

        assertEquals(1, context.memories.size)
        assertEquals("domain-earbud", context.memories.first().domainId)
        assertTrue(context.promptContext.contains("通信音频路由"))
        assertTrue(!context.promptContext.contains("半导体研究领域"))
        val event = database.ragEventDao().listAll().first()
        assertEquals("domain_hybrid_fts_cosine:domain-earbud", event.strategy)
        assertTrue(event.selectedMemoryIds.contains(earbudMemory.id))
        assertTrue(!event.selectedMemoryIds.contains(semiMemory.id))
    }

    @Test
    fun hybridSearchUsesStoredLocalEmbeddingsWhenAvailable() = runTest {
        val repository = MemoryRepository(
            memoryDao = database.memoryDao(),
            embeddingDao = database.embeddingDao(),
            embeddingProvider = KeywordEmbeddingProvider(),
            embeddingModelProvider = { "test-embedding" }
        )
        val bluetooth = repository.createMemory(
            title = "蓝牙耳机项目",
            content = "用户正在做蓝牙耳机 AI 助手，需要记忆和 RAG。",
            type = "project"
        )
        repository.createMemory(
            title = "午饭",
            content = "今天午饭吃番茄鸡蛋面。",
            type = "note"
        )

        val results = repository.hybridSearch("蓝牙耳机助手", limit = 1)

        assertEquals(MemoryEmbeddingStatus.READY, bluetooth.embeddingStatus)
        assertEquals(bluetooth.id, results.first().id)
    }

    @Test
    fun embeddingFailureStillSavesMemoryAndKeepsFtsSearchable() = runTest {
        val repository = MemoryRepository(
            memoryDao = database.memoryDao(),
            embeddingDao = database.embeddingDao(),
            embeddingProvider = FailingEmbeddingProvider(),
            embeddingModelProvider = { "broken-embedding" }
        )

        val saved = repository.createMemory(
            title = "失败降级",
            content = "embedding 失败时仍然保存蓝牙耳机记忆。",
            type = "note"
        )
        val results = repository.hybridSearch("蓝牙耳机", limit = 3)

        assertEquals(MemoryEmbeddingStatus.FAILED, saved.embeddingStatus)
        assertEquals(saved.id, results.first().id)
    }

    @Test
    fun projectTagsAreIndexedExportedAndEditable() = runTest {
        val repository = MemoryRepository(database.memoryDao())
        val saved = repository.createMemory(
            title = "蓝牙助手",
            content = "需要支持耳机输入、记忆召回和本地索引。",
            type = "project",
            projectTag = "耳机项目"
        )

        val searched = repository.search("耳机项目")
        val updated = repository.updateMemory(
            memoryId = saved.id,
            title = "蓝牙助手二期",
            content = "新增关键词索引、主题索引和主要内容摘要。",
            type = "project",
            projectTag = "二期项目"
        )
        repository.setPinned(saved.id, true)
        val exportJson = repository.exportMemoriesJson()

        assertEquals(saved.id, searched.first().id)
        assertTrue(updated?.keywords.orEmpty().contains("关键词"))
        assertTrue(exportJson.contains("\"project_tag\": \"二期项目\""))
        assertTrue(repository.search("二期项目").first().userPinned)

        repository.deleteMemory(saved.id)
        assertTrue(repository.search("二期项目").isEmpty())
    }

    private class KeywordEmbeddingProvider : EmbeddingProvider {
        override suspend fun embed(request: EmbeddingRequest): EmbeddingResult =
            EmbeddingResult(
                vectors = request.input.map { input ->
                    if (input.contains("蓝牙") || input.contains("耳机")) {
                        floatArrayOf(1.0f, 0.0f)
                    } else {
                        floatArrayOf(0.0f, 1.0f)
                    }
                },
                dimensions = 2
            )
    }

    private class FailingEmbeddingProvider : EmbeddingProvider {
        override suspend fun embed(request: EmbeddingRequest): EmbeddingResult {
            error("embedding unavailable")
        }
    }
}

