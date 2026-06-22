package com.aiearbudmemory

import com.aiearbudmemory.data.BetaEventEntity
import com.aiearbudmemory.data.DomainEntity
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.data.SessionSummaryEntity
import com.aiearbudmemory.data.TurnEntity
import com.aiearbudmemory.release.AppBuildInfo
import com.aiearbudmemory.ui.BETA_SCRIPT_STEP_FAILED
import com.aiearbudmemory.ui.BETA_SCRIPT_STEP_PASSED
import com.aiearbudmemory.ui.BetaScriptStepStatus
import com.aiearbudmemory.ui.MainUiState
import com.aiearbudmemory.ui.betaTestScriptReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BetaTestScriptTest {
    @Test
    fun defaultMockStateRequiresSignedBetaInstallBeforePhoneScript() {
        val report = MainUiState().betaTestScriptReport()

        assertEquals(BetaScriptStepStatus.Pending, report.steps.first { it.id == "install" }.status)
        assertEquals(BetaScriptStepStatus.Passed, report.steps.first { it.id == "provider" }.status)
        assertTrue(report.steps.all { it.actionLabel.isNotBlank() })
        assertEquals(BetaScriptStepStatus.Pending, report.steps.first { it.id == "migration_restore" }.status)
        assertEquals(BetaScriptStepStatus.Pending, report.steps.first { it.id == "goal" }.status)
        assertEquals(BetaScriptStepStatus.Pending, report.steps.first { it.id == "domain" }.status)
        assertFalse(report.isComplete)
        assertEquals("install", report.nextStep?.id)
    }

    @Test
    fun unsignedReleaseBuildFailsInstallStep() {
        val report = MainUiState(
            appBuildInfo = signedLikeBuild(releaseSigningConfigured = false)
        ).betaTestScriptReport()

        assertEquals(BetaScriptStepStatus.Failed, report.steps.first { it.id == "install" }.status)
        assertFalse(report.isComplete)
        assertEquals("install", report.nextStep?.id)
    }

    @Test
    fun completePhoneScriptPassesAllSteps() {
        val report = completeState().betaTestScriptReport()

        assertTrue(report.isComplete)
        assertEquals(report.steps.size, report.passedCount)
        assertEquals(0, report.failedCount)
        assertEquals(null, report.nextStep)
    }

    @Test
    fun keptLocalDataPassesMigrationRestoreWithoutJsonImportEvent() {
        val report = MainUiState(
            appBuildInfo = signedLikeBuild(),
            sessionCount = 39,
            allMemories = listOf(memory())
        ).betaTestScriptReport()

        assertEquals(BetaScriptStepStatus.Passed, report.steps.first { it.id == "install" }.status)
        assertEquals(BetaScriptStepStatus.Passed, report.steps.first { it.id == "provider" }.status)
        assertEquals(BetaScriptStepStatus.Passed, report.steps.first { it.id == "migration_restore" }.status)
        assertEquals("goal", report.nextStep?.id)
    }

    @Test
    fun voiceRoundWithoutInterruptLeavesInterruptStepPending() {
        val report = completeState(
            includeVoiceInterrupt = false
        ).betaTestScriptReport()

        val interrupt = report.steps.first { it.id == "voice_interrupt" }
        assertEquals(BetaScriptStepStatus.Pending, interrupt.status)
        assertFalse(report.isComplete)
        assertEquals("voice_interrupt", report.nextStep?.id)
    }

    @Test
    fun manualFailureOverridesAutomaticEvidence() {
        val report = completeState(
            extraEvents = listOf(event(BETA_SCRIPT_STEP_FAILED, 20L, "step=export reason=file_not_found"))
        ).betaTestScriptReport()

        val export = report.steps.first { it.id == "export" }
        assertEquals(BetaScriptStepStatus.Failed, export.status)
        assertFalse(report.isComplete)
        assertEquals("export", report.nextStep?.id)
        assertEquals(1, report.failedCount)
    }

    @Test
    fun latestManualPassCanRecoverFailedStep() {
        val report = completeState(
            extraEvents = listOf(
                event(BETA_SCRIPT_STEP_FAILED, 20L, "step=voice reason=no_tts"),
                event(BETA_SCRIPT_STEP_PASSED, 30L, "step=voice fixed=true")
            )
        ).betaTestScriptReport()

        val voice = report.steps.first { it.id == "voice" }
        assertEquals(BetaScriptStepStatus.Passed, voice.status)
        assertTrue(report.isComplete)
    }

    private fun completeState(
        extraEvents: List<BetaEventEntity> = emptyList(),
        includeVoiceInterrupt: Boolean = true
    ) = MainUiState(
        appBuildInfo = signedLikeBuild(),
        activeDomainId = DOMAIN_ID,
        domains = listOf(domain()),
        turns = listOf(userTurn()),
        sessionSummaries = listOf(summary()),
        allMemories = listOf(memory()),
        outputArtifacts = listOf(artifact()),
        betaEvents = listOf(
            event("voice_round_completed", 5L),
            event("local_json_backup_imported", 5L, "sessions=1 memories=1"),
            event("home_goal_selected", 5L, "goal=learning_domain"),
            if (includeVoiceInterrupt) event("voice_reply_interrupted", 5L) else null,
            event("artifact_exported", 6L),
            event("continue_last_used", 7L)
        ).filterNotNull() + extraEvents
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
        nextQuestions = "继续深化",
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

    private fun artifact() = OutputArtifactEntity(
        id = "artifact-1",
        domainId = DOMAIN_ID,
        type = "study_note",
        title = "AI 耳机学习笔记",
        content = "# AI 耳机学习笔记",
        sourceSessionIds = "session-1",
        sourceMemoryIds = "memory-1",
        status = "exported",
        createdAt = 5L,
        updatedAt = 6L
    )

    private fun event(name: String, createdAt: Long, metadata: String = "") = BetaEventEntity(
        id = "event-$name-$createdAt",
        name = name,
        domainId = DOMAIN_ID,
        sessionId = "session-1",
        metadata = metadata,
        createdAt = createdAt
    )

    private fun signedLikeBuild(
        releaseSigningConfigured: Boolean = true
    ) = AppBuildInfo(
        buildType = "release",
        buildChannel = "beta",
        versionName = "0.1.0-beta",
        versionCode = 2,
        isDebuggable = false,
        releaseSigningConfigured = releaseSigningConfigured
    )

    private companion object {
        const val DOMAIN_ID = "domain-ai-earbud"
    }
}
