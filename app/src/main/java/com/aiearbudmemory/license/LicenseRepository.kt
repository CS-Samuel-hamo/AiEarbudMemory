package com.aiearbudmemory.license

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.security.MessageDigest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.licenseDataStore by preferencesDataStore(name = "license")

enum class LicenseTier(val label: String) {
    Free("Free"),
    Pro("Pro")
}

enum class LicenseActivationSource(val label: String) {
    None("未激活"),
    LocalBetaCode("本地 Beta 授权码"),
    ProductionPurchase("生产支付授权"),
    SignedLicense("签名授权文件"),
    Unknown("未知 Pro 来源")
}

data class LicenseState(
    val tier: LicenseTier = LicenseTier.Free,
    val activatedAt: Long? = null,
    val activationFingerprint: String = "",
    val activationLabel: String = "",
    val activationSource: LicenseActivationSource = LicenseActivationSource.None
) {
    val isPro: Boolean
        get() = tier == LicenseTier.Pro

    val isCommercialReleaseLicense: Boolean
        get() = isPro && activationSource in COMMERCIAL_RELEASE_SOURCES

    fun displayName(): String =
        when {
            !isPro -> "Free 体验版"
            activationSource == LicenseActivationSource.LocalBetaCode -> "Pro 本地 Beta"
            activationSource == LicenseActivationSource.ProductionPurchase -> "Pro 正式购买"
            activationSource == LicenseActivationSource.SignedLicense -> "Pro 签名授权"
            else -> "Pro（来源未验证）"
        }

    companion object {
        private val COMMERCIAL_RELEASE_SOURCES = setOf(
            LicenseActivationSource.ProductionPurchase,
            LicenseActivationSource.SignedLicense
        )
    }
}

data class LicenseActivationResult(
    val success: Boolean,
    val message: String,
    val state: LicenseState
)

object LicensePolicy {
    const val FREE_DOMAIN_LIMIT = 1
    const val FREE_MEMORY_LIMIT = 20
    const val FREE_ARTIFACT_LIMIT = 5

    fun freeLimitSummary(): String =
        "Free：1 个领域、20 条长期记忆、5 个成果；Pro 解锁本地无限使用。"
}

class LicenseRepository {
    private val dataStore: DataStore<Preferences>
    private val clock: () -> Long

    constructor(context: Context) : this(context.licenseDataStore)

    internal constructor(
        dataStore: DataStore<Preferences>,
        clock: () -> Long = { System.currentTimeMillis() }
    ) {
        this.dataStore = dataStore
        this.clock = clock
    }

    private val tierKey = stringPreferencesKey("license_tier")
    private val activatedAtKey = longPreferencesKey("activated_at")
    private val activationFingerprintKey = stringPreferencesKey("activation_fingerprint")
    private val activationLabelKey = stringPreferencesKey("activation_label")
    private val activationSourceKey = stringPreferencesKey("activation_source")

    val licenseState: Flow<LicenseState>
        get() = dataStore.data.map { preferences -> preferences.toLicenseState() }

    suspend fun snapshot(): LicenseState =
        licenseState.first()

    suspend fun activate(code: String): LicenseActivationResult {
        val normalized = code.trim().uppercase()
        val current = snapshot()
        if (!isValidBetaProCode(normalized)) {
            return LicenseActivationResult(
                success = false,
                message = "授权码无效。当前仍为 Free 体验版。",
                state = current
            )
        }
        val activated = LicenseState(
            tier = LicenseTier.Pro,
            activatedAt = clock(),
            activationFingerprint = normalized.sha256().take(16),
            activationLabel = "Local beta Pro",
            activationSource = LicenseActivationSource.LocalBetaCode
        )
        dataStore.edit { preferences ->
            preferences[tierKey] = LicenseTier.Pro.name
            preferences[activatedAtKey] = activated.activatedAt ?: 0L
            preferences[activationFingerprintKey] = activated.activationFingerprint
            preferences[activationLabelKey] = activated.activationLabel
            preferences[activationSourceKey] = activated.activationSource.name
        }
        return LicenseActivationResult(
            success = true,
            message = "已激活 Pro 买断版，本地领域、记忆和成果限制已解除。",
            state = activated
        )
    }

    suspend fun resetToFree(): LicenseState {
        val free = LicenseState()
        dataStore.edit { preferences ->
            preferences[tierKey] = LicenseTier.Free.name
            preferences.remove(activatedAtKey)
            preferences.remove(activationFingerprintKey)
            preferences.remove(activationLabelKey)
            preferences.remove(activationSourceKey)
        }
        return free
    }

    private fun Preferences.toLicenseState(): LicenseState {
        val tier = when (this[tierKey]) {
            LicenseTier.Pro.name -> LicenseTier.Pro
            else -> LicenseTier.Free
        }
        val activationLabel = this[activationLabelKey].orEmpty()
        val activationSource = parseActivationSource(
            stored = this[activationSourceKey],
            tier = tier,
            activationLabel = activationLabel
        )
        return LicenseState(
            tier = tier,
            activatedAt = this[activatedAtKey]?.takeIf { it > 0L },
            activationFingerprint = this[activationFingerprintKey].orEmpty(),
            activationLabel = activationLabel,
            activationSource = activationSource
        )
    }

    private fun parseActivationSource(
        stored: String?,
        tier: LicenseTier,
        activationLabel: String
    ): LicenseActivationSource {
        if (tier == LicenseTier.Free) return LicenseActivationSource.None
        stored?.let {
            LicenseActivationSource.entries.firstOrNull { source -> source.name == it }?.let { source ->
                return source
            }
        }
        return if (activationLabel.equals("Local beta Pro", ignoreCase = true)) {
            LicenseActivationSource.LocalBetaCode
        } else {
            LicenseActivationSource.Unknown
        }
    }

    private fun isValidBetaProCode(code: String): Boolean =
        code in VALID_BETA_PRO_CODES

    companion object {
        private val VALID_BETA_PRO_CODES = setOf(
            "AEM-PRO-LOCAL-2026",
            "AEM-PRO-BETA-2026"
        )
    }
}

private fun String.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(toByteArray(Charsets.UTF_8))
    return digest.joinToString(separator = "") { "%02x".format(it.toInt() and 0xff) }
}
