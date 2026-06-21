package com.aiearbudmemory

import com.aiearbudmemory.license.SignedLicenseVerifier
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import org.json.JSONObject

data class SignedLicenseKeyMaterial(
    val publicKeyBase64: String,
    val privateKey: PrivateKey
)

fun signedLicenseKeyMaterial(): SignedLicenseKeyMaterial {
    val generator = KeyPairGenerator.getInstance("EC")
    generator.initialize(ECGenParameterSpec("secp256r1"))
    val keyPair = generator.generateKeyPair()
    return SignedLicenseKeyMaterial(
        publicKeyBase64 = Base64.getEncoder().encodeToString(keyPair.public.encoded),
        privateKey = keyPair.private
    )
}

fun signedLicenseToken(
    privateKey: PrivateKey,
    payload: JSONObject
): String {
    val payloadBase64 = Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(payload.toString().toByteArray(Charsets.UTF_8))
    val signingInput = "${SignedLicenseVerifier.TOKEN_PREFIX}.$payloadBase64"
    val signature = Signature.getInstance("SHA256withECDSA").run {
        initSign(privateKey)
        update(signingInput.toByteArray(Charsets.UTF_8))
        sign()
    }
    val signatureBase64 = Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(signature)
    return "$signingInput.$signatureBase64"
}

fun proLicensePayload(
    licenseId: String = "license-123",
    subject: String = "early-buyer@example.com",
    issuedAt: Long = 1_000L,
    expiresAt: Long? = 9_999_999L
): JSONObject =
    JSONObject()
        .put("product", "AiEarbudMemory")
        .put("tier", "Pro")
        .put("licenseId", licenseId)
        .put("subject", subject)
        .put("issuedAt", issuedAt)
        .apply {
            if (expiresAt != null) put("expiresAt", expiresAt)
        }
