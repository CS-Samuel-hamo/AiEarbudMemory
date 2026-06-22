package com.aiearbudmemory.ui

import com.aiearbudmemory.data.BetaEventEntity

enum class BetaScriptStepStatus(val label: String) {
    Passed("通过"),
    Failed("失败"),
    Pending("待测")
}

data class BetaScriptStep(
    val id: String,
    val title: String,
    val actionLabel: String,
    val instruction: String,
    val evidence: String,
    val status: BetaScriptStepStatus
)

data class BetaTestScriptReport(
    val steps: List<BetaScriptStep>,
    val passedCount: Int,
    val failedCount: Int,
    val nextStep: BetaScriptStep?,
    val summary: String
) {
    val isComplete: Boolean
        get() = passedCount == steps.size
}

internal fun MainUiState.betaTestScriptReport(): BetaTestScriptReport {
    fun manualStatus(stepId: String): BetaScriptStepStatus? {
        val latest = betaEvents
            .filter {
                it.name in setOf(BETA_SCRIPT_STEP_PASSED, BETA_SCRIPT_STEP_FAILED) &&
                    it.metadata.contains("step=$stepId")
            }
            .maxByOrNull { it.createdAt }
        return when (latest?.name) {
            BETA_SCRIPT_STEP_PASSED -> BetaScriptStepStatus.Passed
            BETA_SCRIPT_STEP_FAILED -> BetaScriptStepStatus.Failed
            else -> null
        }
    }

    fun step(
        id: String,
        title: String,
        actionLabel: String,
        instruction: String,
        autoPassed: Boolean,
        autoFailed: Boolean = false,
        evidence: String
    ): BetaScriptStep {
        val status = manualStatus(id) ?: when {
            autoPassed -> BetaScriptStepStatus.Passed
            autoFailed -> BetaScriptStepStatus.Failed
            else -> BetaScriptStepStatus.Pending
        }
        return BetaScriptStep(id, title, actionLabel, instruction, evidence, status)
    }

    val providerGuide = providerVerificationGuide()
    val providerPassed = providerSettings.mockMode || providerGuide.readyForRealProviderTest
    val providerFailed = !providerSettings.mockMode &&
        betaEvents.latestNamed("llm_self_test_failed", "web_search_self_test_failed") != null &&
        !providerGuide.readyForRealProviderTest
    val signedBetaInstalled = appBuildInfo.isSignedReleaseCandidate
    val unsignedReleaseInstalled = appBuildInfo.isReleaseBuild && !appBuildInfo.releaseSigningConfigured
    val domainName = domains.firstOrNull { it.id == activeDomainId }?.name.orEmpty()
    val hasUserDomain = activeDomainId != com.aiearbudmemory.data.BuiltInDomains.DEFAULT_DOMAIN_ID &&
        domainName.isNotBlank()
    val hasConversation = turns.any { it.role == "user" } ||
        betaEvents.anyNamed("conversation_sent", "voice_round_completed")
    val hasSummary = sessionSummaries.any { it.domainId == activeDomainId } ||
        betaEvents.anyNamed("session_summarized")
    val hasMemory = allMemories.any { it.domainId == activeDomainId } ||
        betaEvents.anyNamed("memory_preview_confirmed", "memory_preview_merged")
    val hasArtifact = outputArtifacts.any { it.domainId == activeDomainId } ||
        betaEvents.anyNamed("artifact_generated")
    val hasExport = outputArtifacts.any { it.domainId == activeDomainId && it.status == "exported" } ||
        betaEvents.anyNamed("artifact_exported")
    val hasContinue = betaEvents.anyNamed("continue_last_used")
    val hasJsonRestore = betaEvents.anyNamed("local_json_backup_imported")
    val hasRestoredLocalData = sessionCount > 0 || allMemories.isNotEmpty()
    val hasGoalSelection = betaEvents.anyNamed("home_goal_selected")
    val voiceCompleted = betaEvents.anyNamed("voice_round_completed")
    val voiceInterrupted = betaEvents.anyNamed("voice_reply_interrupted")
    val voiceIssue = betaEvents.anyNamed("voice_round_failed", "voice_round_short_capture", "voice_turn_ignored") ||
        audioDiagnostics.lastAudioError != null

    val steps = listOf(
        step(
            id = "install",
            title = "安装 signed beta",
            actionLabel = "验证安装",
            instruction = "确认手机正在运行本次 signed beta 包。安装后用 verify_signed_beta_install.ps1 核对 APK SHA；旧 phase-a/debug 包不要继续做商业 Beta 验证。",
            autoPassed = signedBetaInstalled,
            autoFailed = unsignedReleaseInstalled,
            evidence = "build=${appBuildInfo.displayLabel()}; type=${appBuildInfo.buildType}; signed=${appBuildInfo.releaseSigningConfigured}; debuggable=${appBuildInfo.isDebuggable}"
        ),
        step(
            id = "provider",
            title = "AI 配置",
            actionLabel = "打开设置",
            instruction = "在设置页使用试用/本地路线，或保存并测试真实 LLM 和搜索。",
            autoPassed = providerPassed,
            autoFailed = providerFailed,
            evidence = "${providerGuide.llmStatus}；${providerGuide.searchStatus}"
        ),
        step(
            id = "migration_restore",
            title = "迁移/恢复旧数据",
            actionLabel = "打开资料库",
            instruction = "如果是从旧版升级，确认旧会话/记忆仍在；若缺失，用“资料库 -> 导入 JSON”恢复已验证备份。新装无旧数据时可手动标记通过。",
            autoPassed = hasJsonRestore || hasRestoredLocalData,
            evidence = "json_imported=${betaEvents.countNamed("local_json_backup_imported")}; local_sessions=$sessionCount; local_memories=${allMemories.size}"
        ),
        step(
            id = "goal",
            title = "选择目标",
            actionLabel = "回首页",
            instruction = "在首页选择“学习一个领域”“记录一次讨论”或“整理一个想法”，确认 App 会进入对应的领域或对话流程。",
            autoPassed = hasGoalSelection,
            evidence = "home_goal_selected=${betaEvents.countNamed("home_goal_selected")}"
        ),
        step(
            id = "domain",
            title = "创建真实领域",
            actionLabel = "创建领域",
            instruction = "创建一个真实学习领域，例如 AI 耳机、半导体或宏观经济。",
            autoPassed = hasUserDomain,
            evidence = domainName.ifBlank { "未创建真实领域" }
        ),
        step(
            id = "voice",
            title = "蓝牙/语音链路",
            actionLabel = "启动语音",
            instruction = "启动语音会话，说一句完整问题，确认能识别并朗读回复。",
            autoPassed = voiceCompleted,
            autoFailed = voiceIssue,
            evidence = "route=${audioDiagnostics.activeRoute}; recorder=${audioDiagnostics.recorderState}; tts=${audioDiagnostics.ttsState}"
        ),
        step(
            id = "voice_interrupt",
            title = "语音打断",
            actionLabel = "验证打断",
            instruction = "让 AI 给一次较长回复，朗读中点“打断回复”，确认耳机/手机立即停止朗读并可以继续听。",
            autoPassed = voiceInterrupted,
            evidence = "voice_reply_interrupted=${betaEvents.countNamed("voice_reply_interrupted")}; tts=${audioDiagnostics.ttsState}"
        ),
        step(
            id = "conversation",
            title = "完成问答",
            actionLabel = "开始问答",
            instruction = "围绕当前领域完成 3-5 轮文字或语音问答。",
            autoPassed = hasConversation,
            evidence = "turns=${turns.size}; conversation_events=${betaEvents.countNamed("conversation_sent", "voice_round_completed")}"
        ),
        step(
            id = "summary",
            title = "总结本轮",
            actionLabel = "总结本轮",
            instruction = "点击或说“总结本轮”，确认本轮摘要和开放问题生成。",
            autoPassed = hasSummary,
            evidence = "summaries=${sessionSummaries.count { it.domainId == activeDomainId }}"
        ),
        step(
            id = "memory",
            title = "确认长期记忆",
            actionLabel = "记住这个",
            instruction = "说“记住这个”，检查 Memory preview，再确认保存。",
            autoPassed = hasMemory,
            evidence = "memories=${allMemories.count { it.domainId == activeDomainId }}"
        ),
        step(
            id = "artifact",
            title = "生成成果",
            actionLabel = "生成笔记",
            instruction = "生成学习笔记或问题树，并在资料库打开成果详情。",
            autoPassed = hasArtifact,
            evidence = "artifacts=${outputArtifacts.count { it.domainId == activeDomainId }}"
        ),
        step(
            id = "export",
            title = "导出 Markdown",
            actionLabel = "导出成果",
            instruction = "导出最新成果，确认 Free 尾注或 Pro 纯净 Markdown 符合预期。",
            autoPassed = hasExport,
            evidence = "artifact_exported=${betaEvents.countNamed("artifact_exported")}"
        ),
        step(
            id = "continue_last",
            title = "继续上次",
            actionLabel = "继续上次",
            instruction = "点击“继续上次”，确认摘要、开放问题和相关记忆被带入对话。",
            autoPassed = hasContinue,
            evidence = "continue_last_used=${betaEvents.countNamed("continue_last_used")}"
        )
    )
    val passed = steps.count { it.status == BetaScriptStepStatus.Passed }
    val failed = steps.count { it.status == BetaScriptStepStatus.Failed }
    val next = steps.firstOrNull { it.status != BetaScriptStepStatus.Passed }
    return BetaTestScriptReport(
        steps = steps,
        passedCount = passed,
        failedCount = failed,
        nextStep = next,
        summary = when {
            passed == steps.size -> "真实手机 Beta 脚本已跑完"
            failed > 0 -> "Beta 脚本有失败步骤，优先导出问题报告"
            passed > 0 -> "Beta 脚本进行中"
            else -> "Beta 脚本未开始"
        }
    )
}

private fun List<BetaEventEntity>.anyNamed(vararg names: String): Boolean {
    val wanted = names.toSet()
    return any { it.name in wanted }
}

private fun List<BetaEventEntity>.countNamed(vararg names: String): Int {
    val wanted = names.toSet()
    return count { it.name in wanted }
}

private fun List<BetaEventEntity>.latestNamed(vararg names: String): BetaEventEntity? {
    val wanted = names.toSet()
    return filter { it.name in wanted }.maxByOrNull { it.createdAt }
}

internal const val BETA_SCRIPT_STEP_PASSED = "beta_script_step_passed"
internal const val BETA_SCRIPT_STEP_FAILED = "beta_script_step_failed"
internal const val BETA_SCRIPT_STEP_STARTED = "beta_script_step_started"
