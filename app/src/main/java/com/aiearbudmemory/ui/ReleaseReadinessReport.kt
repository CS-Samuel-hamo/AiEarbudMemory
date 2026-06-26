package com.aiearbudmemory.ui

/** Simplified — open source project, no commercial release gates. */
enum class ReleaseReadinessStatus(val label: String) {
    Pass("通过"), Warn("提醒"), Block("阻塞")
}

data class ReleaseReadinessItem(
    val title: String,
    val status: ReleaseReadinessStatus,
    val detail: String,
    val blocksBeta: Boolean,
    val blocksCommercial: Boolean
)

data class ReleaseReadinessReport(
    val betaReady: Boolean,
    val commercialReady: Boolean,
    val headline: String,
    val nextAction: String,
    val items: List<ReleaseReadinessItem>
)

internal fun MainUiState.releaseReadinessReport(): ReleaseReadinessReport {
    val loopReport = firstLoopCompletionReport()
    val betaScriptReport = betaTestScriptReport()
    val voiceInterruptStep = betaScriptReport.steps.firstOrNull { it.id == "voice_interrupt" }
    val providerGuide = providerVerificationGuide()
    val providerReadyForBeta = providerSettings.mockMode || providerGuide.readyForRealProviderTest
    val prototypeTts = providerSettings.usesPrototypePiperTts()

    val items = listOf(
        ReleaseReadinessItem(
            title = "首轮学习闭环",
            status = if (loopReport.isComplete) ReleaseReadinessStatus.Pass else ReleaseReadinessStatus.Block,
            detail = if (loopReport.isComplete) "本机已完成 ${loopReport.completedCount}/${loopReport.totalCount}。" else "本机仅完成 ${loopReport.completedCount}/${loopReport.totalCount}。${loopReport.nextAction}",
            blocksBeta = true, blocksCommercial = false
        ),
        ReleaseReadinessItem(
            title = "测试脚本进度",
            status = if (betaScriptReport.passedCount >= betaScriptReport.steps.size) ReleaseReadinessStatus.Pass else ReleaseReadinessStatus.Warn,
            detail = "通过 ${betaScriptReport.passedCount}/${betaScriptReport.steps.size} 项",
            blocksBeta = false, blocksCommercial = false
        ),
        ReleaseReadinessItem(
            title = "语音中断恢复",
            status = when (voiceInterruptStep?.status) {
                BetaScriptStepStatus.Passed -> ReleaseReadinessStatus.Pass
                BetaScriptStepStatus.Failed -> ReleaseReadinessStatus.Block
                else -> ReleaseReadinessStatus.Warn
            },
            detail = voiceInterruptStep?.evidence ?: "未测试",
            blocksBeta = true, blocksCommercial = false
        ),
        ReleaseReadinessItem(
            title = "Provider 配置",
            status = if (providerReadyForBeta) ReleaseReadinessStatus.Pass else ReleaseReadinessStatus.Warn,
            detail = if (providerSettings.mockMode) "试用模式" else "已配置真实提供方",
            blocksBeta = false, blocksCommercial = false
        ),
        ReleaseReadinessItem(
            title = "TTS 授权",
            status = if (prototypeTts) ReleaseReadinessStatus.Warn else ReleaseReadinessStatus.Pass,
            detail = if (prototypeTts) "Piper 原型需要替换" else "Android 系统 TTS",
            blocksBeta = false, blocksCommercial = false
        )
    )

    val betaBlockers = items.count { it.blocksBeta && it.status == ReleaseReadinessStatus.Block }
    val betaReady = betaBlockers == 0

    return ReleaseReadinessReport(
        betaReady = betaReady,
        commercialReady = false,
        headline = if (betaReady) "可以开始内部测试" else "还有 $betaBlockers 项未通过",
        nextAction = if (betaReady) "可选择构建发布版本进行测试" else items.firstOrNull { it.blocksBeta && it.status == ReleaseReadinessStatus.Block }?.detail.orEmpty(),
        items = items
    )
}
