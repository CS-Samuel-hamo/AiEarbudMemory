package com.aiearbudmemory

import com.aiearbudmemory.data.BetaEventEntity
import com.aiearbudmemory.data.DomainEntity
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.data.SessionSummaryEntity
import com.aiearbudmemory.data.TurnEntity
import com.aiearbudmemory.ui.MainUiState
import com.aiearbudmemory.ui.firstLoopCompletionReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstLoopCompletionReportTest {
    @Test
    fun emptyStateHasNoCompletedLoopItems() {
        val report = MainUiState().firstLoopCompletionReport()

        assertEquals(0, report.completedCount)
        assertFalse(report.isComplete)
        assertTrue(report.nextAction.contains("选择"))
        assertEquals(false, report.items.first { it.title == "目标" }.done)
    }

    @Test
    fun migratedDomainStillNeedsHomeGoalSelection() {
        val report = MainUiState(
            activeDomainId = DOMAIN_ID,
            domains = listOf(domain()),
            turns = listOf(userTurn()),
            sessionSummaries = listOf(summary()),
            allMemories = listOf(memory()),
            outputArtifacts = listOf(artifact(status = "exported")),
            betaEvents = listOf(event("artifact_exported", 6L), event("continue_last_used", 7L))
        ).firstLoopCompletionReport()

        assertEquals(false, report.items.first { it.title == "目标" }.done)
        assertFalse(report.isComplete)
        assertTrue(report.nextAction.contains("首页"))
    }

    @Test
    fun artifactWithoutExportStillNeedsExport() {
        val state = baseState(
            outputArtifacts = listOf(artifact(status = "draft")),
            betaEvents = listOf(event("memory_preview_confirmed", 5L))
        )

        val report = state.firstLoopCompletionReport()

        assertEquals(6, report.completedCount)
        assertFalse(report.isComplete)
        assertTrue(report.nextAction.contains("导出最近成果") || report.nextAction.contains("导出"))
        assertEquals(false, report.items.first { it.title == "导出" }.done)
    }

    @Test
    fun exportedArtifactStillNeedsContinueLastValidation() {
        val state = baseState(
            outputArtifacts = listOf(artifact(status = "exported")),
            betaEvents = listOf(event("memory_preview_confirmed", 5L), event("artifact_exported", 6L))
        )

        val report = state.firstLoopCompletionReport()

        assertEquals(7, report.completedCount)
        assertFalse(report.isComplete)
        assertTrue(report.nextAction.contains("继续上次"))
    }

    @Test
    fun completeLoopReportsReadyForNextBetaStep() {
        val state = baseState(
            outputArtifacts = listOf(artifact(status = "exported")),
            betaEvents = listOf(
                event("memory_preview_confirmed", 5L),
                event("artifact_exported", 6L),
                event("continue_last_used", 7L)
            )
        )

        val report = state.firstLoopCompletionReport()

        assertEquals(8, report.completedCount)
        assertTrue(report.isComplete)
        assertTrue(report.nextAction.contains("语音稳定性") || report.nextAction.contains("7 日"))
    }

    private fun baseState(
        outputArtifacts: List<OutputArtifactEntity>,
        betaEvents: List<BetaEventEntity>
    ) = MainUiState(
        activeDomainId = DOMAIN_ID,
        domains = listOf(domain()),
        turns = listOf(userTurn()),
        sessionSummaries = listOf(summary()),
        allMemories = listOf(memory()),
        outputArtifacts = outputArtifacts,
        betaEvents = listOf(event("home_goal_selected", 1L)) + betaEvents
    )

    private fun domain() = DomainEntity(
        id = DOMAIN_ID,
        name = "AI 耳机",
        description = "",
        learningGoal = "学习 AI 耳机",
        currentQuestion = "",
        keywords = "AI 耳机",
        status = "active",
        createdAt = 1L,
        updatedAt = 1L,
        lastActiveAt = 1L
    )

    private fun userTurn() = TurnEntity(
        id = "turn-1",
        sessionId = "session-1",
        role = "user",
        content = "我想系统学习 AI 耳机",
        audioUri = null,
        providerKind = null,
        providerModel = null,
        latencyMs = null,
        createdAt = 2L
    )

    private fun summary() = SessionSummaryEntity(
        id = "summary-1",
        sessionId = "session-1",
        domainId = DOMAIN_ID,
        title = "AI 耳机摘要",
        summary = "讨论了 AI 耳机。",
        keyTakeaways = "普通蓝牙耳机可作为入口",
        openQuestions = "下一步？",
        nextQuestions = "继续深挖",
        nextActions = "生成问题树",
        sourceTurnIds = "turn-1",
        createdAt = 3L,
        updatedAt = 3L
    )

    private fun memory() = MemoryCardEntity(
        id = "memory-1",
        domainId = DOMAIN_ID,
        type = "concept",
        title = "AI 耳机入口",
        summary = "普通蓝牙耳机作为 AI 入口。",
        content = "普通蓝牙耳机可以通过 Android 通信音频成为 AI 学习入口。",
        keywords = "AI 耳机,蓝牙耳机",
        topics = "产品定位",
        entities = "AiEarbudMemory",
        projectTag = "AI 耳机",
        embeddingStatus = "pending",
        sourceSessionId = "session-1",
        sourceTurnId = "turn-1",
        sourceTurnIds = "turn-1",
        confidence = 1.0f,
        userPinned = false,
        isArchived = false,
        createdAt = 4L,
        updatedAt = 4L,
        lastUsedAt = null
    )

    private fun artifact(status: String) = OutputArtifactEntity(
        id = "artifact-1",
        domainId = DOMAIN_ID,
        type = "study_note",
        title = "AI 耳机学习笔记",
        content = "# AI 耳机学习笔记",
        sourceSessionIds = "session-1",
        sourceMemoryIds = "memory-1",
        status = status,
        createdAt = 5L,
        updatedAt = 5L
    )

    private fun event(name: String, createdAt: Long) = BetaEventEntity(
        id = "event-$name-$createdAt",
        name = name,
        domainId = DOMAIN_ID,
        sessionId = "session-1",
        metadata = "",
        createdAt = createdAt
    )

    private companion object {
        const val DOMAIN_ID = "domain-ai-earbud"
    }
}
