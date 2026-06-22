package com.aiearbudmemory.ui

import com.aiearbudmemory.data.BuiltInDomains

internal const val DEFAULT_HOME_STATUS = "下一步：创建学习领域"

internal fun MainUiState.headerSubtitle(): String {
    val cleanStatus = status.trim()
    if (cleanStatus.isNotBlank() && !cleanStatus.isDefaultOrEngineeringStatus()) {
        return cleanStatus
    }

    val activeDomainName = domains
        .firstOrNull { it.id == activeDomainId }
        ?.name
        ?.trim()
        .orEmpty()

    val nextStep = firstLoopGuide().stage.headerNextStepLabel()
    return if (activeDomainId != BuiltInDomains.DEFAULT_DOMAIN_ID && activeDomainName.isNotBlank()) {
        "当前领域：$activeDomainName · 下一步：$nextStep"
    } else {
        DEFAULT_HOME_STATUS
    }
}

private fun FirstLoopStage.headerNextStepLabel(): String =
    when (this) {
        FirstLoopStage.Domain -> "创建学习领域"
        FirstLoopStage.Conversation -> "开始问答"
        FirstLoopStage.Summary -> "总结本轮"
        FirstLoopStage.Artifact -> "生成成果"
        FirstLoopStage.Reuse -> "复用成果"
    }

private fun String.isDefaultOrEngineeringStatus(): Boolean =
    isBlank() ||
        this == DEFAULT_HOME_STATUS ||
        contains("Phase", ignoreCase = true) ||
        contains("MOCK_MODE", ignoreCase = true)
