package com.aiearbudmemory.ui

import com.aiearbudmemory.data.BetaEventEntity
import com.aiearbudmemory.data.BuiltInDomains

data class FirstLoopCompletionItem(
    val title: String,
    val done: Boolean,
    val detail: String
)

data class FirstLoopCompletionReport(
    val title: String,
    val completedCount: Int,
    val totalCount: Int,
    val outcome: String,
    val nextAction: String,
    val items: List<FirstLoopCompletionItem>
) {
    val isComplete: Boolean
        get() = completedCount == totalCount
}

internal fun MainUiState.firstLoopCompletionReport(): FirstLoopCompletionReport {
    val activeDomain = domains.firstOrNull { it.id == activeDomainId }
    val hasGoalSelection = betaEvents.anyNamed("home_goal_selected")
    val hasDomain = activeDomainId != BuiltInDomains.DEFAULT_DOMAIN_ID && activeDomain != null
    val hasConversation = hasDomain && (
        turns.any { it.role == "user" } ||
            betaEvents.anyNamed("conversation_sent", "voice_round_completed") ||
            sessionSummaries.any { it.domainId == activeDomainId }
        )
    val hasSummary = hasDomain && sessionSummaries.any { it.domainId == activeDomainId }
    val hasMemory = hasDomain && (
        allMemories.any { it.domainId == activeDomainId } ||
            betaEvents.anyNamed("memory_preview_confirmed", "memory_preview_merged")
        )
    val hasArtifact = hasDomain && outputArtifacts.any { it.domainId == activeDomainId }
    val hasExport = hasDomain && (
        outputArtifacts.any { it.domainId == activeDomainId && it.status == "exported" } ||
            betaEvents.anyNamed("artifact_exported")
        )
    val hasContinue = hasDomain && betaEvents.anyNamed("continue_last_used")

    val items = listOf(
        FirstLoopCompletionItem(
            title = "目标",
            done = hasGoalSelection,
            detail = if (hasGoalSelection) "已从首页选择目标入口" else "还没有选择本次使用目标"
        ),
        FirstLoopCompletionItem(
            title = "领域",
            done = hasDomain,
            detail = activeDomain?.name?.takeIf { it.isNotBlank() } ?: "还没有真实学习领域"
        ),
        FirstLoopCompletionItem(
            title = "问答",
            done = hasConversation,
            detail = if (hasConversation) "已形成学习 Session" else "还没有完成第一轮问答"
        ),
        FirstLoopCompletionItem(
            title = "摘要",
            done = hasSummary,
            detail = if (hasSummary) "已生成继续上次需要的摘要" else "还没有总结本轮"
        ),
        FirstLoopCompletionItem(
            title = "记忆",
            done = hasMemory,
            detail = if (hasMemory) "已确认至少一条长期记忆" else "还没有确认长期记忆"
        ),
        FirstLoopCompletionItem(
            title = "成果",
            done = hasArtifact,
            detail = if (hasArtifact) "已有学习笔记、问题树或行动产出" else "还没有生成可阅读成果"
        ),
        FirstLoopCompletionItem(
            title = "导出",
            done = hasExport,
            detail = if (hasExport) "已验证 Markdown/本地导出" else "还没有导出成果"
        ),
        FirstLoopCompletionItem(
            title = "续接",
            done = hasContinue,
            detail = if (hasContinue) "已验证继续上次" else "还没有验证继续上次"
        )
    )
    val completed = items.count { it.done }
    val nextAction = when {
        !hasGoalSelection -> "下一步：在首页选择“学习一个领域”“记录一次讨论”或“整理一个想法”。"
        !hasDomain -> "下一步：创建真实领域。"
        !hasConversation -> "下一步：完成 3-5 轮文字或语音问答。"
        !hasSummary -> "下一步：点“总结本轮”。"
        !hasMemory -> "下一步：说“记住这个”并确认 Memory Card。"
        !hasArtifact -> "下一步：生成学习笔记或问题树。"
        !hasExport -> "下一步：导出最近成果为 Markdown。"
        !hasContinue -> "下一步：点“继续上次”，确认摘要、开放问题和相关记忆被带入。"
        else -> "闭环已跑通；下一步测试语音稳定性或 7 日后继续同一领域。"
    }
    val outcome = when {
        completed == items.size -> "首轮闭环已跑通"
        completed >= 5 -> "接近跑通"
        completed >= 3 -> "学习资产已开始沉淀"
        completed >= 1 -> "刚开始"
        else -> "未开始"
    }
    return FirstLoopCompletionReport(
        title = activeDomain?.name?.takeIf { it.isNotBlank() } ?: "未归档",
        completedCount = completed,
        totalCount = items.size,
        outcome = outcome,
        nextAction = nextAction,
        items = items
    )
}

private fun List<BetaEventEntity>.anyNamed(vararg names: String): Boolean {
    val wanted = names.toSet()
    return any { it.name in wanted }
}
