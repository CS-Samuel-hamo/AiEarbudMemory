package com.aiearbudmemory.ui

import com.aiearbudmemory.data.BetaEventEntity

internal const val COMMERCIAL_SIGNAL_PRO_BUY_ONCE = "commercial_signal_pro_buy_once"
internal const val COMMERCIAL_SIGNAL_PRO_MAYBE_LATER = "commercial_signal_pro_maybe_later"
internal const val COMMERCIAL_SIGNAL_PRO_NOT_ENOUGH_VALUE = "commercial_signal_pro_not_enough_value"
internal const val COMMERCIAL_SIGNAL_PLUS_CLOUD_SYNC = "commercial_signal_plus_cloud_sync"
internal const val COMMERCIAL_SIGNAL_PLUS_TEMPLATES = "commercial_signal_plus_templates"

enum class CommercialSignalKind(val label: String) {
    ProBuyOnce("愿意买断 Pro"),
    MaybeLater("之后再考虑"),
    NotEnoughValue("价值还不够"),
    PlusCloudSync("需要云同步/备份"),
    PlusTemplates("需要模板/复盘")
}

data class CommercialSignal(
    val kind: CommercialSignalKind,
    val eventName: String,
    val description: String
)

data class CommercialValidationReport(
    val latestProSignal: CommercialSignalKind?,
    val plusInterestCount: Int,
    val proSignalCount: Int,
    val recommendation: String,
    val signals: List<CommercialSignal>
)

internal val CommercialValidationSignals = listOf(
    CommercialSignal(
        kind = CommercialSignalKind.ProBuyOnce,
        eventName = COMMERCIAL_SIGNAL_PRO_BUY_ONCE,
        description = "用户认为本地领域、记忆、成果和导出已经值得一次性买断。"
    ),
    CommercialSignal(
        kind = CommercialSignalKind.MaybeLater,
        eventName = COMMERCIAL_SIGNAL_PRO_MAYBE_LATER,
        description = "用户愿意继续试用，但暂时不确认付费。"
    ),
    CommercialSignal(
        kind = CommercialSignalKind.NotEnoughValue,
        eventName = COMMERCIAL_SIGNAL_PRO_NOT_ENOUGH_VALUE,
        description = "用户认为当前闭环、稳定性或产出质量还不足以付费。"
    ),
    CommercialSignal(
        kind = CommercialSignalKind.PlusCloudSync,
        eventName = COMMERCIAL_SIGNAL_PLUS_CLOUD_SYNC,
        description = "用户对云同步、自动备份或多设备有兴趣。"
    ),
    CommercialSignal(
        kind = CommercialSignalKind.PlusTemplates,
        eventName = COMMERCIAL_SIGNAL_PLUS_TEMPLATES,
        description = "用户对模板库、周复盘、行业/学习 Prompt 包有兴趣。"
    )
)

internal fun MainUiState.commercialValidationReport(): CommercialValidationReport {
    val byEvent = CommercialValidationSignals.associateBy { it.eventName }
    val commercialEvents = betaEvents.filter { it.name in byEvent.keys }
    val latestProSignal = commercialEvents
        .filter {
            it.name in setOf(
                COMMERCIAL_SIGNAL_PRO_BUY_ONCE,
                COMMERCIAL_SIGNAL_PRO_MAYBE_LATER,
                COMMERCIAL_SIGNAL_PRO_NOT_ENOUGH_VALUE
            )
        }
        .maxByOrNull { it.createdAt }
        ?.let { byEvent[it.name]?.kind }
    val plusInterestCount = commercialEvents.count {
        it.name in setOf(COMMERCIAL_SIGNAL_PLUS_CLOUD_SYNC, COMMERCIAL_SIGNAL_PLUS_TEMPLATES)
    }
    val proSignalCount = commercialEvents.count {
        it.name in setOf(
            COMMERCIAL_SIGNAL_PRO_BUY_ONCE,
            COMMERCIAL_SIGNAL_PRO_MAYBE_LATER,
            COMMERCIAL_SIGNAL_PRO_NOT_ENOUGH_VALUE
        )
    }
    val recommendation = when (latestProSignal) {
        CommercialSignalKind.ProBuyOnce -> "可以邀请用户尝试 Pro 买断价格；仍不要承诺模型额度或云同步。"
        CommercialSignalKind.MaybeLater -> "继续观察 7 日留存、继续上次和导出频率，再判断 Pro 价格。"
        CommercialSignalKind.NotEnoughValue -> "先修复价值阻塞：语音稳定性、LLM 质量、记忆调用或成果编辑导出。"
        else -> "跑完首轮闭环后再记录一次付费意愿。"
    }
    return CommercialValidationReport(
        latestProSignal = latestProSignal,
        plusInterestCount = plusInterestCount,
        proSignalCount = proSignalCount,
        recommendation = recommendation,
        signals = CommercialValidationSignals
    )
}
