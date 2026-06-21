package com.aiearbudmemory

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.aiearbudmemory.license.LicenseActivationSource
import com.aiearbudmemory.license.LicensePolicy
import com.aiearbudmemory.license.LicenseRepository
import com.aiearbudmemory.license.LicenseTier
import com.aiearbudmemory.license.SignedLicenseVerifier
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LicenseRepositoryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun defaultsToFree() = runTest {
        val repository = LicenseRepository(newStore("default.preferences_pb", backgroundScope))

        val state = repository.snapshot()

        assertEquals(LicenseTier.Free, state.tier)
        assertFalse(state.isPro)
        assertEquals(LicenseActivationSource.None, state.activationSource)
        assertFalse(state.isCommercialReleaseLicense)
    }

    @Test
    fun rejectsInvalidActivationCodeWithoutChangingTier() = runTest {
        val repository = LicenseRepository(newStore("invalid.preferences_pb", backgroundScope))

        val result = repository.activate("wrong-code")

        assertFalse(result.success)
        assertEquals(LicenseTier.Free, result.state.tier)
        assertEquals(LicenseTier.Free, repository.snapshot().tier)
    }

    @Test
    fun activatesLocalBetaProCodeWithoutStoringRawCode() = runTest {
        val repository = LicenseRepository(
            dataStore = newStore("pro.preferences_pb", backgroundScope),
            clock = { 1234L }
        )

        val result = repository.activate("AEM-PRO-LOCAL-2026")
        val saved = repository.snapshot()

        assertTrue(result.success)
        assertEquals(LicenseTier.Pro, saved.tier)
        assertTrue(saved.isPro)
        assertEquals(LicenseActivationSource.LocalBetaCode, saved.activationSource)
        assertFalse(saved.isCommercialReleaseLicense)
        assertEquals(1234L, saved.activatedAt)
        assertTrue(saved.activationFingerprint.isNotBlank())
        assertFalse(saved.activationFingerprint.contains("AEM-PRO-LOCAL-2026"))
    }

    @Test
    fun canResetToFreeForLocalBetaTesting() = runTest {
        val repository = LicenseRepository(newStore("reset.preferences_pb", backgroundScope))

        repository.activate("AEM-PRO-BETA-2026")
        val reset = repository.resetToFree()

        assertEquals(LicenseTier.Free, reset.tier)
        assertEquals(LicenseActivationSource.None, reset.activationSource)
        assertEquals(LicenseTier.Free, repository.snapshot().tier)
        assertEquals(LicenseActivationSource.None, repository.snapshot().activationSource)
    }

    @Test
    fun activatesSignedLicenseAsCommercialReleaseLicense() = runTest {
        val key = signedLicenseKeyMaterial()
        val token = signedLicenseToken(
            privateKey = key.privateKey,
            payload = proLicensePayload(
                licenseId = "signed-license-001",
                subject = "early-buyer@example.com",
                expiresAt = 9_999_999L
            )
        )
        val repository = LicenseRepository(
            dataStore = newStore("signed.preferences_pb", backgroundScope),
            clock = { 2_000L },
            signedLicenseVerifier = SignedLicenseVerifier(key.publicKeyBase64)
        )

        val result = repository.activate(token)
        val saved = repository.snapshot()

        assertTrue(result.success)
        assertEquals(LicenseTier.Pro, saved.tier)
        assertTrue(saved.isPro)
        assertTrue(saved.isCommercialReleaseLicense)
        assertEquals(LicenseActivationSource.SignedLicense, saved.activationSource)
        assertEquals("early-buyer@example.com", saved.activationLabel)
        assertEquals(2_000L, saved.activatedAt)
        assertTrue(saved.activationFingerprint.isNotBlank())
        assertFalse(saved.activationFingerprint.contains("signed-license-001"))
    }

    @Test
    fun freeLimitSummaryMatchesCommercialBetaPolicy() {
        val summary = LicensePolicy.freeLimitSummary()

        assertTrue(summary.contains("1 个领域"))
        assertTrue(summary.contains("20 条长期记忆"))
        assertTrue(summary.contains("5 个成果"))
        assertTrue(summary.contains("Pro"))
    }

    private fun newStore(fileName: String, scope: CoroutineScope) =
        PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { File(temporaryFolder.root, fileName) }
        )
}
