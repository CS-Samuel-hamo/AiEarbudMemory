package com.aiearbudmemory.memory

import android.util.Log
import com.aiearbudmemory.data.BuiltInDomains
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.MemoryCardFtsEntity
import com.aiearbudmemory.data.EmbeddingDao
import com.aiearbudmemory.data.EmbeddingEntity
import com.aiearbudmemory.data.MemoryDao
import com.aiearbudmemory.diagnostics.AiEarbudLog
import com.aiearbudmemory.providers.EmbeddingProvider
import com.aiearbudmemory.providers.EmbeddingRequest
import com.aiearbudmemory.rag.FtsQueryBuilder
import com.aiearbudmemory.rag.SearchText
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.flow.Flow

class MemoryRepository(
    private val memoryDao: MemoryDao,
    private val embeddingDao: EmbeddingDao? = null,
    private val embeddingProvider: EmbeddingProvider? = null,
    private val embeddingModelProvider: suspend () -> String = { "memory-local-embedding" },
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    fun observeActiveMemoryCards(): Flow<List<MemoryCardEntity>> =
        memoryDao.observeActiveMemoryCards()

    fun observeActiveMemoryCards(domainId: String): Flow<List<MemoryCardEntity>> =
        memoryDao.observeActiveMemoryCardsForDomain(domainId)

    fun observeActiveMemoryCount(): Flow<Int> =
        memoryDao.observeActiveMemoryCount()

    fun observeActiveMemoryCount(domainId: String): Flow<Int> =
        memoryDao.observeActiveMemoryCountForDomain(domainId)

    suspend fun getMemory(memoryId: String): MemoryCardEntity? =
        memoryDao.getById(memoryId)

    suspend fun createMemory(
        title: String,
        content: String,
        type: String = "note",
        summary: String = "",
        keywords: String = "",
        topics: String = "",
        entities: String = "",
        domainId: String = BuiltInDomains.DEFAULT_DOMAIN_ID,
        projectTag: String? = null,
        sourceSessionId: String? = null,
        sourceTurnId: String? = null,
        sourceTurnIds: List<String> = emptyList(),
        confidence: Float = 1.0f,
        userPinned: Boolean = false
    ): MemoryCardEntity {
        val now = clock()
        val cleanTitle = title.trim().ifBlank { "未命名记忆" }
        val cleanType = type.ifBlank { "note" }
        val cleanContent = content.trim()
        val cleanSummary = summary.trim().ifBlank { cleanContent.compactSummary() }
        val cleanProjectTag = projectTag.cleanProjectTag()
        val index = MemoryIndexBuilder.build(
            title = cleanTitle,
            content = "$cleanSummary\n$cleanContent\n$entities",
            type = cleanType,
            projectTag = cleanProjectTag
        )
        val card = MemoryCardEntity(
            id = UUID.randomUUID().toString(),
            domainId = domainId.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID },
            type = cleanType,
            title = cleanTitle,
            summary = cleanSummary,
            content = cleanContent,
            keywords = mergeListText(keywords, index.keywords),
            topics = mergeListText(topics, index.topics),
            entities = entities.cleanListText(),
            projectTag = cleanProjectTag,
            embeddingStatus = MemoryEmbeddingStatus.MISSING,
            sourceSessionId = sourceSessionId,
            sourceTurnId = sourceTurnId,
            sourceTurnIds = mergeIdText(sourceTurnId, sourceTurnIds.joinToString(",")),
            confidence = confidence,
            userPinned = userPinned,
            isArchived = false,
            createdAt = now,
            updatedAt = now,
            lastUsedAt = null
        )
        Log.i(
            AiEarbudLog.MEMORY,
            "create_memory id=${card.id.take(8)} domain=${card.domainId} type=${card.type} titleChars=${card.title.length} contentChars=${card.content.length} project=${card.projectTag ?: "none"}"
        )
        return persistMemoryWithIndexes(card)
    }

    suspend fun appendToMemory(
        memoryId: String,
        content: String,
        projectTag: String? = null,
        sourceTurnId: String? = null,
        confidence: Float = 1.0f
    ): MemoryCardEntity? =
        mergeMemory(
            memoryId = memoryId,
            content = content,
            projectTag = projectTag,
            sourceTurnId = sourceTurnId,
            confidence = confidence
        )

    suspend fun mergeMemory(
        memoryId: String,
        title: String? = null,
        summary: String = "",
        content: String,
        type: String? = null,
        keywords: String = "",
        topics: String = "",
        entities: String = "",
        domainId: String? = null,
        projectTag: String? = null,
        sourceTurnId: String? = null,
        sourceTurnIds: List<String> = emptyList(),
        confidence: Float = 1.0f
    ): MemoryCardEntity? {
        val existing = memoryDao.getById(memoryId) ?: return null
        val addition = content.trim()
        if (addition.isBlank()) return existing
        val mergedContent = if (existing.content.contains(addition)) {
            existing.content
        } else {
            "${existing.content.trimEnd()}\n\n补充：\n$addition"
        }
        val now = clock()
        val cleanTitle = title?.trim()?.takeIf { it.isNotBlank() && existing.title.isGenericMemoryTitle() }
            ?: existing.title
        val cleanType = type?.trim()?.takeIf { it.isNotBlank() && existing.type == "note" }
            ?: existing.type
        val cleanSummary = mergeSummary(existing.summary, summary.ifBlank { addition.compactSummary() })
        val cleanProjectTag = projectTag.cleanProjectTag() ?: existing.projectTag
        val index = MemoryIndexBuilder.build(
            title = cleanTitle,
            content = "$addition\n$cleanSummary\n$mergedContent\n${existing.entities}\n$entities",
            type = cleanType,
            projectTag = cleanProjectTag
        )
        val updated = existing.copy(
            title = cleanTitle,
            summary = cleanSummary,
            content = mergedContent,
            type = cleanType,
            keywords = mergeListText(keywords, index.keywords, existing.keywords),
            topics = mergeListText(topics, index.topics, existing.topics),
            entities = mergeListText(entities, existing.entities),
            domainId = domainId?.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID } ?: existing.domainId,
            projectTag = cleanProjectTag,
            embeddingStatus = MemoryEmbeddingStatus.MISSING,
            sourceTurnId = sourceTurnId ?: existing.sourceTurnId,
            sourceTurnIds = mergeIdText(existing.sourceTurnIds, existing.sourceTurnId, sourceTurnId, sourceTurnIds.joinToString(",")),
            confidence = maxOf(existing.confidence, confidence),
            updatedAt = now,
            lastUsedAt = now
        )
        Log.i(
            AiEarbudLog.MEMORY,
            "append_memory id=${updated.id.take(8)} domain=${updated.domainId} addedChars=${addition.length} totalChars=${updated.content.length} project=${updated.projectTag ?: "none"}"
        )
        return persistMemoryWithIndexes(updated)
    }

    suspend fun findMergeCandidate(
        query: String,
        keywords: String = "",
        topics: String = "",
        entities: String = "",
        domainId: String? = null,
        projectTag: String? = null,
        limit: Int = 6
    ): MemoryCardEntity? {
        val searchText = listOf(query, keywords, topics, entities, projectTag.orEmpty())
            .joinToString(separator = "\n")
            .trim()
        if (searchText.isBlank()) return null
        val querySignals = signalSet(searchText)
        if (querySignals.isEmpty()) return null
        val candidates = hybridSearch(searchText, limit = limit, domainId = domainId)
        val scored = candidates
            .map { it to it.mergeScore(querySignals, projectTag.cleanProjectTag()) }
            .filter { (_, score) -> score >= MERGE_CROSS_CHECK_THRESHOLD }
            .maxByOrNull { (_, score) -> score }
        Log.i(
            AiEarbudLog.MEMORY,
            "merge_candidate queryChars=${searchText.length} candidates=${candidates.size} selected=${scored?.first?.id?.take(8) ?: "none"} score=${scored?.second ?: 0}"
        )
        return scored?.first
    }

    suspend fun search(
        query: String,
        limit: Int = 20,
        domainId: String? = null
    ): List<MemoryCardEntity> {
        val ftsQuery = FtsQueryBuilder.build(query)
        if (ftsQuery.isBlank()) return emptyList()
        val results = if (domainId.isNullOrBlank()) {
            memoryDao.searchActiveMemoryCards(ftsQuery, limit)
        } else {
            memoryDao.searchActiveMemoryCardsForDomain(ftsQuery, domainId, limit)
        }
        Log.d(AiEarbudLog.MEMORY, "fts_search queryChars=${query.length} domain=${domainId ?: "all"} hits=${results.size} limit=$limit")
        return results
    }

    suspend fun hybridSearch(
        query: String,
        limit: Int = 20,
        domainId: String? = null
    ): List<MemoryCardEntity> {
        val ftsMatches = search(query, limit = limit * 3, domainId = domainId)
        val vectorMatches = embeddingSearch(query, domainId)
        if (vectorMatches.isEmpty()) {
            Log.i(AiEarbudLog.RAG, "hybrid_search queryChars=${query.length} fts=${ftsMatches.size} vector=0 fallback=fts")
            return ftsMatches.take(limit)
        }

        val scores = linkedMapOf<String, ScoredMemory>()
        ftsMatches.forEachIndexed { index, card ->
            val ftsScore = 1.0 / (index + 1)
            scores[card.id] = scores[card.id]
                ?.copy(ftsScore = ftsScore, card = card)
                ?: ScoredMemory(card = card, ftsScore = ftsScore)
        }
        vectorMatches.forEach { match ->
            scores[match.card.id] = scores[match.card.id]
                ?.copy(vectorScore = match.vectorScore, card = match.card)
                ?: match
        }

        val results = scores.values
            .sortedWith(
                compareByDescending<ScoredMemory> { it.totalScore }
                    .thenByDescending { it.card.userPinned }
                    .thenByDescending { it.card.updatedAt }
            )
            .take(limit)
            .map { it.card }
        Log.i(
            AiEarbudLog.RAG,
            "hybrid_search queryChars=${query.length} fts=${ftsMatches.size} vector=${vectorMatches.size} hits=${results.size}"
        )
        return results
    }

    suspend fun updateMemory(
        memoryId: String,
        title: String,
        content: String,
        type: String,
        projectTag: String?,
        domainId: String? = null
    ): MemoryCardEntity? {
        val existing = memoryDao.getById(memoryId) ?: return null
        val cleanTitle = title.trim().ifBlank { existing.title }
        val cleanType = type.trim().ifBlank { existing.type }
        val cleanContent = content.trim().ifBlank { existing.content }
        val cleanProjectTag = projectTag.cleanProjectTag()
        val cleanSummary = existing.summary.ifBlank { cleanContent.compactSummary() }
        val index = MemoryIndexBuilder.build(cleanTitle, "$cleanSummary\n$cleanContent\n${existing.entities}", cleanType, cleanProjectTag)
        val updated = existing.copy(
            title = cleanTitle,
            summary = cleanSummary,
            content = cleanContent,
            type = cleanType,
            domainId = domainId?.ifBlank { BuiltInDomains.DEFAULT_DOMAIN_ID } ?: existing.domainId,
            projectTag = cleanProjectTag,
            keywords = index.keywords,
            topics = index.topics,
            embeddingStatus = MemoryEmbeddingStatus.MISSING,
            updatedAt = clock()
        )
        Log.i(AiEarbudLog.MEMORY, "update_memory id=${updated.id.take(8)} contentChars=${updated.content.length} project=${updated.projectTag ?: "none"}")
        return persistMemoryWithIndexes(updated)
    }

    suspend fun setPinned(memoryId: String, pinned: Boolean): MemoryCardEntity? {
        val existing = memoryDao.getById(memoryId) ?: return null
        val updated = existing.copy(userPinned = pinned, updatedAt = clock())
        memoryDao.upsertWithFts(updated, updated.toFts())
        Log.i(AiEarbudLog.MEMORY, "pin_memory id=${updated.id.take(8)} pinned=$pinned")
        return updated
    }

    suspend fun deleteMemory(memoryId: String) {
        embeddingDao?.deleteByOwner(OWNER_MEMORY_CARD, memoryId)
        memoryDao.deleteWithFts(memoryId)
        Log.i(AiEarbudLog.MEMORY, "delete_memory id=${memoryId.take(8)}")
    }

    suspend fun clearAllMemories() {
        embeddingDao?.deleteAll()
        memoryDao.deleteAllWithFts()
        Log.w(AiEarbudLog.MEMORY, "clear_all_memories")
    }

    suspend fun exportMemoriesJson(): String {
        val cards = memoryDao.listMemoryCards()
        return cards.joinToString(
            separator = ",\n",
            prefix = "{\n  \"memory_cards\": [\n",
            postfix = "\n  ]\n}"
        ) { card ->
            """
                {
                  "id": ${card.id.json()},
                  "domain_id": ${card.domainId.json()},
                  "type": ${card.type.json()},
                  "title": ${card.title.json()},
                  "project_tag": ${card.projectTag.orEmpty().json()},
                  "summary": ${card.summary.json()},
                  "topics": ${card.topics.json()},
                  "keywords": ${card.keywords.json()},
                  "entities": ${card.entities.json()},
                  "content": ${card.content.json()},
                  "embedding_status": ${card.embeddingStatus.json()},
                  "source_turn_ids": ${card.sourceTurnIds.json()},
                  "user_pinned": ${card.userPinned},
                  "is_archived": ${card.isArchived},
                  "updated_at": ${card.updatedAt}
                }
            """.trimIndent().prependIndent("    ")
        }
    }

    suspend fun markUsed(ids: List<String>) {
        if (ids.isNotEmpty()) memoryDao.markUsed(ids, clock())
        if (ids.isNotEmpty()) Log.d(AiEarbudLog.MEMORY, "mark_used count=${ids.size} ids=${ids.joinToString { it.take(8) }}")
    }

    private suspend fun persistMemoryWithIndexes(card: MemoryCardEntity): MemoryCardEntity {
        memoryDao.upsertWithFts(card, card.toFts())
        return refreshEmbedding(card)
    }

    private suspend fun refreshEmbedding(card: MemoryCardEntity): MemoryCardEntity {
        val dao = embeddingDao ?: return card
        val provider = embeddingProvider ?: return card
        val model = runCatching { embeddingModelProvider() }.getOrElse { "memory-local-embedding" }
        val result = runCatching {
            provider.embed(
                EmbeddingRequest(
                    model = model,
                    input = listOf(card.toEmbeddingText())
                )
            )
        }
        val updated = result.fold(
            onSuccess = { embedding ->
                val vector = embedding.vectors.firstOrNull()
                if (vector == null || vector.isEmpty()) {
                    dao.deleteByOwner(OWNER_MEMORY_CARD, card.id)
                    Log.w(AiEarbudLog.MEMORY, "embedding_failed id=${card.id.take(8)} reason=empty_vector")
                    card.copy(embeddingStatus = MemoryEmbeddingStatus.FAILED)
                } else {
                    dao.upsert(
                        EmbeddingEntity(
                            id = "$OWNER_MEMORY_CARD:${card.id}",
                            ownerType = OWNER_MEMORY_CARD,
                            ownerId = card.id,
                            providerConfigId = "configured",
                            model = model,
                            vector = EmbeddingVectorCodec.encode(vector),
                            dimensions = vector.size,
                            createdAt = clock()
                        )
                    )
                    Log.i(AiEarbudLog.MEMORY, "embedding_ready id=${card.id.take(8)} dimensions=${vector.size}")
                    card.copy(embeddingStatus = MemoryEmbeddingStatus.READY)
                }
            },
            onFailure = {
                dao.deleteByOwner(OWNER_MEMORY_CARD, card.id)
                Log.w(AiEarbudLog.MEMORY, "embedding_failed id=${card.id.take(8)} error=${it.safeMessage()}")
                card.copy(embeddingStatus = MemoryEmbeddingStatus.FAILED)
            }
        )
        memoryDao.upsertWithFts(updated, updated.toFts())
        return updated
    }

    private suspend fun embeddingSearch(query: String, domainId: String?): List<ScoredMemory> {
        val dao = embeddingDao ?: return emptyList()
        val provider = embeddingProvider ?: return emptyList()
        val queryVector = runCatching {
            val model = runCatching { embeddingModelProvider() }.getOrElse { "memory-local-embedding" }
            provider.embed(
                EmbeddingRequest(
                    model = model,
                    input = listOf("query: $query")
                )
            ).vectors.firstOrNull()
        }.getOrNull() ?: return emptyList()

        val activeById = if (domainId.isNullOrBlank()) {
            memoryDao.listActiveMemoryCards()
        } else {
            memoryDao.listActiveMemoryCardsForDomain(domainId)
        }.associateBy { it.id }
        return dao.listByOwnerType(OWNER_MEMORY_CARD)
            .mapNotNull { embedding ->
                val card = activeById[embedding.ownerId] ?: return@mapNotNull null
                val vector = EmbeddingVectorCodec.decode(embedding.vector, embedding.dimensions)
                if (vector.size != queryVector.size) return@mapNotNull null
                val score = ((cosine(queryVector, vector) + 1.0) / 2.0).coerceIn(0.0, 1.0)
                if (score < VECTOR_SCORE_THRESHOLD) return@mapNotNull null
                ScoredMemory(
                    card = card,
                    vectorScore = score
                )
            }
            .sortedByDescending { it.vectorScore }
            .take(50)
    }
}

private fun Throwable.safeMessage(): String =
    (message ?: this::class.java.simpleName).take(180)

fun MemoryCardEntity.toFts(): MemoryCardFtsEntity =
    MemoryCardFtsEntity(
        rowId = stableRowId(id),
        memoryId = id,
        title = SearchText.document(title, summary, topics, keywords, entities, projectTag.orEmpty(), domainId),
        content = SearchText.document(summary, content, topics, keywords, entities, projectTag.orEmpty(), domainId),
        type = SearchText.document(type),
        keywords = SearchText.document(keywords, entities),
        topics = SearchText.document(topics, entities),
        projectTag = SearchText.document(projectTag.orEmpty())
    )

data class MemoryIndex(
    val keywords: String,
    val topics: String
)

object MemoryEmbeddingStatus {
    const val MISSING = "missing"
    const val READY = "ready"
    const val FAILED = "failed"
}

object MemoryIndexBuilder {
    private val stopWords = setOf(
        "用户",
        "助手",
        "好的",
        "简短",
        "回应",
        "我们",
        "一个",
        "这个",
        "需要",
        "支持",
        "可以",
        "当前",
        "本轮",
        "对话",
        "记忆"
    )

    fun build(title: String, content: String, type: String, projectTag: String? = null): MemoryIndex {
        val candidates = phraseCandidates("$title\n${projectTag.orEmpty()}\n$content\n$type")
        val keywords = candidates
            .filterNot { it in stopWords }
            .distinct()
            .take(KEYWORD_LIMIT)
        val topics = candidates
            .filter { it.length >= 3 || it.any(Char::isLetter) }
            .filterNot { it in stopWords }
            .distinct()
            .take(TOPIC_LIMIT)
        return MemoryIndex(
            keywords = keywords.joinToString(separator = ", "),
            topics = topics.joinToString(separator = ", ")
        )
    }

    private fun phraseCandidates(raw: String): List<String> {
        val pieces = Regex("[\\u4e00-\\u9fff]+|[A-Za-z][A-Za-z0-9_+-]*|\\d+")
            .findAll(raw)
            .map { it.value.trim() }
            .filter { it.isNotBlank() }
            .toList()
        val result = linkedSetOf<String>()
        pieces.forEach { piece ->
            if (piece.first().isAsciiLetterOrDigit()) {
                if (piece.length >= 2) result += piece
            } else {
                result += cjkTerms(piece)
            }
        }
        return result.toList()
    }

    private fun cjkTerms(piece: String): List<String> {
        if (piece.length < 2) return emptyList()
        val result = linkedSetOf<String>()
        if (piece.length <= MAX_CJK_PHRASE_LENGTH) result += piece
        for (size in minOf(6, piece.length) downTo 2) {
            for (start in 0..piece.length - size) {
                result += piece.substring(start, start + size)
            }
        }
        return result.toList()
    }

    private fun Char.isAsciiLetterOrDigit(): Boolean =
        this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

    private const val KEYWORD_LIMIT = 128
    private const val TOPIC_LIMIT = 24
    private const val MAX_CJK_PHRASE_LENGTH = 12
}

fun stableRowId(id: String): Int {
    val hash = id.hashCode()
    return when (hash) {
        Int.MIN_VALUE -> 1
        0 -> 1
        else -> abs(hash)
    }
}

private data class ScoredMemory(
    val card: MemoryCardEntity,
    val ftsScore: Double = 0.0,
    val vectorScore: Double = 0.0
) {
    val totalScore: Double =
        (ftsScore * 0.45) + (vectorScore * 0.45) + if (card.userPinned) 0.1 else 0.0
}

private object EmbeddingVectorCodec {
    fun encode(vector: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(vector.size * Float.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        vector.forEach { buffer.putFloat(it) }
        return buffer.array()
    }

    fun decode(bytes: ByteArray, dimensions: Int): FloatArray {
        if (bytes.size < dimensions * Float.SIZE_BYTES) return FloatArray(0)
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        return FloatArray(dimensions) { buffer.getFloat() }
    }
}

private fun cosine(left: FloatArray, right: FloatArray): Double {
    var dot = 0.0
    var leftNorm = 0.0
    var rightNorm = 0.0
    for (index in left.indices) {
        dot += left[index] * right[index]
        leftNorm += left[index] * left[index]
        rightNorm += right[index] * right[index]
    }
    val denominator = sqrt(leftNorm) * sqrt(rightNorm)
    return if (denominator == 0.0) 0.0 else dot / denominator
}

private fun MemoryCardEntity.toEmbeddingText(): String =
    buildString {
        append("passage: ")
        append(title)
        append("\ndomain: $domainId")
        if (!projectTag.isNullOrBlank()) append("\nproject: $projectTag")
        if (summary.isNotBlank()) append("\nsummary: $summary")
        if (topics.isNotBlank()) append("\ntopics: $topics")
        if (keywords.isNotBlank()) append("\nkeywords: $keywords")
        if (entities.isNotBlank()) append("\nentities: $entities")
        append("\ncontent: ")
        append(content)
    }

private fun String?.cleanProjectTag(): String? =
    this?.trim()?.removePrefix("项目")?.trim()?.ifBlank { null }

private fun String.compactSummary(maxChars: Int = 180): String =
    lineSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .joinToString(separator = " ")
        .take(maxChars)

private fun String.cleanListText(): String =
    split(',', '，', ';', '；', '\n', '|')
        .map { it.trim() }
        .filter { it.length >= 2 }
        .distinct()
        .take(LIST_FIELD_LIMIT)
        .joinToString(separator = ", ")

private fun mergeListText(vararg values: String): String =
    values
        .flatMap { it.split(',', '，', ';', '；', '\n', '|') }
        .map { it.trim() }
        .filter { it.length >= 2 }
        .distinct()
        .take(LIST_FIELD_LIMIT)
        .joinToString(separator = ", ")

private fun mergeIdText(vararg values: String?): String =
    values
        .filterNotNull()
        .flatMap { it.split(',', '，', ';', '；', '\n', '|') }
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()
        .take(SOURCE_TURN_ID_LIMIT)
        .joinToString(separator = ",")

private fun mergeSummary(existing: String, addition: String): String {
    val cleanExisting = existing.trim()
    val cleanAddition = addition.trim()
    if (cleanAddition.isBlank()) return cleanExisting
    if (cleanExisting.isBlank()) return cleanAddition.take(MEMORY_SUMMARY_LIMIT)
    if (cleanExisting.contains(cleanAddition)) return cleanExisting
    return "$cleanExisting；$cleanAddition".take(MEMORY_SUMMARY_LIMIT)
}

private fun String.isGenericMemoryTitle(): Boolean =
    isBlank() ||
        equals("未命名记忆", ignoreCase = true) ||
        equals("手动记忆", ignoreCase = true) ||
        startsWith("对话记忆：")

private fun signalSet(raw: String): Set<String> {
    val direct = Regex("[\\u4e00-\\u9fff]+|[A-Za-z][A-Za-z0-9_+-]*|\\d+")
        .findAll(raw)
        .map { it.value.trim() }
        .filter { it.length >= 2 }
        .toList()
    val signals = linkedSetOf<String>()
    direct.forEach { token ->
        signals += token
        if (token.any { it in '\u4e00'..'\u9fff' }) {
            for (size in minOf(6, token.length) downTo 2) {
                for (start in 0..token.length - size) {
                    signals += token.substring(start, start + size)
                }
            }
        }
    }
    return signals
}

private fun MemoryCardEntity.mergeScore(querySignals: Set<String>, projectTag: String?): Int {
    val cardSignals = signalSet("$title\n$summary\n$content\n$keywords\n$topics\n$entities\n${this.projectTag.orEmpty()}")
    val overlapScore = querySignals.count { it in cardSignals }
    val projectBonus = if (!projectTag.isNullOrBlank() && projectTag == this.projectTag) 3 else 0
    val titleBonus = if (querySignals.any { it.length >= 3 && title.contains(it) }) 1 else 0
    return overlapScore + projectBonus + titleBonus
}

private fun String.json(): String =
    buildString {
        append('"')
        this@json.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(char)
            }
        }
        append('"')
    }

private const val OWNER_MEMORY_CARD = "memory_card"
private const val VECTOR_SCORE_THRESHOLD = 0.62
private const val MERGE_CROSS_CHECK_THRESHOLD = 2
private const val LIST_FIELD_LIMIT = 160
private const val SOURCE_TURN_ID_LIMIT = 64
private const val MEMORY_SUMMARY_LIMIT = 500

