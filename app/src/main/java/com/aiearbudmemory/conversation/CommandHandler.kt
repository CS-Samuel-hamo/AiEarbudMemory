package com.aiearbudmemory.conversation

import com.aiearbudmemory.data.BuiltInDomains
import com.aiearbudmemory.data.DomainDao
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.RagEventDao
import com.aiearbudmemory.data.SessionDao
import com.aiearbudmemory.data.SessionSummaryDao
import com.aiearbudmemory.data.TurnDao
import com.aiearbudmemory.memory.MemoryRepository
import com.aiearbudmemory.rag.RagRetriever
import com.aiearbudmemory.rag.toSnippets
import com.aiearbudmemory.voicecommands.ParsedVoiceCommand
import com.aiearbudmemory.voicecommands.VoiceCommandIntent

/**
 * Handles voice command intents by dispatching to the appropriate action.
 */
class CommandHandler(
    private val memoryRepository: MemoryRepository,
    private val ragRetriever: RagRetriever,
    private val turnDao: TurnDao,
    private val sessionDao: SessionDao,
    private val domainDao: DomainDao?,
    private val sessionSummaryDao: SessionSummaryDao?,
    private val ragEventDao: RagEventDao?,
    private val memoryDraftExtractor: MemoryDraftExtractor,
    private val stateManager: ConversationSessionStateManager,
    private val clock: () -> Long,
    private val summarizeSession: suspend (String) -> Unit = {}
) {
    data class CommandResult(
        val text: String,
        val injectedMemorySnippets: List<String> = emptyList(),
        val pendingMemorySave: MemorySavePreview? = null,
        val pendingMemoryRecallQuery: String? = null,
        val pendingMemoryRecallCandidates: List<MemoryCardEntity> = emptyList(),
        val pendingMemorySaveTargetCandidates: List<MemoryCardEntity> = emptyList()
    )

    suspend fun handleCommand(
        sessionId: String,
        domainId: String,
        userTurn: com.aiearbudmemory.data.TurnEntity,
        command: ParsedVoiceCommand
    ): CommandResult =
        when (command.intent) {
            VoiceCommandIntent.StartSession -> CommandResult("已开始调试对话。")
            VoiceCommandIntent.StopSession -> {
                sessionDao.markEnded(sessionId, clock())
                runCatching { summarizeSession(sessionId) }
                stateManager.endSession(sessionId)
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
                val candidates = ragRetriever.searchCandidates(query, limit = 5)
                stateManager.setPendingRecallIds(sessionId, candidates.map { it.id })
                if (candidates.isEmpty()) {
                    CommandResult("暂时没有找到关于 $query 的记忆。")
                } else {
                    CommandResult(
                        text = buildRecallCandidateText(query, candidates),
                        injectedMemorySnippets = candidates.toSnippets(),
                        pendingMemoryRecallQuery = query,
                        pendingMemoryRecallCandidates = candidates
                    )
                }
            }

            VoiceCommandIntent.SelectMemoryContext -> {
                val pendingIds = stateManager.getPendingRecallIds(sessionId)
                if (pendingIds.isEmpty()) {
                    CommandResult("当前没有待选择的记忆候选。你可以先说【调用关于 X 的记忆】。")
                } else {
                    val selectedIds = selectCandidateIds(command.argument.orEmpty(), pendingIds)
                    if (selectedIds.isEmpty()) {
                        CommandResult("没有识别到要使用哪几条记忆。你可以说【用第 1 条和第 3 条】或【全部使用】。")
                    } else {
                        stateManager.setContextMemoryIds(sessionId, selectedIds)
                        stateManager.clearPendingRecall(sessionId)
                        stateManager.enableMemory(sessionId)
                        val memories = selectedIds.mapNotNull { memoryRepository.getMemory(it) }
                        CommandResult(
                            text = "已把 ${memories.size} 条记忆设为当前背景。后续回答只会优先参考这些已确认记忆。",
                            injectedMemorySnippets = memories.toSnippets()
                        )
                    }
                }
            }

            VoiceCommandIntent.ShowMemoryContext -> {
                val memories = loadManualMemories(sessionId)
                CommandResult(
                    text = if (memories.isEmpty()) {
                        "当前没有已选择的记忆背景。"
                    } else {
                        "当前背景有 ${memories.size} 条记忆：\n" +
                            memories.mapIndexed { index, memory -> "${index + 1}. ${memory.title}" }.joinToString("\n")
                    },
                    injectedMemorySnippets = memories.toSnippets()
                )
            }

            VoiceCommandIntent.SaveToSelectedMemory -> {
                val contextIds = stateManager.getContextMemoryIds(sessionId)
                val index = command.argument?.toIntOrNull()?.minus(1) ?: -1
                val targetId = contextIds.getOrNull(index)
                if (targetId == null) {
                    CommandResult("没有找到第 ${command.argument.orEmpty()} 条当前背景记忆。你可以先说【现在用了哪些记忆】。")
                } else {
                    prepareMemoryForCommand(
                        sessionId = sessionId,
                        domainId = domainId,
                        userTurn = userTurn,
                        memoryTurns = turnDao.getTurnsForSession(sessionId)
                            .filterNot { it.id == userTurn.id }
                            .memoryEligibleTurns(),
                        type = "note",
                        projectTag = null,
                        userPinned = false,
                        forcedTargetMemoryId = targetId
                    )
                }
            }

            VoiceCommandIntent.DisableMemory -> {
                stateManager.disableMemory(sessionId)
                CommandResult("本轮后续回复不会使用历史记忆。")
            }

            VoiceCommandIntent.ClearContext -> {
                stateManager.clearContextMemoryIds(sessionId)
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
        userTurn: com.aiearbudmemory.data.TurnEntity,
        memoryTurns: List<com.aiearbudmemory.data.TurnEntity>,
        type: String,
        projectTag: String?,
        userPinned: Boolean,
        forcedTargetMemoryId: String? = null
    ): CommandResult {
        val draft = memoryDraftExtractor.extractDraft(
            memoryTurns = memoryTurns,
            type = type,
            domainId = domainId,
            projectTag = projectTag
        )
        val contextIds = stateManager.getContextMemoryIds(sessionId).distinct()
        val targetMemoryCandidates = contextIds.mapNotNull { memoryRepository.getMemory(it) }
        val targetMemoryId = forcedTargetMemoryId ?: contextIds.singleOrNull()
        val targetMemory = targetMemoryId?.let { memoryRepository.getMemory(it) }
        val domainName = domainDao?.getById(draft.domainId)?.name ?: BuiltInDomains.DEFAULT_DOMAIN_NAME
        val mergeReason = when {
            forcedTargetMemoryId != null -> "你明确指定了当前背景中的一条记忆，将补充到这条记忆。"
            targetMemoryId != null -> "当前只有一条已选择的记忆背景，将补充到这条记忆。"
            targetMemoryCandidates.size > 1 -> "当前有多条记忆背景，请选择要更新哪一条，或保存为新记忆。"
            else -> "当前没有指定记忆背景，将保存为新记忆。"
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
            text = if (targetMemoryId == null && targetMemoryCandidates.size > 1) {
                "我准备保存这段内容，但当前有 ${targetMemoryCandidates.size} 条背景记忆。请先选择要更新哪一条，或确认保存为新记忆。"
            } else {
                "我准备${action}：${preview.title}。请确认保存、修改或取消。"
            },
            injectedMemorySnippets = listOf(preview.toSnippet()),
            pendingMemorySave = preview,
            pendingMemorySaveTargetCandidates = if (targetMemoryId == null && targetMemoryCandidates.size > 1) {
                targetMemoryCandidates
            } else {
                emptyList()
            }
        )
    }

    private suspend fun loadManualMemories(sessionId: String): List<MemoryCardEntity> =
        buildList {
            stateManager.getContextMemoryIds(sessionId).forEach { memoryId ->
                memoryRepository.getMemory(memoryId)?.let { add(it) }
            }
        }

    private suspend fun recentlyRetrievedMemoryId(
        sessionId: String,
        eligibleTurnIds: Set<String>
    ): String? {
        stateManager.firstContextMemoryId(sessionId)?.let { return it }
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
}

internal fun selectCandidateIds(argument: String, pendingIds: List<String>): List<String> {
    if (argument == "all") return pendingIds
    val indexes = argument
        .split(',', '，', ';', '；')
        .mapNotNull { it.trim().toIntOrNull()?.minus(1) }
        .filter { it in pendingIds.indices }
        .distinct()
    return indexes.map { pendingIds[it] }
}

internal fun buildRecallCandidateText(query: String, candidates: List<MemoryCardEntity>): String =
    buildString {
        appendLine("找到 ${candidates.size} 条关于 $query 的记忆候选，还没有加入背景。")
        candidates.forEachIndexed { index, memory ->
            append(index + 1)
            append(". ")
            append(memory.title)
            val summary = memory.summary.ifBlank { memory.content.take(80) }
            if (summary.isNotBlank()) {
                append("：")
                append(summary.take(100))
            }
            appendLine()
        }
        appendLine("你可以说【用第 1 条和第 3 条】或【全部使用】。")
    }.trim()

internal fun List<MemoryCardEntity>.toContextExplanations(query: String): List<String> {
    if (isEmpty()) return emptyList()
    val normalizedQuery = query.lowercase()
    return take(8).mapIndexed { index, memory ->
        val matchedKeywords = memory.keywords
            .split(',', '，', ';', '；', '/', ' ')
            .map { it.trim() }
            .filter { it.length >= 2 && normalizedQuery.contains(it.lowercase()) }
            .distinct()
            .take(3)
        buildString {
            append("${index + 1}. ${memory.title}：")
            append("已由你手动选入当前背景")
            if (matchedKeywords.isNotEmpty()) {
                append("，并匹配本轮问题关键词：${matchedKeywords.joinToString("、")}")
            }
            append("。")
        }
    }
}
