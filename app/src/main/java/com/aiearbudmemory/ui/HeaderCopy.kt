package com.aiearbudmemory.ui

import com.aiearbudmemory.data.BuiltInDomains

internal const val DEFAULT_HOME_STATUS = "选择领域，开始一次学习"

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

    return if (activeDomainId != BuiltInDomains.DEFAULT_DOMAIN_ID && activeDomainName.isNotBlank()) {
        "当前领域：$activeDomainName"
    } else {
        DEFAULT_HOME_STATUS
    }
}

private fun String.isDefaultOrEngineeringStatus(): Boolean =
    isBlank() ||
        this == DEFAULT_HOME_STATUS ||
        contains("Phase", ignoreCase = true) ||
        contains("MOCK_MODE", ignoreCase = true)
