package com.aiearbudmemory

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.aiearbudmemory.data.AiEarbudMemoryDatabase
import com.aiearbudmemory.data.LocalDataImportException
import com.aiearbudmemory.data.LocalDataImporter
import com.aiearbudmemory.memory.MemoryRepository
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalDataImporterTest {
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
    fun importJsonRestoresAssetsAndRebuildsSearchIndexes() = runTest {
        val result = LocalDataImporter(database).importJson(sampleBackupJson())

        assertEquals(9, result.total)
        assertEquals(1, result.domains)
        assertEquals(1, result.sessions)
        assertEquals(1, result.sessionSummaries)
        assertEquals(1, result.openQuestions)
        assertEquals(1, result.outputArtifacts)
        assertEquals(1, result.turns)
        assertEquals(1, result.memoryCards)
        assertEquals(1, result.ragEvents)
        assertEquals(1, result.betaEvents)

        assertEquals("AI earbud", database.domainDao().getById("domain-1")!!.name)
        assertEquals("Session title", database.sessionDao().getById("session-1")!!.title)
        assertEquals(1, database.sessionSummaryDao().listAll().size)
        assertEquals(1, database.openQuestionDao().listAll().size)
        assertEquals(1, database.outputArtifactDao().listAll().size)
        assertEquals(1, database.ragEventDao().listAll().size)
        assertEquals(1, database.betaEventDao().listAll().size)

        val memoryHits = MemoryRepository(database.memoryDao()).search("Bluetooth")
        assertEquals(1, memoryHits.size)
        assertEquals("memory-1", memoryHits.first().id)
        assertTrue(memoryHits.first().userPinned)

        val turnHits = database.turnDao().searchTurns("earbud", limit = 10)
        assertEquals(1, turnHits.size)
        assertEquals("turn-1", turnHits.first().id)
    }

    @Test
    fun repeatedImportMergesByIdInsteadOfDuplicatingRows() = runTest {
        val importer = LocalDataImporter(database)

        importer.importJson(sampleBackupJson())
        importer.importJson(sampleBackupJson())

        assertEquals(1, database.domainDao().listDomains().size)
        assertEquals(1, database.sessionDao().listSessions().size)
        assertEquals(1, database.turnDao().listTurns().size)
        assertEquals(1, database.memoryDao().listMemoryCards().size)
        assertEquals(1, database.ragEventDao().listAll().size)
        assertEquals(1, database.betaEventDao().listAll().size)
        assertEquals(1, MemoryRepository(database.memoryDao()).search("assistant").size)
    }

    @Test
    fun invalidBackupMissingRequiredIdFailsWithoutPartialImport() = runTest {
        val invalidJson = sampleBackupJson()
            .replace("\"id\": \"memory-1\",", "\"id\": \"\",")

        var error: LocalDataImportException? = null
        try {
            LocalDataImporter(database).importJson(invalidJson)
        } catch (caught: LocalDataImportException) {
            error = caught
        }

        assertTrue(error?.message.orEmpty().contains("memory_cards.id"))
        assertEquals(0, database.domainDao().listDomains().size)
        assertEquals(0, database.sessionDao().listSessions().size)
        assertEquals(0, database.memoryDao().listMemoryCards().size)
    }

    private fun sampleBackupJson(): String =
        """
        {
          "domains": [
            {
              "id": "domain-1",
              "name": "AI earbud",
              "description": "desc",
              "learning_goal": "learn deeply",
              "current_question": "what matters",
              "keywords": "ai,earbud",
              "status": "active",
              "created_at": 1,
              "updated_at": 2,
              "last_active_at": 3
            }
          ],
          "sessions": [
            {
              "id": "session-1",
              "domain_id": "domain-1",
              "title": "Session title",
              "source": "voice",
              "started_at": 10,
              "ended_at": 20,
              "summary": "session summary",
              "created_memory_count": 1
            }
          ],
          "session_summaries": [
            {
              "id": "summary-1",
              "session_id": "session-1",
              "domain_id": "domain-1",
              "title": "Summary title",
              "summary": "Summary body",
              "key_takeaways": "takeaway",
              "open_questions": "open?",
              "next_questions": "next?",
              "next_actions": "do it",
              "source_turn_ids": "turn-1",
              "created_at": 30,
              "updated_at": 40
            }
          ],
          "open_questions": [
            {
              "id": "question-1",
              "domain_id": "domain-1",
              "session_id": "session-1",
              "summary_id": "summary-1",
              "question": "Why?",
              "status": "open",
              "source_turn_ids": "turn-1",
              "created_at": 50,
              "updated_at": 60
            }
          ],
          "output_artifacts": [
            {
              "id": "artifact-1",
              "domain_id": "domain-1",
              "type": "study_note",
              "title": "Note",
              "content": "# Note",
              "source_session_ids": "session-1",
              "source_memory_ids": "memory-1",
              "status": "draft",
              "created_at": 70,
              "updated_at": 80
            }
          ],
          "turns": [
            {
              "id": "turn-1",
              "session_id": "session-1",
              "role": "user",
              "content": "We build a Bluetooth earbud AI assistant",
              "provider_kind": "stt",
              "provider_model": "local",
              "created_at": 90
            }
          ],
          "memory_cards": [
            {
              "id": "memory-1",
              "domain_id": "domain-1",
              "type": "concept",
              "title": "Bluetooth AI assistant",
              "project_tag": "project",
              "summary": "short",
              "topics": "earbud",
              "keywords": "bluetooth,ai",
              "entities": "GM1910",
              "content": "long content about Bluetooth assistant",
              "embedding_status": "missing",
              "source_session_id": "session-1",
              "source_turn_id": "turn-1",
              "source_turn_ids": "turn-1",
              "confidence": 0.9,
              "user_pinned": true,
              "is_archived": false,
              "created_at": 100,
              "updated_at": 110,
              "last_used_at": null
            }
          ],
          "rag_events": [
            {
              "id": "rag-1",
              "session_id": "session-1",
              "turn_id": "turn-1",
              "query": "Bluetooth",
              "selected_memory_ids": "memory-1",
              "strategy": "fts",
              "created_at": 120
            }
          ],
          "beta_events": [
            {
              "id": "beta-1",
              "name": "test_step_passed",
              "domain_id": "domain-1",
              "session_id": "session-1",
              "metadata": "{}",
              "created_at": 130
            }
          ]
        }
        """.trimIndent()
}
