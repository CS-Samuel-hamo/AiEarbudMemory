package com.aiearbudmemory.data

class LocalDataExporter(
    private val database: AiEarbudMemoryDatabase
) {
    suspend fun exportJson(): String {
        val domains = database.domainDao().listDomains()
        val sessions = database.sessionDao().listSessions()
        val summaries = database.sessionSummaryDao().listAll()
        val openQuestions = database.openQuestionDao().listAll()
        val artifacts = database.outputArtifactDao().listAll()
        val turns = database.turnDao().listTurns()
        val memories = database.memoryDao().listMemoryCards()
        val ragEvents = database.ragEventDao().listAll()
        val betaEvents = database.betaEventDao().listAll()
        return buildString {
            appendLine("{")
            appendLine("  \"domains\": ${domains.toJsonArray { it.toJson() }},")
            appendLine("  \"sessions\": ${sessions.toJsonArray { it.toJson() }},")
            appendLine("  \"session_summaries\": ${summaries.toJsonArray { it.toJson() }},")
            appendLine("  \"open_questions\": ${openQuestions.toJsonArray { it.toJson() }},")
            appendLine("  \"output_artifacts\": ${artifacts.toJsonArray { it.toJson() }},")
            appendLine("  \"turns\": ${turns.toJsonArray { it.toJson() }},")
            appendLine("  \"memory_cards\": ${memories.toJsonArray { it.toJson() }},")
            appendLine("  \"rag_events\": ${ragEvents.toJsonArray { it.toJson() }},")
            appendLine("  \"beta_events\": ${betaEvents.toJsonArray { it.toJson() }}")
            appendLine("}")
        }
    }
}

private fun DomainEntity.toJson(): String =
    """
    {
      "id": ${id.json()},
      "name": ${name.json()},
      "description": ${description.json()},
      "learning_goal": ${learningGoal.json()},
      "current_question": ${currentQuestion.json()},
      "keywords": ${keywords.json()},
      "status": ${status.json()},
      "created_at": $createdAt,
      "updated_at": $updatedAt,
      "last_active_at": $lastActiveAt
    }
    """.trimIndent()

private fun SessionEntity.toJson(): String =
    """
    {
      "id": ${id.json()},
      "domain_id": ${domainId.json()},
      "title": ${title.orEmpty().json()},
      "source": ${source.json()},
      "started_at": $startedAt,
      "ended_at": ${endedAt ?: "null"},
      "summary": ${summary.orEmpty().json()},
      "created_memory_count": $createdMemoryCount
    }
    """.trimIndent()

private fun SessionSummaryEntity.toJson(): String =
    """
    {
      "id": ${id.json()},
      "session_id": ${sessionId.json()},
      "domain_id": ${domainId.json()},
      "title": ${title.json()},
      "summary": ${summary.json()},
      "key_takeaways": ${keyTakeaways.json()},
      "open_questions": ${openQuestions.json()},
      "next_questions": ${nextQuestions.json()},
      "next_actions": ${nextActions.json()},
      "source_turn_ids": ${sourceTurnIds.json()},
      "created_at": $createdAt,
      "updated_at": $updatedAt
    }
    """.trimIndent()

private fun OpenQuestionEntity.toJson(): String =
    """
    {
      "id": ${id.json()},
      "domain_id": ${domainId.json()},
      "session_id": ${sessionId.orEmpty().json()},
      "summary_id": ${summaryId.orEmpty().json()},
      "question": ${question.json()},
      "status": ${status.json()},
      "source_turn_ids": ${sourceTurnIds.json()},
      "created_at": $createdAt,
      "updated_at": $updatedAt
    }
    """.trimIndent()

private fun OutputArtifactEntity.toJson(): String =
    """
    {
      "id": ${id.json()},
      "domain_id": ${domainId.json()},
      "type": ${type.json()},
      "title": ${title.json()},
      "content": ${content.json()},
      "source_session_ids": ${sourceSessionIds.json()},
      "source_memory_ids": ${sourceMemoryIds.json()},
      "status": ${status.json()},
      "created_at": $createdAt,
      "updated_at": $updatedAt
    }
    """.trimIndent()

private fun TurnEntity.toJson(): String =
    """
    {
      "id": ${id.json()},
      "session_id": ${sessionId.json()},
      "role": ${role.json()},
      "content": ${content.json()},
      "provider_kind": ${providerKind.orEmpty().json()},
      "provider_model": ${providerModel.orEmpty().json()},
      "created_at": $createdAt
    }
    """.trimIndent()

private fun MemoryCardEntity.toJson(): String =
    """
    {
      "id": ${id.json()},
      "domain_id": ${domainId.json()},
      "type": ${type.json()},
      "title": ${title.json()},
      "project_tag": ${projectTag.orEmpty().json()},
      "summary": ${summary.json()},
      "topics": ${topics.json()},
      "keywords": ${keywords.json()},
      "entities": ${entities.json()},
      "content": ${content.json()},
      "embedding_status": ${embeddingStatus.json()},
      "source_session_id": ${sourceSessionId.orEmpty().json()},
      "source_turn_id": ${sourceTurnId.orEmpty().json()},
      "source_turn_ids": ${sourceTurnIds.json()},
      "confidence": $confidence,
      "user_pinned": $userPinned,
      "is_archived": $isArchived,
      "created_at": $createdAt,
      "updated_at": $updatedAt,
      "last_used_at": ${lastUsedAt ?: "null"}
    }
    """.trimIndent()

private fun RagEventEntity.toJson(): String =
    """
    {
      "id": ${id.json()},
      "session_id": ${sessionId.json()},
      "turn_id": ${turnId.json()},
      "query": ${query.json()},
      "selected_memory_ids": ${selectedMemoryIds.json()},
      "strategy": ${strategy.json()},
      "created_at": $createdAt
    }
    """.trimIndent()

private fun BetaEventEntity.toJson(): String =
    """
    {
      "id": ${id.json()},
      "name": ${name.json()},
      "domain_id": ${domainId.orEmpty().json()},
      "session_id": ${sessionId.orEmpty().json()},
      "metadata": ${metadata.json()},
      "created_at": $createdAt
    }
    """.trimIndent()

private fun <T> List<T>.toJsonArray(transform: (T) -> String): String =
    joinToString(
        separator = ",\n",
        prefix = "[\n",
        postfix = "\n  ]"
    ) { transform(it).prependIndent("    ") }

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
