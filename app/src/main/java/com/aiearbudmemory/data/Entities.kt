package com.aiearbudmemory.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.PrimaryKey

object BuiltInDomains {
    const val DEFAULT_DOMAIN_ID = "default-domain"
    const val DEFAULT_DOMAIN_NAME = "未归档"
}

@Entity(tableName = "provider_configs")
data class ProviderConfigEntity(
    @PrimaryKey val id: String,
    val kind: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "base_url") val baseUrl: String,
    val model: String,
    @ColumnInfo(name = "api_key_alias") val apiKeyAlias: String?,
    @ColumnInfo(name = "is_enabled") val isEnabled: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "domain_id") val domainId: String = BuiltInDomains.DEFAULT_DOMAIN_ID,
    val title: String?,
    val source: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "ended_at") val endedAt: Long?,
    val summary: String?,
    @ColumnInfo(name = "created_memory_count") val createdMemoryCount: Int
)

@Entity(tableName = "turns")
data class TurnEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    val role: String,
    val content: String,
    @ColumnInfo(name = "audio_uri") val audioUri: String?,
    @ColumnInfo(name = "provider_kind") val providerKind: String?,
    @ColumnInfo(name = "provider_model") val providerModel: String?,
    @ColumnInfo(name = "latency_ms") val latencyMs: Long?,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

@Entity(tableName = "memory_cards")
data class MemoryCardEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "domain_id") val domainId: String = BuiltInDomains.DEFAULT_DOMAIN_ID,
    val type: String,
    val title: String,
    val summary: String,
    val content: String,
    val keywords: String,
    val topics: String,
    val entities: String,
    @ColumnInfo(name = "project_tag") val projectTag: String?,
    @ColumnInfo(name = "embedding_status") val embeddingStatus: String,
    @ColumnInfo(name = "source_session_id") val sourceSessionId: String?,
    @ColumnInfo(name = "source_turn_id") val sourceTurnId: String?,
    @ColumnInfo(name = "source_turn_ids") val sourceTurnIds: String,
    val confidence: Float,
    @ColumnInfo(name = "user_pinned") val userPinned: Boolean,
    @ColumnInfo(name = "is_archived") val isArchived: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "last_used_at") val lastUsedAt: Long?
)

@Fts4(tokenizer = "unicode61")
@Entity(tableName = "memory_card_fts")
data class MemoryCardFtsEntity(
    @PrimaryKey
    @ColumnInfo(name = "rowid")
    val rowId: Int,
    @ColumnInfo(name = "memory_id")
    val memoryId: String,
    val title: String,
    val content: String,
    val type: String,
    val keywords: String,
    val topics: String,
    @ColumnInfo(name = "project_tag") val projectTag: String
)

@Fts4(tokenizer = "unicode61")
@Entity(tableName = "turn_fts")
data class TurnFtsEntity(
    @PrimaryKey
    @ColumnInfo(name = "rowid")
    val rowId: Int,
    @ColumnInfo(name = "turn_id")
    val turnId: String,
    val content: String,
    val role: String
)

@Entity(tableName = "embeddings")
data class EmbeddingEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "owner_type") val ownerType: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "provider_config_id") val providerConfigId: String,
    val model: String,
    val vector: ByteArray,
    val dimensions: Int,
    @ColumnInfo(name = "created_at") val createdAt: Long
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EmbeddingEntity) return false
        return id == other.id &&
            ownerType == other.ownerType &&
            ownerId == other.ownerId &&
            providerConfigId == other.providerConfigId &&
            model == other.model &&
            vector.contentEquals(other.vector) &&
            dimensions == other.dimensions &&
            createdAt == other.createdAt
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + ownerType.hashCode()
        result = 31 * result + ownerId.hashCode()
        result = 31 * result + providerConfigId.hashCode()
        result = 31 * result + model.hashCode()
        result = 31 * result + vector.contentHashCode()
        result = 31 * result + dimensions
        result = 31 * result + createdAt.hashCode()
        return result
    }
}

@Entity(tableName = "rag_events")
data class RagEventEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "turn_id") val turnId: String,
    val query: String,
    @ColumnInfo(name = "selected_memory_ids") val selectedMemoryIds: String,
    val strategy: String,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

@Entity(tableName = "domains")
data class DomainEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    @ColumnInfo(name = "learning_goal") val learningGoal: String,
    @ColumnInfo(name = "current_question") val currentQuestion: String,
    val keywords: String,
    val status: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "last_active_at") val lastActiveAt: Long
)

@Entity(tableName = "session_summaries")
data class SessionSummaryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "domain_id") val domainId: String,
    val title: String,
    val summary: String,
    @ColumnInfo(name = "key_takeaways") val keyTakeaways: String,
    @ColumnInfo(name = "open_questions") val openQuestions: String,
    @ColumnInfo(name = "next_questions") val nextQuestions: String,
    @ColumnInfo(name = "next_actions") val nextActions: String,
    @ColumnInfo(name = "source_turn_ids") val sourceTurnIds: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(tableName = "open_questions")
data class OpenQuestionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "domain_id") val domainId: String,
    @ColumnInfo(name = "session_id") val sessionId: String?,
    @ColumnInfo(name = "summary_id") val summaryId: String?,
    val question: String,
    val status: String,
    @ColumnInfo(name = "source_turn_ids") val sourceTurnIds: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(tableName = "output_artifacts")
data class OutputArtifactEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "domain_id") val domainId: String,
    val type: String,
    val title: String,
    val content: String,
    @ColumnInfo(name = "source_session_ids") val sourceSessionIds: String,
    @ColumnInfo(name = "source_memory_ids") val sourceMemoryIds: String,
    val status: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(tableName = "beta_events")
data class BetaEventEntity(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "domain_id") val domainId: String?,
    @ColumnInfo(name = "session_id") val sessionId: String?,
    val metadata: String,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

