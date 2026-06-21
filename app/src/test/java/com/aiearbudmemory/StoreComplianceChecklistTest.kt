package com.aiearbudmemory

import com.aiearbudmemory.license.LicenseActivationSource
import com.aiearbudmemory.license.LicenseState
import com.aiearbudmemory.license.LicenseTier
import com.aiearbudmemory.release.StoreComplianceChecklist
import com.aiearbudmemory.release.StoreComplianceStatus
import com.aiearbudmemory.settings.ProviderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreComplianceChecklistTest {
    @Test
    fun defaultChecklistKeepsCommercialReleaseBlocked() {
        val report = StoreComplianceChecklist.evaluate(
            providerSettings = ProviderSettings(),
            licenseState = LicenseState()
        )

        assertFalse(report.readyForCommercial)
        assertEquals(3, report.readyCount)
        assertEquals(report.requiredCount - report.readyCount, report.blockingCount)
        assertEquals(
            StoreComplianceStatus.Missing,
            report.items.first { it.id == "payment_terms" }.status
        )
        assertEquals(
            StoreComplianceStatus.ReviewNeeded,
            report.items.first { it.id == "store_listing_assets" }.status
        )
        assertEquals(
            StoreComplianceStatus.ReviewNeeded,
            report.items.first { it.id == "support_incident_process" }.status
        )
        assertTrue(report.summary().contains("仍有"))
    }

    @Test
    fun prototypeTtsIsExplicitCommercialComplianceGap() {
        val report = StoreComplianceChecklist.evaluate(
            providerSettings = ProviderSettings(
                ttsProvider = ProviderSettings.TTS_PROVIDER_LOCAL_PIPER_PROTOTYPE
            ),
            licenseState = LicenseState()
        )

        val ttsItem = report.items.first { it.id == "tts_model_license" }
        assertEquals(StoreComplianceStatus.Missing, ttsItem.status)
        assertTrue(ttsItem.detail.contains("原型语音"))
    }

    @Test
    fun productionLicenseMovesPaymentTermsFromMissingToReviewNeeded() {
        val report = StoreComplianceChecklist.evaluate(
            providerSettings = ProviderSettings(),
            licenseState = LicenseState(
                tier = LicenseTier.Pro,
                activationSource = LicenseActivationSource.ProductionPurchase
            )
        )

        val paymentItem = report.items.first { it.id == "payment_terms" }
        assertFalse(report.readyForCommercial)
        assertEquals(StoreComplianceStatus.ReviewNeeded, paymentItem.status)
        assertTrue(paymentItem.detail.contains("Pro 买断"))
    }
}
