package com.aiearbudmemory.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ProviderConfigDao {
    @Query("SELECT * FROM provider_configs ORDER BY kind, display_name")
    fun observeAll(): Flow<List<ProviderConfigEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(config: ProviderConfigEntity)
}

@Dao
interface SessionDao {
    @Query("SELECT * FROM sessions ORDER BY started_at DESC")
    fun observeSessions(): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions ORDER BY started_at DESC")
    suspend fun listSessions(): List<SessionEntity>

    @Query("SELECT * FROM sessions WHERE domain_id = :domainId ORDER BY started_at DESC")
    fun observeSessionsForDomain(domainId: String): Flow<List<SessionEntity>>

    @Query("SELECT * FROM sessions WHERE domain_id = :domainId ORDER BY started_at DESC LIMIT 1")
    suspend fun latestForDomain(domainId: String): SessionEntity?

    @Query("SELECT * FROM sessions WHERE id = :id")
    suspend fun getById(id: String): SessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(session: SessionEntity)

    @Query("UPDATE sessions SET created_memory_count = created_memory_count + 1 WHERE id = :sessionId")
    suspend fun incrementMemoryCount(sessionId: String)

    @Query("UPDATE sessions SET ended_at = :endedAt WHERE id = :sessionId")
    suspend fun markEnded(sessionId: String, endedAt: Long)

    @Query("UPDATE sessions SET summary = :summary, title = :title WHERE id = :sessionId")
    suspend fun updateSummary(sessionId: String, title: String, summary: String)
}

@Dao
interface TurnDao {
    @Query("SELECT * FROM turns WHERE session_id = :sessionId ORDER BY created_at ASC")
    fun observeTurns(sessionId: String): Flow<List<TurnEntity>>

    @Query("SELECT * FROM turns WHERE session_id = :sessionId ORDER BY created_at ASC")
    suspend fun getTurnsForSession(sessionId: String): List<TurnEntity>

    @Query("SELECT * FROM turns ORDER BY created_at DESC LIMIT :limit")
    fun observeRecentTurns(limit: Int): Flow<List<TurnEntity>>

    @Query("SELECT * FROM turns ORDER BY created_at ASC")
    suspend fun listTurns(): List<TurnEntity>

    @Query("SELECT * FROM turns WHERE id IN (:ids) ORDER BY created_at ASC")
    suspend fun getTurnsByIds(ids: List<String>): List<TurnEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(turn: TurnEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFts(fts: TurnFtsEntity)

    @Transaction
    suspend fun insertWithFts(turn: TurnEntity, fts: TurnFtsEntity) {
        insert(turn)
        insertFts(fts)
    }

    @Query(
        """
        SELECT t.* FROM turns t
        JOIN turn_fts f ON t.id = f.turn_id
        WHERE turn_fts MATCH :query
        ORDER BY t.created_at DESC
        LIMIT :limit
        """
    )
    suspend fun searchTurns(query: String, limit: Int): List<TurnEntity>
}

@Dao
interface MemoryDao {
    @Query("SELECT * FROM memory_cards WHERE is_archived = 0 ORDER BY user_pinned DESC, updated_at DESC")
    fun observeActiveMemoryCards(): Flow<List<MemoryCardEntity>>

    @Query("SELECT * FROM memory_cards WHERE is_archived = 0 AND domain_id = :domainId ORDER BY user_pinned DESC, updated_at DESC")
    fun observeActiveMemoryCardsForDomain(domainId: String): Flow<List<MemoryCardEntity>>

    @Query("SELECT * FROM memory_cards WHERE is_archived = 0 ORDER BY user_pinned DESC, updated_at DESC")
    suspend fun listActiveMemoryCards(): List<MemoryCardEntity>

    @Query("SELECT * FROM memory_cards WHERE is_archived = 0 AND domain_id = :domainId ORDER BY user_pinned DESC, updated_at DESC")
    suspend fun listActiveMemoryCardsForDomain(domainId: String): List<MemoryCardEntity>

    @Query("SELECT * FROM memory_cards ORDER BY updated_at DESC")
    suspend fun listMemoryCards(): List<MemoryCardEntity>

    @Query("SELECT COUNT(*) FROM memory_cards WHERE is_archived = 0")
    fun observeActiveMemoryCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM memory_cards WHERE is_archived = 0 AND domain_id = :domainId")
    fun observeActiveMemoryCountForDomain(domainId: String): Flow<Int>

    @Query("SELECT * FROM memory_cards WHERE id = :id")
    suspend fun getById(id: String): MemoryCardEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(card: MemoryCardEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFts(fts: MemoryCardFtsEntity)

    @Transaction
    suspend fun upsertWithFts(card: MemoryCardEntity, fts: MemoryCardFtsEntity) {
        upsert(card)
        upsertFts(fts)
    }

    @Query("DELETE FROM memory_card_fts WHERE memory_id = :id")
    suspend fun deleteFtsByMemoryId(id: String)

    @Query("DELETE FROM memory_cards WHERE id = :id")
    suspend fun deleteMemoryCard(id: String)

    @Transaction
    suspend fun deleteWithFts(id: String) {
        deleteFtsByMemoryId(id)
        deleteMemoryCard(id)
    }

    @Query("DELETE FROM memory_card_fts")
    suspend fun deleteAllFts()

    @Query("DELETE FROM memory_cards")
    suspend fun deleteAllMemoryCards()

    @Transaction
    suspend fun deleteAllWithFts() {
        deleteAllFts()
        deleteAllMemoryCards()
    }

    @Query("UPDATE memory_cards SET last_used_at = :usedAt WHERE id IN (:ids)")
    suspend fun markUsed(ids: List<String>, usedAt: Long)

    @Query(
        """
        SELECT m.* FROM memory_cards m
        JOIN memory_card_fts f ON m.id = f.memory_id
        WHERE memory_card_fts MATCH :query
          AND m.is_archived = 0
        ORDER BY m.user_pinned DESC, m.updated_at DESC
        LIMIT :limit
        """
    )
    suspend fun searchActiveMemoryCards(query: String, limit: Int): List<MemoryCardEntity>

    @Query(
        """
        SELECT m.* FROM memory_cards m
        JOIN memory_card_fts f ON m.id = f.memory_id
        WHERE memory_card_fts MATCH :query
          AND m.is_archived = 0
          AND m.domain_id = :domainId
        ORDER BY m.user_pinned DESC, m.updated_at DESC
        LIMIT :limit
        """
    )
    suspend fun searchActiveMemoryCardsForDomain(query: String, domainId: String, limit: Int): List<MemoryCardEntity>
}

@Dao
interface DomainDao {
    @Query("SELECT * FROM domains ORDER BY last_active_at DESC, updated_at DESC")
    fun observeDomains(): Flow<List<DomainEntity>>

    @Query("SELECT * FROM domains ORDER BY last_active_at DESC, updated_at DESC")
    suspend fun listDomains(): List<DomainEntity>

    @Query("SELECT * FROM domains WHERE id = :id")
    suspend fun getById(id: String): DomainEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(domain: DomainEntity)

    @Query("UPDATE domains SET last_active_at = :lastActiveAt, updated_at = :lastActiveAt WHERE id = :id")
    suspend fun markActive(id: String, lastActiveAt: Long)
}

@Dao
interface SessionSummaryDao {
    @Query("SELECT * FROM session_summaries ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<SessionSummaryEntity>>

    @Query("SELECT * FROM session_summaries ORDER BY updated_at DESC")
    suspend fun listAll(): List<SessionSummaryEntity>

    @Query("SELECT * FROM session_summaries WHERE domain_id = :domainId ORDER BY updated_at DESC")
    fun observeForDomain(domainId: String): Flow<List<SessionSummaryEntity>>

    @Query("SELECT * FROM session_summaries WHERE domain_id = :domainId ORDER BY updated_at DESC LIMIT 1")
    suspend fun latestForDomain(domainId: String): SessionSummaryEntity?

    @Query("SELECT * FROM session_summaries WHERE session_id = :sessionId LIMIT 1")
    suspend fun getForSession(sessionId: String): SessionSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(summary: SessionSummaryEntity)
}

@Dao
interface OpenQuestionDao {
    @Query("SELECT * FROM open_questions WHERE status != 'archived' ORDER BY updated_at DESC")
    fun observeActive(): Flow<List<OpenQuestionEntity>>

    @Query("SELECT * FROM open_questions ORDER BY updated_at DESC")
    suspend fun listAll(): List<OpenQuestionEntity>

    @Query("SELECT * FROM open_questions WHERE domain_id = :domainId AND status != 'archived' ORDER BY updated_at DESC")
    fun observeActiveForDomain(domainId: String): Flow<List<OpenQuestionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(question: OpenQuestionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(questions: List<OpenQuestionEntity>)

    @Query("UPDATE open_questions SET status = :status, updated_at = :updatedAt WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, updatedAt: Long)
}

@Dao
interface OutputArtifactDao {
    @Query("SELECT * FROM output_artifacts ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<OutputArtifactEntity>>

    @Query("SELECT * FROM output_artifacts ORDER BY updated_at DESC")
    suspend fun listAll(): List<OutputArtifactEntity>

    @Query("SELECT * FROM output_artifacts WHERE domain_id = :domainId ORDER BY updated_at DESC")
    fun observeForDomain(domainId: String): Flow<List<OutputArtifactEntity>>

    @Query("SELECT * FROM output_artifacts ORDER BY updated_at DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<OutputArtifactEntity>>

    @Query("SELECT * FROM output_artifacts WHERE id = :id")
    suspend fun getById(id: String): OutputArtifactEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(artifact: OutputArtifactEntity)

    @Query("DELETE FROM output_artifacts WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface EmbeddingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(embedding: EmbeddingEntity)

    @Query("SELECT * FROM embeddings WHERE owner_type = :ownerType AND owner_id = :ownerId LIMIT 1")
    suspend fun getByOwner(ownerType: String, ownerId: String): EmbeddingEntity?

    @Query("SELECT * FROM embeddings WHERE owner_type = :ownerType")
    suspend fun listByOwnerType(ownerType: String): List<EmbeddingEntity>

    @Query("DELETE FROM embeddings WHERE owner_type = :ownerType AND owner_id = :ownerId")
    suspend fun deleteByOwner(ownerType: String, ownerId: String)

    @Query("DELETE FROM embeddings")
    suspend fun deleteAll()
}

@Dao
interface RagEventDao {
    @Query("SELECT * FROM rag_events ORDER BY created_at DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<RagEventEntity>>

    @Query("SELECT * FROM rag_events ORDER BY created_at DESC")
    suspend fun listAll(): List<RagEventEntity>

    @Query("SELECT * FROM rag_events WHERE session_id = :sessionId ORDER BY created_at DESC LIMIT :limit")
    suspend fun recentForSession(sessionId: String, limit: Int): List<RagEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(event: RagEventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: RagEventEntity)
}

@Dao
interface BetaEventDao {
    @Query("SELECT * FROM beta_events ORDER BY created_at DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<BetaEventEntity>>

    @Query("SELECT * FROM beta_events ORDER BY created_at DESC")
    suspend fun listAll(): List<BetaEventEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(event: BetaEventEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: BetaEventEntity)

    @Query("DELETE FROM beta_events")
    suspend fun deleteAll()
}

