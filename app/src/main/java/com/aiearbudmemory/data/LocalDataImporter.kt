package com.aiearbudmemory.data

import androidx.room.withTransaction
import com.aiearbudmemory.conversation.toFts
import com.aiearbudmemory.memory.toFts
import org.json.JSONArray
import org.json.JSONObject

class LocalDataImporter(
    private val database: AiEarbudMemoryDatabase
) {
    suspend fun importJson(json: String): LocalDataImportResult {
        val root = JSONObject(json)
        val domains = root.array("domains").mapObjects { it.toDomainEntity() }
        val sessions = root.array("sessions").mapObjects { it.toSessionEntity() }
        val summaries = root.array("session_summaries").mapObjects { it.toSessionSummaryEntity() }
        val questions = root.array("open_questions").mapObjects { it.toOpenQuestionEntity() }
        val artifacts = root.array("output_artifacts").mapObjects { it.toOutputArtifactEntity() }
        val turns = root.array("turns").mapObjects { it.toTurnEntity() }
        val memories = root.array("memory_cards").mapObjects { it.toMemoryCardEntity() }
        val ragEvents = root.array("rag_events").mapObjects { it.toRagEventEntity() }
        val betaEvents = root.array("beta_events").mapObjects { it.toBetaEventEntity() }

        database.withTransaction {
            domains.forEach { database.domainDao().upsert(it) }
            sessions.forEach { database.sessionDao().upsert(it) }
            summaries.forEach { database.sessionSummaryDao().upsert(it) }
            questions.forEach { database.openQuestionDao().upsert(it) }
            artifacts.forEach { database.outputArtifactDao().upsert(it) }
            turns.forEach { database.turnDao().insertWithFts(it, it.toFts()) }
            memories.forEach { database.memoryDao().upsertWithFts(it, it.toFts()) }
            ragEvents.forEach { database.ragEventDao().upsert(it) }
            betaEvents.forEach { database.betaEventDao().upsert(it) }
        }

        return LocalDataImportResult(
            domains = domains.size,
            sessions = sessions.size,
            sessionSummaries = summaries.size,
            openQuestions = questions.size,
            outputArtifacts = artifacts.size,
            turns = turns.size,
            memoryCards = memories.size,
            ragEvents = ragEvents.size,
            betaEvents = betaEvents.size
        )
    }
}

class LocalDataImportException(message: String) : IllegalArgumentException(message)

data class LocalDataImportResult(
    val domains: Int,
    val sessions: Int,
    val sessionSummaries: Int,
    val openQuestions: Int,
    val outputArtifacts: Int,
    val turns: Int,
    val memoryCards: Int,
    val ragEvents: Int,
    val betaEvents: Int
) {
    val total: Int =
        domains +
            sessions +
            sessionSummaries +
            openQuestions +
            outputArtifacts +
            turns +
            memoryCards +
            ragEvents +
            betaEvents

    fun summaryText(): String =
        "domains=$domains sessions=$sessions summaries=$sessionSummaries questions=$openQuestions artifacts=$outputArtifacts turns=$turns memories=$memoryCards rag=$ragEvents beta=$betaEvents"
}

private fun JSONObject.array(name: String): JSONArray =
    optJSONArray(name) ?: JSONArray()

private fun <T> JSONArray.mapObjects(transform: (JSONObject) -> T): List<T> =
    List(length()) { index -> transform(getJSONObject(index)) }

private fun JSONObject.string(name: String, default: String = ""): String =
    optString(name, default)

private fun JSONObject.requiredString(table: String, name: String): String {
    val value = optString(name).trim()
    if (value.isBlank()) {
        throw LocalDataImportException("Invalid JSON backup: $table.$name is required.")
    }
    return value
}

private fun JSONObject.nullableString(name: String): String? =
    if (!has(name) || isNull(name)) {
        null
    } else {
        optString(name).ifBlank { null }
    }

private fun JSONObject.long(name: String, default: Long = 0L): Long =
    if (!has(name) || isNull(name)) default else optLong(name, default)

private fun JSONObject.nullableLong(name: String): Long? =
    if (!has(name) || isNull(name)) null else optLong(name)

private fun JSONObject.float(name: String, default: Float = 0f): Float =
    if (!has(name) || isNull(name)) default else optDouble(name, default.toDouble()).toFloat()

private fun JSONObject.bool(name: String, default: Boolean = false): Boolean =
    if (!has(name) || isNull(name)) default else optBoolean(name, default)

private fun JSONObject.int(name: String, default: Int = 0): Int =
    if (!has(name) || isNull(name)) default else optInt(name, default)

private fun JSONObject.toDomainEntity(): DomainEntity =
    DomainEntity(
        id = requiredString("domains", "id"),
        name = string("name", BuiltInDomains.DEFAULT_DOMAIN_NAME),
        description = string("description"),
        learningGoal = string("learning_goal"),
        currentQuestion = string("current_question"),
        keywords = string("keywords"),
        status = string("status", "active"),
        createdAt = long("created_at"),
        updatedAt = long("updated_at"),
        lastActiveAt = long("last_active_at")
    )

private fun JSONObject.toSessionEntity(): SessionEntity =
    SessionEntity(
        id = requiredString("sessions", "id"),
        domainId = string("domain_id", BuiltInDomains.DEFAULT_DOMAIN_ID),
        title = nullableString("title"),
        source = string("source"),
        startedAt = long("started_at"),
        endedAt = nullableLong("ended_at"),
        summary = nullableString("summary"),
        createdMemoryCount = int("created_memory_count")
    )

private fun JSONObject.toSessionSummaryEntity(): SessionSummaryEntity =
    SessionSummaryEntity(
        id = requiredString("session_summaries", "id"),
        sessionId = requiredString("session_summaries", "session_id"),
        domainId = string("domain_id", BuiltInDomains.DEFAULT_DOMAIN_ID),
        title = string("title"),
        summary = string("summary"),
        keyTakeaways = string("key_takeaways"),
        openQuestions = string("open_questions"),
        nextQuestions = string("next_questions"),
        nextActions = string("next_actions"),
        sourceTurnIds = string("source_turn_ids"),
        createdAt = long("created_at"),
        updatedAt = long("updated_at")
    )

private fun JSONObject.toOpenQuestionEntity(): OpenQuestionEntity =
    OpenQuestionEntity(
        id = requiredString("open_questions", "id"),
        domainId = string("domain_id", BuiltInDomains.DEFAULT_DOMAIN_ID),
        sessionId = nullableString("session_id"),
        summaryId = nullableString("summary_id"),
        question = string("question"),
        status = string("status", "open"),
        sourceTurnIds = string("source_turn_ids"),
        createdAt = long("created_at"),
        updatedAt = long("updated_at")
    )

private fun JSONObject.toOutputArtifactEntity(): OutputArtifactEntity =
    OutputArtifactEntity(
        id = requiredString("output_artifacts", "id"),
        domainId = string("domain_id", BuiltInDomains.DEFAULT_DOMAIN_ID),
        type = string("type"),
        title = string("title"),
        content = string("content"),
        sourceSessionIds = string("source_session_ids"),
        sourceMemoryIds = string("source_memory_ids"),
        status = string("status", "draft"),
        createdAt = long("created_at"),
        updatedAt = long("updated_at")
    )

private fun JSONObject.toTurnEntity(): TurnEntity =
    TurnEntity(
        id = requiredString("turns", "id"),
        sessionId = requiredString("turns", "session_id"),
        role = requiredString("turns", "role"),
        content = string("content"),
        audioUri = nullableString("audio_uri"),
        providerKind = nullableString("provider_kind"),
        providerModel = nullableString("provider_model"),
        latencyMs = nullableLong("latency_ms"),
        createdAt = long("created_at")
    )

private fun JSONObject.toMemoryCardEntity(): MemoryCardEntity =
    MemoryCardEntity(
        id = requiredString("memory_cards", "id"),
        domainId = string("domain_id", BuiltInDomains.DEFAULT_DOMAIN_ID),
        type = string("type", "note"),
        title = string("title"),
        summary = string("summary"),
        content = string("content"),
        keywords = string("keywords"),
        topics = string("topics"),
        entities = string("entities"),
        projectTag = nullableString("project_tag"),
        embeddingStatus = string("embedding_status", "missing"),
        sourceSessionId = nullableString("source_session_id"),
        sourceTurnId = nullableString("source_turn_id"),
        sourceTurnIds = string("source_turn_ids"),
        confidence = float("confidence", 0f),
        userPinned = bool("user_pinned"),
        isArchived = bool("is_archived"),
        createdAt = long("created_at"),
        updatedAt = long("updated_at"),
        lastUsedAt = nullableLong("last_used_at")
    )

private fun JSONObject.toRagEventEntity(): RagEventEntity =
    RagEventEntity(
        id = requiredString("rag_events", "id"),
        sessionId = requiredString("rag_events", "session_id"),
        turnId = requiredString("rag_events", "turn_id"),
        query = string("query"),
        selectedMemoryIds = string("selected_memory_ids"),
        strategy = string("strategy"),
        createdAt = long("created_at")
    )

private fun JSONObject.toBetaEventEntity(): BetaEventEntity =
    BetaEventEntity(
        id = requiredString("beta_events", "id"),
        name = requiredString("beta_events", "name"),
        domainId = nullableString("domain_id"),
        sessionId = nullableString("session_id"),
        metadata = string("metadata"),
        createdAt = long("created_at")
    )
