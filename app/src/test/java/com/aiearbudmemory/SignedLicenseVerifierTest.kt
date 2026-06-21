package com.aiearbudmemory

import com.aiearbudmemory.license.SignedLicenseVerifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignedLicenseVerifierTest {
    @Test
    fun verifiesSignedProLicenseToken() {
        val key = signedLicenseKeyMaterial()
        val token = signedLicenseToken(
            privateKey = key.privateKey,
            payload = proLicensePayload()
        )

        val result = SignedLicenseVerifier(key.publicKeyBase64).verify(token, now = 2_000L)

        assertTrue(result.success)
        assertEquals("license-123", result.payload?.licenseId)
        assertEquals("early-buyer@example.com", result.payload?.subject)
        assertEquals("Pro", result.payload?.tier)
    }

    @Test
    fun rejectsTamperedPayload() {
        val key = signedLicenseKeyMaterial()
        val token = signedLicenseToken(
            privateKey = key.privateKey,
            payload = proLicensePayload(licenseId = "license-123")
        )
        val tampered = token.replace("AEM-LICENSE-v1.", "AEM-LICENSE-v1.A")

        val result = SignedLicenseVerifier(key.publicKeyBase64).verify(tampered, now = 2_000L)

        assertFalse(result.success)
    }

    @Test
    fun rejectsExpiredLicense() {
        val key = signedLicenseKeyMaterial()
        val token = signedLicenseToken(
            privateKey = key.privateKey,
            payload = proLicensePayload(expiresAt = 1_500L)
        )

        val result = SignedLicenseVerifier(key.publicKeyBase64).verify(token, now = 2_000L)

        assertFalse(result.success)
        assertTrue(result.error.contains("过期"))
    }

    @Test
    fun rejectsWrongProductEvenWhenSignatureIsValid() {
        val key = signedLicenseKeyMaterial()
        val payload = proLicensePayload().put("product", "OtherApp")
        val token = signedLicenseToken(key.privateKey, payload)

        val result = SignedLicenseVerifier(key.publicKeyBase64).verify(token, now = 2_000L)

        assertFalse(result.success)
        assertTrue(result.error.contains("产品"))
    }
}
