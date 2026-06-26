package com.aiearbudmemory.ui

/** Stubs replacing the deleted commercial code — open source project has no commercial gates. */

internal val COMMERCIAL_SIGNAL_PRO_BUY_ONCE = ""
internal val COMMERCIAL_SIGNAL_PRO_MAYBE_LATER = ""
internal val COMMERCIAL_SIGNAL_PRO_NOT_ENOUGH_VALUE = ""
internal val COMMERCIAL_SIGNAL_PLUS_CLOUD_SYNC = ""
internal val COMMERCIAL_SIGNAL_PLUS_TEMPLATES = ""

internal data class CommercialValidationSignal(val eventName: String = "", val label: String = "")
internal data class CommercialValidationReport(
    val readyForProduction: Boolean = false,
    val proSignalCount: Int = 0,
    val plusInterestCount: Int = 0,
    val latestProSignal: CommercialValidationSignal? = null,
    val recommendation: String = ""
)

internal fun MainUiState.commercialValidationReport(): CommercialValidationReport =
    CommercialValidationReport()

internal fun MainUiState.providerVerificationGuide(): ProviderVerificationGuide =
    ProviderVerificationGuide()

internal data class ProviderVerificationGuide(
    val readyForRealProviderTest: Boolean = true,
    val llmStatus: String = "未测试",
    val searchStatus: String = "未测试",
    val nextAction: String = "无需操作"
)

internal data class StoreComplianceStatus(val label: String = "")
internal data class StoreComplianceItem(
    val id: String = "",
    val title: String = "",
    val status: StoreComplianceStatus = StoreComplianceStatus(),
    val detail: String = "",
    val blocksCommercial: Boolean = false
)
internal data class StoreComplianceReport(
    val items: List<StoreComplianceItem> = emptyList(),
    val readyCount: Int = 0,
    val requiredCount: Int = 0,
    val blockingCount: Int = 0,
    val readyForCommercial: Boolean = false
)
internal val ReleaseReadinessReport.storeComplianceReport: StoreComplianceReport get() = StoreComplianceReport()

internal val CommercialValidationSignals: List<CommercialValidationSignal> = emptyList()
