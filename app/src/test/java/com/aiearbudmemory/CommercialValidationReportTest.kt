package com.aiearbudmemory

import com.aiearbudmemory.data.BetaEventEntity
import com.aiearbudmemory.ui.COMMERCIAL_SIGNAL_PLUS_CLOUD_SYNC
import com.aiearbudmemory.ui.COMMERCIAL_SIGNAL_PLUS_TEMPLATES
import com.aiearbudmemory.ui.COMMERCIAL_SIGNAL_PRO_BUY_ONCE
import com.aiearbudmemory.ui.COMMERCIAL_SIGNAL_PRO_MAYBE_LATER
import com.aiearbudmemory.ui.COMMERCIAL_SIGNAL_PRO_NOT_ENOUGH_VALUE
import com.aiearbudmemory.ui.CommercialSignalKind
import com.aiearbudmemory.ui.MainUiState
import com.aiearbudmemory.ui.commercialValidationReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommercialValidationReportTest {
    @Test
    fun emptyStateAsksForPostLoopSignal() {
        val report = MainUiState().commercialValidationReport()

        assertEquals(null, report.latestProSignal)
        assertEquals(0, report.proSignalCount)
        assertEquals(0, report.plusInterestCount)
        assertTrue(report.recommendation.contains("首轮闭环"))
    }

    @Test
    fun latestProSignalUsesMostRecentEvent() {
        val report = MainUiState(
            betaEvents = listOf(
                event(COMMERCIAL_SIGNAL_PRO_BUY_ONCE, 10L),
                event(COMMERCIAL_SIGNAL_PRO_NOT_ENOUGH_VALUE, 20L),
                event(COMMERCIAL_SIGNAL_PRO_MAYBE_LATER, 30L)
            )
        ).commercialValidationReport()

        assertEquals(CommercialSignalKind.MaybeLater, report.latestProSignal)
        assertEquals(3, report.proSignalCount)
        assertTrue(report.recommendation.contains("7 日留存"))
    }

    @Test
    fun plusInterestIsCountedSeparatelyFromProSignal() {
        val report = MainUiState(
            betaEvents = listOf(
                event(COMMERCIAL_SIGNAL_PRO_BUY_ONCE, 10L),
                event(COMMERCIAL_SIGNAL_PLUS_CLOUD_SYNC, 11L),
                event(COMMERCIAL_SIGNAL_PLUS_TEMPLATES, 12L)
            )
        ).commercialValidationReport()

        assertEquals(CommercialSignalKind.ProBuyOnce, report.latestProSignal)
        assertEquals(1, report.proSignalCount)
        assertEquals(2, report.plusInterestCount)
        assertTrue(report.recommendation.contains("Pro 买断"))
    }

    private fun event(name: String, createdAt: Long) = BetaEventEntity(
        id = "event-$name-$createdAt",
        name = name,
        domainId = "domain-1",
        sessionId = "session-1",
        metadata = "",
        createdAt = createdAt
    )
}
