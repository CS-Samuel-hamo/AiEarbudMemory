package com.aiearbudmemory.ui

import com.aiearbudmemory.data.BuiltInDomains

enum class FirstLoopStage(
    val stepNumber: Int,
    val title: String,
    val detail: String,
    val primaryActionLabel: String,
    val acceptanceText: String,
    val nextStepHint: String
) {
    Domain(
        stepNumber = 1,
        title = "创建领域",
        detail = "给长期学习方向一个名字和目标",
        primaryActionLabel = "创建领域",
        acceptanceText = "有一个真实领域，后续会话、记忆和成果都归到这里。",
        nextStepHint = "下一步：创建或选择一个真实领域，把后续对话、记忆和成果都归到同一条主线。"
    ),
    Conversation(
        stepNumber = 2,
        title = "开始问答",
        detail = "用文字或语音完成第一轮学习",
        primaryActionLabel = "用示例问题开始",
        acceptanceText = "至少完成 3-5 轮问答，让 Session 里有足够上下文。",
        nextStepHint = "下一步：围绕当前领域问第一轮问题，让系统形成 Session。"
    ),
    Summary(
        stepNumber = 3,
        title = "总结本轮",
        detail = "生成可续接的 Session Summary",
        primaryActionLabel = "总结本轮",
        acceptanceText = "资料库出现本轮摘要和开放问题，继续上次有依据。",
        nextStepHint = "下一步：总结本轮，让“继续上次”有稳定上下文。"
    ),
    Artifact(
        stepNumber = 4,
        title = "生成成果",
        detail = "先做学习笔记或问题树",
        primaryActionLabel = "生成学习笔记",
        acceptanceText = "资料库出现学习笔记或问题树，用户能看到第一个具体产出。",
        nextStepHint = "下一步：生成学习笔记或问题树，把问答变成可复用成果。"
    ),
    Reuse(
        stepNumber = 5,
        title = "复用成果",
        detail = "查看、编辑、导出或继续深挖",
        primaryActionLabel = "查看成果",
        acceptanceText = "成果可以查看、编辑、导出 Markdown，并能作为下一轮学习入口。",
        nextStepHint = "下一步：从开放问题继续深挖，或把成果导出到外部知识库。"
    )
}

data class FirstLoopGuide(
    val stage: FirstLoopStage,
    val completedSteps: Int,
    val totalSteps: Int = 5,
    val saveLocation: String = "资料库/成果",
    val canContinueLast: Boolean
)

internal fun MainUiState.firstLoopGuide(): FirstLoopGuide {
    val hasActiveUserDomain = activeDomainId != BuiltInDomains.DEFAULT_DOMAIN_ID &&
        domains.any { it.id == activeDomainId }
    val hasActiveDomainConversation = hasActiveUserDomain && (
        turns.any { it.role == "user" } ||
            sessionSummaries.any { it.domainId == activeDomainId }
        )
    val hasActiveDomainSummary = hasActiveUserDomain &&
        sessionSummaries.any { it.domainId == activeDomainId }
    val hasActiveDomainArtifact = hasActiveUserDomain &&
        outputArtifacts.any { it.domainId == activeDomainId }
    val stage = when {
        !hasActiveUserDomain -> FirstLoopStage.Domain
        !hasActiveDomainConversation -> FirstLoopStage.Conversation
        !hasActiveDomainSummary -> FirstLoopStage.Summary
        !hasActiveDomainArtifact -> FirstLoopStage.Artifact
        else -> FirstLoopStage.Reuse
    }
    val canContinue = hasActiveDomainSummary ||
        openQuestions.any { it.domainId == activeDomainId && it.status == "open" } ||
        allMemories.any { it.domainId == activeDomainId } ||
        (hasActiveUserDomain && sessionCount > 0)
    return FirstLoopGuide(
        stage = stage,
        completedSteps = if (stage == FirstLoopStage.Reuse) 5 else stage.stepNumber - 1,
        canContinueLast = canContinue
    )
}
