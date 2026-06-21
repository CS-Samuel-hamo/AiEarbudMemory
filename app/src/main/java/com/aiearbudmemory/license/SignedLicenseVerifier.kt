package com.aiearbudmemory.license

import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import org.json.JSONObject

data class SignedLicensePayload(
    val licenseId: String,
    val subject: String,
    val issuedAt: Long?,
    val notBefore: Long?,
    val expiresAt: Long?,
    val tier: String,
    val product: String
) {
    fun displayLabel(): String =
        subject.ifBlank { licenseId }
}

data class SignedLicenseVerification(
    val success: Boolean,
    val payload: SignedLicensePayload? = null,
    val error: String = ""
)

class SignedLicenseVerifier(
    publicKeyBase64: String
) {
    private val publicKey: ECPublicKey? = publicKeyBase64
        .trim()
        .takeIf { it.isNotBlank() }
        ?.let { runCatching { decodePublicKey(it) }.getOrNull() }

    fun verify(rawLicense: String, now: Long): SignedLicenseVerification {
        if (publicKey == null) {
            return SignedLicenseVerification(success = false, error = "未配置签名授权公钥。")
        }
        val normalized = rawLicense.trim()
        if (!normalized.startsWith("$TOKEN_PREFIX.")) {
            return SignedLicenseVerification(success = false, error = "不是 AiEarbudMemory 签名授权格式。")
        }
        val parts = normalized.split(".")
        if (parts.size != 3 || parts[0] != TOKEN_PREFIX) {
            return SignedLicenseVerification(success = false, error = "签名授权格式不完整。")
        }
        return runCatching {
            val signingInput = "${parts[0]}.${parts[1]}"
            val payloadJson = String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8)
            val signatureBytes = Base64.getUrlDecoder().decode(parts[2])
            if (!verifySignature(signingInput.toByteArray(Charsets.UTF_8), signatureBytes)) {
                return SignedLicenseVerification(success = false, error = "签名校验失败。")
            }
            val payload = parsePayload(payloadJson)
            validatePayload(payload, now)?.let { error ->
                return SignedLicenseVerification(success = false, error = error)
            }
            SignedLicenseVerification(success = true, payload = payload)
        }.getOrElse { error ->
            SignedLicenseVerification(success = false, error = "签名授权解析失败：${error.message.orEmpty().take(120)}")
        }
    }

    private fun verifySignature(input: ByteArray, signatureBytes: ByteArray): Boolean =
        Signature.getInstance(SIGNATURE_ALGORITHM).run {
            initVerify(publicKey)
            update(input)
            verify(signatureBytes)
        }

    private fun parsePayload(json: String): SignedLicensePayload {
        val obj = JSONObject(json)
        return SignedLicensePayload(
            licenseId = obj.optString("licenseId").trim(),
            subject = obj.optString("subject").trim(),
            issuedAt = obj.optionalLong("issuedAt"),
            notBefore = obj.optionalLong("notBefore"),
            expiresAt = obj.optionalLong("expiresAt"),
            tier = obj.optString("tier").trim(),
            product = obj.optString("product").trim()
        )
    }

    private fun validatePayload(payload: SignedLicensePayload, now: Long): String? =
        when {
            payload.product != EXPECTED_PRODUCT -> "授权文件产品不匹配。"
            !payload.tier.equals("Pro", ignoreCase = true) -> "授权文件不是 Pro 授权。"
            payload.licenseId.isBlank() -> "授权文件缺少 licenseId。"
            payload.notBefore != null && now < payload.notBefore -> "授权文件尚未生效。"
            payload.expiresAt != null && payload.expiresAt > 0L && now > payload.expiresAt -> "授权文件已过期。"
            else -> null
        }

    companion object {
        const val TOKEN_PREFIX = "AEM-LICENSE-v1"
        private const val SIGNATURE_ALGORITHM = "SHA256withECDSA"
        private const val EXPECTED_PRODUCT = "AiEarbudMemory"
    }
}

private fun decodePublicKey(publicKeyBase64: String): ECPublicKey {
    val bytes = Base64.getDecoder().decode(publicKeyBase64)
    val spec = X509EncodedKeySpec(bytes)
    return KeyFactory.getInstance("EC").generatePublic(spec) as ECPublicKey
}

private fun JSONObject.optionalLong(name: String): Long? =
    if (has(name) && !isNull(name)) optLong(name) else null
