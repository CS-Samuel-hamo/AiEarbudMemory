package com.aiearbudmemory.ui

import com.aiearbudmemory.release.StoreComplianceChecklist
import com.aiearbudmemory.release.StoreComplianceReport

enum class ReleaseReadinessStatus(val label: String) {
    Pass("通过"),
    Warn("提醒"),
    Block("阻塞")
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
    val items: List<ReleaseReadinessItem>,
    val storeComplianceReport: StoreComplianceReport
)

internal fun MainUiState.releaseReadinessReport(): ReleaseReadinessReport {
    val loopReport = firstLoopCompletionReport()
    val betaScriptReport = betaTestScriptReport()
    val voiceInterruptStep = betaScriptReport.steps.firstOrNull { it.id == "voice_interrupt" }
    val providerGuide = providerVerificationGuide()
    val providerReadyForBeta = providerSettings.mockMode || providerGuide.readyForRealProviderTest
    val prototypeTts = providerSettings.usesPrototypePiperTts()
    val commercialLicenseReady = licenseState.isCommercialReleaseLicense
    val signedReleaseCandidate = appBuildInfo.isSignedReleaseCandidate
    val currentVersionCrashes = crashReportSummary.currentVersionCrashCount
    val storeComplianceReport = StoreComplianceChecklist.evaluate(providerSettings, licenseState)

    val items = listOf(
        ReleaseReadinessItem(
            title = "首轮学习闭环",
            status = if (loopReport.isComplete) ReleaseReadinessStatus.Pass else ReleaseReadinessStatus.Block,
            detail = if (loopReport.isComplete) {
                "本机已完成 ${loopReport.completedCount}/${loopReport.totalCount}：领域、对话、摘要、记忆、成果、导出和继续上次。"
            } else {
                "本机仅完成 ${loopReport.completedCount}/${loopReport.totalCount}。${loopReport.nextAction}"
            },
            blocksBeta = true,
            blocksCommercial = true
        ),
        ReleaseReadinessItem(
            title = "Signed Beta 安装",
            status = if (signedReleaseCandidate) {
                ReleaseReadinessStatus.Pass
            } else {
                ReleaseReadinessStatus.Block
            },
            detail = when {
                signedReleaseCandidate ->
                    "当前运行的是 ${appBuildInfo.displayLabel()} signed release candidate；可继续真机 Beta 脚本。"
                appBuildInfo.isReleaseBuild ->
                    "当前是 release 构建但未检测到签名配置；不要发给真实 Beta 测试者。"
                else ->
                    "当前运行的是 ${appBuildInfo.displayLabel()} debug/旧测试包；先安装 signed beta，并用 verify_signed_beta_install.ps1 核对 APK SHA。"
            },
            blocksBeta = true,
            blocksCommercial = false
        ),
        ReleaseReadinessItem(
            title = "Provider 路线",
            status = when {
                providerGuide.readyForRealProviderTest -> ReleaseReadinessStatus.Pass
                providerSettings.mockMode -> ReleaseReadinessStatus.Warn
                else -> ReleaseReadinessStatus.Block
            },
            detail = if (providerSettings.mockMode) {
                "Mock/本地路线可测学习闭环，但真实 LLM 尚未验证。${providerGuide.nextAction}"
            } else {
                "${providerGuide.llmStatus}；${providerGuide.searchStatus}。${providerGuide.nextAction}"
            },
            blocksBeta = !providerReadyForBeta,
            blocksCommercial = false
        ),
        ReleaseReadinessItem(
            title = "TTS 商业路线",
            status = if (prototypeTts) ReleaseReadinessStatus.Block else ReleaseReadinessStatus.Pass,
            detail = providerSettings.ttsReleaseWarning()
                ?: "当前使用 Android 系统 TTS，默认路线不捆绑原型语音资产。",
            blocksBeta = prototypeTts,
            blocksCommercial = prototypeTts
        ),
        ReleaseReadinessItem(
            title = "语音打断验收",
            status = if (voiceInterruptStep?.status == BetaScriptStepStatus.Passed) {
                ReleaseReadinessStatus.Pass
            } else {
                ReleaseReadinessStatus.Block
            },
            detail = when (voiceInterruptStep?.status) {
                BetaScriptStepStatus.Passed -> "已在真机脚本中验证朗读中可打断，并可继续听。"
                BetaScriptStepStatus.Failed -> "真机脚本标记语音打断失败；需要先修复 TTS stop、状态显示或蓝牙播放路由。"
                else -> "尚未验证朗读中点击“打断回复”是否能立即停止，并恢复继续听。"
            },
            blocksBeta = true,
            blocksCommercial = true
        ),
        ReleaseReadinessItem(
            title = "问题报告导出",
            status = ReleaseReadinessStatus.Pass,
            detail = "设置页可手动导出带首轮闭环、Provider、音频、RAG、Beta 事件和脱敏上下文的问题报告。",
            blocksBeta = false,
            blocksCommercial = false
        ),
        ReleaseReadinessItem(
            title = "Free/Pro 边界",
            status = ReleaseReadinessStatus.Pass,
            detail = "Free 本地限制、Pro 本地解锁、Free 导出尾注和 Pro 纯净导出已可验证；Pro 不包含模型额度或云同步。",
            blocksBeta = false,
            blocksCommercial = false
        ),
        ReleaseReadinessItem(
            title = "隐私与密钥",
            status = ReleaseReadinessStatus.Pass,
            detail = "长期记忆需用户确认；导出和报告会脱敏常见 API key/token；Provider 密钥走本地 SecretStore。",
            blocksBeta = false,
            blocksCommercial = false
        ),
        ReleaseReadinessItem(
            title = "生产支付/授权",
            status = if (commercialLicenseReady) {
                ReleaseReadinessStatus.Pass
            } else {
                ReleaseReadinessStatus.Block
            },
            detail = when {
                commercialLicenseReady ->
                    "已检测到生产级授权来源：${licenseState.activationSource.label}。仍需配合发布签名、法务和监控检查。"
                licenseState.isPro ->
                    "当前是 ${licenseState.displayName()}，只用于本地 Beta 测试和功能解锁；正式销售仍需商店支付、签名 license 或服务端校验方案。"
                else ->
                    "当前未激活 Pro；正式销售仍需商店支付、签名 license 或服务端校验方案。"
            },
            blocksBeta = false,
            blocksCommercial = true
        ),
        ReleaseReadinessItem(
            title = "发布包与签名",
            status = if (signedReleaseCandidate) {
                ReleaseReadinessStatus.Pass
            } else {
                ReleaseReadinessStatus.Block
            },
            detail = when {
                signedReleaseCandidate ->
                    "当前构建为 ${appBuildInfo.displayLabel()}，release 包已检测到签名配置。仍需完成商店合规、法务和生产监控。"
                appBuildInfo.isReleaseBuild ->
                    "当前构建为 ${appBuildInfo.displayLabel()}，但未检测到 release 签名配置；正式发布需要签名 keystore 和版本策略。"
                else ->
                    "当前构建为 ${appBuildInfo.displayLabel()}，属于 debug/beta 测试包；正式发布需要 release 构建、签名 keystore 和版本策略。"
            },
            blocksBeta = false,
            blocksCommercial = true
        ),
        ReleaseReadinessItem(
            title = "商店合规与法务",
            status = if (storeComplianceReport.readyForCommercial) {
                ReleaseReadinessStatus.Pass
            } else {
                ReleaseReadinessStatus.Block
            },
            detail = buildString {
                append(storeComplianceReport.summary())
                storeComplianceReport.blockingSummary().takeIf { it.isNotBlank() }?.let {
                    append(" 主要缺口：")
                    append(it)
                }
            },
            blocksBeta = false,
            blocksCommercial = true
        ),
        ReleaseReadinessItem(
            title = "崩溃率监控",
            status = ReleaseReadinessStatus.Block,
            detail = if (currentVersionCrashes > 0) {
                "当前版本 ${crashReportSummary.currentVersionName}(${crashReportSummary.currentVersionCode?.toString() ?: "n/a"}) 已记录 $currentVersionCrashes 条本地崩溃；先导出问题报告并修复，再继续 Beta。正式发布仍需要 crash-free 指标和生产级崩溃监控。"
            } else {
                "当前版本暂无本地崩溃记录；正式发布仍缺版本分布、crash-free 指标和生产级崩溃监控。"
            },
            blocksBeta = currentVersionCrashes > 0,
            blocksCommercial = true
        )
    )

    val betaReady = items.none { it.blocksBeta && it.status == ReleaseReadinessStatus.Block }
    val commercialReady = items.none { it.blocksCommercial && it.status == ReleaseReadinessStatus.Block }
    val nextAction = items.firstOrNull { it.blocksBeta && it.status == ReleaseReadinessStatus.Block }?.let {
        "下一步：${it.title} - ${it.detail}"
    } ?: items.firstOrNull { it.status == ReleaseReadinessStatus.Warn }?.let {
        "下一步：${it.title} - ${it.detail}"
    } ?: items.firstOrNull { it.blocksCommercial && it.status == ReleaseReadinessStatus.Block }?.let {
        "下一步：${it.title} - ${it.detail}"
    } ?: "下一步：开始小规模付费意愿测试。"

    return ReleaseReadinessReport(
        betaReady = betaReady,
        commercialReady = commercialReady,
        headline = when {
            commercialReady -> "可准备正式商业发布"
            betaReady -> "本机 Beta 试测闭环已通过，仍非正式商业发布"
            else -> "本机 Beta 试测闭环未完成"
        },
        nextAction = nextAction,
        items = items,
        storeComplianceReport = storeComplianceReport
    )
}
