package com.aiearbudmemory

import com.aiearbudmemory.data.DomainEntity
import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.data.SessionSummaryEntity
import com.aiearbudmemory.data.TurnEntity
import com.aiearbudmemory.ui.FirstLoopStage
import com.aiearbudmemory.ui.MainUiState
import com.aiearbudmemory.ui.firstLoopGuide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirstLoopGuideTest {
    @Test
    fun defaultDomainStillRequiresARealLearningDomain() {
        val guide = MainUiState(
            sessionId = "session-default",
            sessionCount = 1,
            turns = listOf(userTurn("session-default", "先聊一下 AI 耳机"))
        ).firstLoopGuide()

        assertEquals(FirstLoopStage.Domain, guide.stage)
        assertEquals(0, guide.completedSteps)
        assertFalse(guide.canContinueLast)
    }

    @Test
    fun activeDomainWithoutTurnsStartsAtConversation() {
        val guide = MainUiState(
            domains = listOf(domain()),
            activeDomainId = DOMAIN_ID
        ).firstLoopGuide()

        assertEquals(FirstLoopStage.Conversation, guide.stage)
        assertEquals(1, guide.completedSteps)
    }

    @Test
    fun activeDomainWithConversationRequiresSummary() {
        val guide = MainUiState(
            sessionId = "session-1",
            domains = listOf(domain()),
            activeDomainId = DOMAIN_ID,
            turns = listOf(userTurn("session-1", "我想系统学习 AI 耳机"))
        ).firstLoopGuide()

        assertEquals(FirstLoopStage.Summary, guide.stage)
        assertEquals(2, guide.completedSteps)
    }

    @Test
    fun activeDomainWithSummaryRequiresArtifactAndCanContinue() {
        val guide = MainUiState(
            domains = listOf(domain()),
            activeDomainId = DOMAIN_ID,
            sessionSummaries = listOf(summary())
        ).firstLoopGuide()

        assertEquals(FirstLoopStage.Artifact, guide.stage)
        assertEquals(3, guide.completedSteps)
        assertTrue(guide.canContinueLast)
    }

    @Test
    fun activeDomainWithArtifactCompletesFirstOutputLoop() {
        val guide = MainUiState(
            domains = listOf(domain()),
            activeDomainId = DOMAIN_ID,
            sessionSummaries = listOf(summary()),
            outputArtifacts = listOf(artifact())
        ).firstLoopGuide()

        assertEquals(FirstLoopStage.Reuse, guide.stage)
        assertEquals(5, guide.completedSteps)
        assertTrue(guide.canContinueLast)
    }

    private fun domain() = DomainEntity(
        id = DOMAIN_ID,
        name = "AI 耳机",
        description = "",
        learningGoal = "系统学习 AI 耳机行业",
        currentQuestion = "从产品和技术结构开始",
        keywords = "AI 耳机,蓝牙耳机",
        status = "active",
        createdAt = 1L,
        updatedAt = 1L,
        lastActiveAt = 1L
    )

    private fun userTurn(sessionId: String, content: String) = TurnEntity(
        id = "turn-$sessionId",
        sessionId = sessionId,
        role = "user",
        content = content,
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
        title = "AI 耳机入门摘要",
        summary = "讨论了 AI 耳机的产品定位和技术链路。",
        keyTakeaways = "普通蓝牙耳机可作为入口",
        openQuestions = "如何形成学习闭环？",
        nextQuestions = "下一步问什么？",
        nextActions = "生成学习笔记",
        sourceTurnIds = "turn-session-1",
        createdAt = 3L,
        updatedAt = 3L
    )

    private fun artifact() = OutputArtifactEntity(
        id = "artifact-1",
        domainId = DOMAIN_ID,
        type = "study_note",
        title = "AI 耳机学习笔记",
        content = "# AI 耳机学习笔记",
        sourceSessionIds = "session-1",
        sourceMemoryIds = "",
        status = "draft",
        createdAt = 4L,
        updatedAt = 4L
    )

    private companion object {
        const val DOMAIN_ID = "domain-ai-earbud"
    }
}
