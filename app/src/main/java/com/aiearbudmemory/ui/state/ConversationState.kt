package com.aiearbudmemory.ui.state

import com.aiearbudmemory.conversation.MemorySavePreview
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.OpenQuestionEntity
import com.aiearbudmemory.data.SessionSummaryEntity
import com.aiearbudmemory.data.TurnEntity

data class ConversationUiState(
    val sessionId: String? = null,
    val conversationInput: String = "",
    val turns: List<TurnEntity> = emptyList(),
    val sending: Boolean = false,
    val sessionSummaries: List<SessionSummaryEntity> = emptyList(),
    val openQuestions: List<OpenQuestionEntity> = emptyList(),
    val lastInjectedMemorySnippets: List<String> = emptyList(),
    val lastContextExplanations: List<String> = emptyList(),
    val lastWebSearchSnippets: List<String> = emptyList(),
    val pendingMemorySave: MemorySavePreview? = null,
    val pendingMemoryRecallQuery: String? = null,
    val pendingMemoryRecallCandidates: List<MemoryCardEntity> = emptyList(),
    val pendingMemorySaveTargetCandidates: List<MemoryCardEntity> = emptyList(),
    val selectedContextMemoryIds: List<String> = emptyList(),
    val activeMemoryId: String? = null
)
