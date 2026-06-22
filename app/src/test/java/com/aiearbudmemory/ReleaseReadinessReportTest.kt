package com.aiearbudmemory

import com.aiearbudmemory.data.BetaEventEntity
import com.aiearbudmemory.data.DomainEntity
import com.aiearbudmemory.data.MemoryCardEntity
import com.aiearbudmemory.data.OutputArtifactEntity
import com.aiearbudmemory.data.SessionSummaryEntity
import com.aiearbudmemory.data.TurnEntity
import com.aiearbudmemory.diagnostics.CrashReportSummary
import com.aiearbudmemory.license.LicenseActivationSource
import com.aiearbudmemory.license.LicenseState
import com.aiearbudmemory.license.LicenseTier
import com.aiearbudmemory.release.AppBuildInfo
import com.aiearbudmemory.settings.ProviderSettings
import com.aiearbudmemory.ui.MainUiState
import com.aiearbudmemory.ui.ReleaseReadinessStatus
import com.aiearbudmemory.ui.releaseReadinessReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReleaseReadinessReportTest {
    @Test
    fun emptyStateBlocksBetaOnFirstLoop() {
        val report = MainUiState().releaseReadinessReport()

        assertFalse(report.betaReady)
        assertFalse(report.commercialReady)
        assertTrue(report.headline.contains("未完成"))
        assertTrue(report.nextAction.contains("首轮学习闭环"))
    }

    @Test
    fun completeMockLoopIsBetaReadyButNotCommercialReady() {
        val report = completeLoopState().releaseReadinessReport()

        assertTrue(report.betaReady)
        assertFalse(report.commercialReady)
        assertTrue(report.headline.contains("Beta"))
        assertEquals(
            ReleaseReadinessStatus.Warn,
            report.items.first { it.title == "AI 配置路线" }.status
        )
        assertEquals(
            ReleaseReadinessStatus.Block,
            report.items.first { it.title == "生产支付/授权" }.status
        )
        assertEquals(
            ReleaseReadinessStatus.Pass,
            report.items.first { it.title == "Signed Beta 安装" }.status
        )
    }

    @Test
    fun localBetaProUnlockStillBlocksProductionPaymentReadiness() {
        val report = completeLoopState(
            licenseState = LicenseState(
                tier = LicenseTier.Pro,
                activatedAt = 1234L,
                activationFingerprint = "fingerprint",
                activationLabel = "Local beta Pro",
                activationSource = LicenseActivationSource.LocalBetaCode
            )
        ).releaseReadinessReport()

        val paymentItem = report.items.first { it.title == "生产支付/授权" }
        assertTrue(report.betaReady)
        assertFalse(report.commercialReady)
        assertEquals(ReleaseReadinessStatus.Block, paymentItem.status)
        assertTrue(paymentItem.detail.contains("本地 Beta"))
        assertTrue(paymentItem.detail.contains("正式销售"))
    }

    @Test
    fun productionLicenseSourceClearsPaymentItemButNotOtherCommercialBlockers() {
        val report = completeLoopState(
            licenseState = LicenseState(
                tier = LicenseTier.Pro,
                activatedAt = 1234L,
                activationFingerprint = "fingerprint",
                activationLabel = "Store purchase",
                activationSource = LicenseActivationSource.ProductionPurchase
            )
        ).releaseReadinessReport()

        val paymentItem = report.items.first { it.title == "生产支付/授权" }
        assertTrue(report.betaReady)
        assertFalse(report.commercialReady)
        assertEquals(ReleaseReadinessStatus.Pass, paymentItem.status)
        assertTrue(paymentItem.detail.contains("生产级授权来源"))
        assertEquals(
            ReleaseReadinessStatus.Pass,
            report.items.first { it.title == "发布包与签名" }.status
        )
        assertEquals(
            ReleaseReadinessStatus.Block,
            report.items.first { it.title == "商店合规与法务" }.status
        )
    }

    @Test
    fun debugBuildWithCompletedLoopStillBlocksSignedBetaInstallReadiness() {
        val report = completeLoopState(
            appBuildInfo = debugBuildInfo()
        ).releaseReadinessReport()

        val installItem = report.items.first { it.title == "Signed Beta 安装" }
        assertFalse(report.betaReady)
        assertEquals(ReleaseReadinessStatus.Block, installItem.status)
        assertTrue(installItem.blocksBeta)
        assertTrue(installItem.detail.contains("debug"))
    }

    @Test
    fun unsignedReleaseBuildBlocksReleasePackageReadiness() {
        val report = completeLoopState(
            appBuildInfo = releaseBuildInfo(signed = false)
        ).releaseReadinessReport()

        val installItem = report.items.first { it.title == "Signed Beta 安装" }
        val packageItem = report.items.first { it.title == "发布包与签名" }
        assertFalse(report.betaReady)
        assertFalse(report.commercialReady)
        assertEquals(ReleaseReadinessStatus.Block, installItem.status)
        assertEquals(ReleaseReadinessStatus.Block, packageItem.status)
        assertTrue(packageItem.detail.contains("未检测到 release 签名配置"))
    }

    @Test
    fun signedReleaseCandidateClearsPackageItemButStillNeedsComplianceAndMonitoring() {
        val report = completeLoopState(
            licenseState = LicenseState(
                tier = LicenseTier.Pro,
                activatedAt = 1234L,
                activationFingerprint = "fingerprint",
                activationLabel = "Store purchase",
                activationSource = LicenseActivationSource.ProductionPurchase
            ),
            appBuildInfo = releaseBuildInfo(signed = true)
        ).releaseReadinessReport()

        assertFalse(report.commercialReady)
        assertEquals(
            ReleaseReadinessStatus.Pass,
            report.items.first { it.title == "生产支付/授权" }.status
        )
        assertEquals(
            ReleaseReadinessStatus.Pass,
            report.items.first { it.title == "发布包与签名" }.status
        )
        assertEquals(
            ReleaseReadinessStatus.Block,
            report.items.first { it.title == "商店合规与法务" }.status
        )
        assertFalse(report.storeComplianceReport.readyForCommercial)
        assertTrue(report.storeComplianceReport.blockingCount > 0)
        assertTrue(
            report.items.first { it.title == "商店合规与法务" }.detail.contains("商店合规清单")
        )
        assertEquals(
            ReleaseReadinessStatus.Block,
            report.items.first { it.title == "崩溃率监控" }.status
        )
    }

    @Test
    fun currentVersionCrashBlocksBetaReadiness() {
        val report = completeLoopState(
            crashReportSummary = CrashReportSummary(
                hasCrash = true,
                count = 1,
                currentVersionName = "0.1.0-test",
                currentVersionCode = 1,
                currentVersionCrashCount = 1,
                latestException = IllegalStateException::class.java.name,
                latestMessage = "boom"
            )
        ).releaseReadinessReport()

        val crashItem = report.items.first { it.title == "崩溃率监控" }
        assertFalse(report.betaReady)
        assertEquals(ReleaseReadinessStatus.Block, crashItem.status)
        assertTrue(crashItem.blocksBeta)
        assertTrue(crashItem.detail.contains("当前版本"))
        assertTrue(crashItem.detail.contains("1 条本地崩溃"))
    }

    @Test
    fun oldVersionCrashDoesNotBlockCurrentBetaReadiness() {
        val report = completeLoopState(
            crashReportSummary = CrashReportSummary(
                hasCrash = true,
                count = 2,
                latestVersionName = "0.0.9-old",
                latestVersionCode = 1,
                currentVersionName = "0.1.0-test",
                currentVersionCode = 2,
                currentVersionCrashCount = 0,
                distinctVersionCount = 2,
                latestException = RuntimeException::class.java.name,
                latestMessage = "old crash"
            )
        ).releaseReadinessReport()

        val crashItem = report.items.first { it.title == "崩溃率监控" }
        assertTrue(report.betaReady)
        assertEquals(ReleaseReadinessStatus.Block, crashItem.status)
        assertFalse(crashItem.blocksBeta)
        assertTrue(crashItem.detail.contains("暂无本地崩溃记录"))
    }

    @Test
    fun prototypePiperTtsBlocksBetaAndCommercialReadiness() {
        val report = completeLoopState(
            providerSettings = ProviderSettings(
                ttsProvider = ProviderSettings.TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE
            )
        ).releaseReadinessReport()

        val ttsItem = report.items.first { it.title == "TTS 商业路线" }
        assertFalse(report.betaReady)
        assertFalse(report.commercialReady)
        assertEquals(ReleaseReadinessStatus.Block, ttsItem.status)
        assertTrue(ttsItem.blocksBeta)
        assertTrue(ttsItem.detail.contains("原型"))
    }

    @Test
    fun incompleteRealProviderSelfTestBlocksBetaEvenWithCompletedLoop() {
        val report = completeLoopState(
            providerSettings = ProviderSettings(
                mockMode = false,
                llmBaseUrl = ProviderSettings.DEEPSEEK_OPENAI_BASE_URL,
                llmApiKey = "secret",
                llmModel = ProviderSettings.DEEPSEEK_RECOMMENDED_MODEL
            ),
            mockMode = false
        ).releaseReadinessReport()

        val providerItem = report.items.first { it.title == "AI 配置路线" }
        assertFalse(report.betaReady)
        assertEquals(ReleaseReadinessStatus.Block, providerItem.status)
        assertTrue(providerItem.blocksBeta)
        assertTrue(providerItem.detail.contains("真实 LLM"))
    }

    @Test
    fun missingVoiceInterruptBlocksBetaReadiness() {
        val report = completeLoopState(
            includeVoiceInterrupt = false
        ).releaseReadinessReport()

        val item = report.items.first { it.title == "语音打断验收" }
        assertFalse(report.betaReady)
        assertEquals(ReleaseReadinessStatus.Block, item.status)
        assertTrue(item.blocksBeta)
    }

    private fun completeLoopState(
        providerSettings: ProviderSettings = ProviderSettings(),
        mockMode: Boolean = providerSettings.mockMode,
        includeVoiceInterrupt: Boolean = true,
        licenseState: LicenseState = LicenseState(),
        appBuildInfo: AppBuildInfo = releaseBuildInfo(signed = true),
        crashReportSummary: CrashReportSummary = CrashReportSummary(
            currentVersionName = appBuildInfo.versionName,
            currentVersionCode = appBuildInfo.versionCode
        )
    ) = MainUiState(
        activeDomainId = DOMAIN_ID,
        domains = listOf(domain()),
        turns = listOf(userTurn()),
        sessionSummaries = listOf(summary()),
        allMemories = listOf(memory()),
        outputArtifacts = listOf(artifact()),
        betaEvents = listOf(
            event("home_goal_selected", 1L),
            if (includeVoiceInterrupt) event("voice_reply_interrupted", 5L) else null,
            event("artifact_exported", 6L),
            event("continue_last_used", 7L)
        ).filterNotNull(),
        providerSettings = providerSettings,
        mockMode = mockMode,
        providerConfigErrors = providerSettings.validationErrors(),
        licenseState = licenseState,
        appBuildInfo = appBuildInfo,
        crashReportSummary = crashReportSummary
    )

    private fun debugBuildInfo() = AppBuildInfo(
        buildType = "debug",
        buildChannel = "debug",
        versionName = "0.1.0-test",
        versionCode = 1,
        isDebuggable = true,
        releaseSigningConfigured = false
    )

    private fun releaseBuildInfo(signed: Boolean) = AppBuildInfo(
        buildType = "release",
        buildChannel = "release",
        versionName = "0.1.0-test",
        versionCode = 1,
        isDebuggable = false,
        releaseSigningConfigured = signed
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
